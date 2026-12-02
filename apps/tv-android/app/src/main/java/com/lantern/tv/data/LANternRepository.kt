package com.lantern.tv.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.lantern.tv.network.Capabilities
import com.lantern.tv.network.LANternApi
import com.lantern.tv.network.MediaPage
import com.lantern.tv.network.RegisterDeviceRequest
import com.lantern.tv.network.PlaybackEvent
import com.lantern.tv.network.PlaybackPlan
import com.lantern.tv.network.ResolveRequest
import com.lantern.tv.network.ServerInfo
import java.net.URI
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import retrofit2.HttpException
import retrofit2.Retrofit

@Singleton
class LANternRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val sessionStore = SessionStore(context)
    private val json = Json { ignoreUnknownKeys = true }
    val session = sessionStore.session

    suspend fun probeServer(
        input: String,
        onDiagnostic: (String) -> Unit = {},
    ): List<String> = withContext(Dispatchers.IO) {
        val lines = mutableListOf<String>()
        fun report(message: String) {
            lines += message
            onDiagnostic(message)
        }

        report("输入地址: ${input.trim()}")
        val normalized = runCatching { normalizeServerUrl(input) }
            .onFailure { report("地址解析失败: ${it.message ?: it.javaClass.simpleName}") }
            .getOrThrow()
        val uri = URI(normalized)
        val host = uri.host ?: error("地址中缺少 IP 或主机名")
        val port = if (uri.port == -1) 9988 else uri.port
        report("规范化地址: $normalized")
        report("目标主机: $host:$port")
        report(localNetworkSummary())

        Socket().use { socket ->
            val startedAt = System.currentTimeMillis()
            report("TCP 连接开始，超时 3000ms")
            runCatching { socket.connect(InetSocketAddress(host, port), 3_000) }
                .onFailure {
                    report("TCP 连接失败: ${it.javaClass.simpleName}: ${it.message ?: "无详细信息"}")
                }
                .getOrThrow()
            report("TCP 连接成功: ${System.currentTimeMillis() - startedAt}ms")
        }

        val endpoint = "${normalized}api/v1/server"
        report("HTTP 请求开始: GET $endpoint")
        val connection = runCatching {
            (URL(endpoint).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 3_000
                readTimeout = 5_000
                requestMethod = "GET"
                useCaches = false
            }
        }.onFailure {
            report("HTTP 建立连接失败: ${it.javaClass.simpleName}: ${it.message ?: "无详细信息"}")
        }.getOrThrow()
        try {
            val code = runCatching { connection.responseCode }
                .onFailure {
                    report("HTTP 响应失败: ${it.javaClass.simpleName}: ${it.message ?: "无详细信息"}")
                }
                .getOrThrow()
            val body = runCatching {
                (if (code >= 400) connection.errorStream else connection.inputStream)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    ?: "<空响应>"
            }.getOrElse { "<读取响应失败: ${it.message ?: it.javaClass.simpleName}>" }
            report("HTTP 响应: $code")
            report("HTTP 内容: ${body.take(240)}")
        } finally {
            connection.disconnect()
        }
        lines
    }

    private fun localNetworkSummary(): String {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity?.activeNetwork
        val capabilities = network?.let(connectivity::getNetworkCapabilities)
        val transport = when {
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "蜂窝网络"
            capabilities != null -> "其他网络"
            else -> "无活动网络"
        }
        val addresses = network?.let(connectivity::getLinkProperties)
            ?.linkAddresses
            ?.map { it.address.hostAddress }
            ?.distinct()
            ?.joinToString(", ")
            .orEmpty()
            .ifBlank { "未知" }
        return "手机网络: $transport，本机地址: $addresses"
    }

    suspend fun validateServer(url: String): ServerInfo {
        val normalized = normalizeServerUrl(url)
        val api = api(normalized, token = null)
        return api.server().also {
            require(it.apiVersion == "1") { "Unsupported API version " + it.apiVersion }
        }
    }

    suspend fun ensureAuthorization(url: String) {
        val normalized = normalizeServerUrl(url)
        val saved = sessionStore.session.first()
        if (saved.serverUrl == normalized && !saved.token.isNullOrBlank()) return
        val deviceId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID,
        ) ?: "lantern-tv"
        val deviceName = Build.MODEL?.takeIf(String::isNotBlank) ?: "Android TV"
        val response = api(normalized, token = null).registerDevice(
            RegisterDeviceRequest(deviceId, deviceName),
        )
        sessionStore.saveAuthorization(normalized, response.token)
    }

    suspend fun media(offset: Int = 0, limit: Int = 100): MediaPage =
        authenticated { api, _ -> api.media(offset, limit) }

    suspend fun updateCapabilities(capabilities: Capabilities) {
        authenticated { api, _ -> api.updateCapabilities(capabilities) }
    }

    suspend fun resolve(request: ResolveRequest): PlaybackPlan =
        authenticated { api, _ -> api.resolve(request) }

    suspend fun stop(sessionId: String) {
        authenticated { api, _ -> api.stop(sessionId) }
    }

    suspend fun openEvents(): EventSocket {
        val session = requireSession()
        val client = client(session.token)
        val request = Request.Builder()
            .url(session.serverUrl.replaceFirst("http://", "ws://") + "ws/v1/events")
            .header("Authorization", "Bearer " + session.token)
            .build()
        return EventSocket(client.newWebSocket(request, object : WebSocketListener() {}), json)
    }

    private suspend fun <T> authenticated(block: suspend (LANternApi, ActiveSession) -> T): T {
        val session = requireSession()
        return try {
            block(api(session.serverUrl, session.token), session)
        } catch (error: HttpException) {
            if (error.code() == 401) sessionStore.clearAuthorization()
            throw error
        }
    }

    private suspend fun requireSession(): ActiveSession {
        val saved = sessionStore.session.first()
        val serverUrl = saved.serverUrl?.takeIf(String::isNotBlank)
            ?: error("No server selected")
        val token = saved.token?.takeIf(String::isNotBlank)
            ?: error("Device is not authorized")
        return ActiveSession(serverUrl, token)
    }

    private fun api(url: String, token: String?): LANternApi =
        Retrofit.Builder()
            .baseUrl(normalizeServerUrl(url))
            .client(client(token))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(LANternApi::class.java)

    private fun client(token: String?): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val activeToken = token ?: runBlocking { sessionStore.session.first().token }
                val request = chain.request().newBuilder().apply {
                    if (!activeToken.isNullOrBlank()) {
                        header("Authorization", "Bearer $activeToken")
                    }
                }.build()
                chain.proceed(request)
            }
            .build()

}

fun normalizeServerUrl(input: String): String {
    var value = input.trim()
    require(value.isNotEmpty()) { "请输入 PC 地址" }
    if (!value.contains("://")) value = "http://$value"
    val uri = runCatching { URI(value) }
        .getOrElse { throw IllegalArgumentException("地址格式不正确", it) }
    require(uri.scheme.equals("http", ignoreCase = true)) { "仅支持 http:// 地址" }
    val host = uri.host ?: throw IllegalArgumentException("地址中缺少 IP 或主机名")
    val port = if (uri.port == -1) 9988 else uri.port
    require(port in 1..65535) { "端口号无效" }
    val urlHost = if (host.contains(':')) "[$host]" else host
    return "http://$urlHost:$port/"
}

private data class ActiveSession(
    val serverUrl: String,
    val token: String,
)

class EventSocket internal constructor(
    private val socket: WebSocket,
    private val json: Json,
) {
    fun send(
        type: String,
        sessionId: String,
        positionMs: Long? = null,
        error: String? = null,
        message: String? = null,
    ): Boolean = socket.send(
        json.encodeToString(
            PlaybackEvent(
                type = type,
                sessionId = sessionId,
                timestamp = Instant.now().toString(),
                positionMs = positionMs,
                error = error,
                message = message,
            ),
        ),
    )

    fun close() {
        socket.close(1000, "player closed")
    }
}

