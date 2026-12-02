package com.lantern.tv.ui

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.lantern.tv.data.LANternRepository
import com.lantern.tv.data.normalizeServerUrl
import com.lantern.tv.discovery.DiscoveredServer
import com.lantern.tv.discovery.NsdDiscovery
import com.lantern.tv.network.MediaItem
import com.lantern.tv.network.PlaybackPlan
import com.lantern.tv.network.ResolveRequest
import com.lantern.tv.playback.DeviceCapabilitiesReader
import com.lantern.tv.playback.LANternPlaybackService
import com.lantern.tv.playback.PlaybackErrorClassifier
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

data class LANternUiState(
    val servers: List<DiscoveredServer> = emptyList(),
    val serverUrl: String = "",
    val authorized: Boolean = false,
    val media: List<MediaItem> = emptyList(),
    val selectedMedia: MediaItem? = null,
    val playbackPlan: PlaybackPlan? = null,
    val player: Player? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val diagnostics: List<String> = emptyList(),
    val capabilitySummary: String? = null,
)

@HiltViewModel
class LANternViewModel @Inject constructor(
    private val repository: LANternRepository,
    discovery: NsdDiscovery,
) : ViewModel() {
    private val mutableState = MutableStateFlow(LANternUiState())
    val state: StateFlow<LANternUiState> = mutableState.asStateFlow()
    private var controller: MediaController? = null
    private var eventSocket: com.lantern.tv.data.EventSocket? = null
    private var progressJob: Job? = null
    private var retriedDecoderFailure = false
    private var playerListener: Player.Listener? = null
    private var capabilityRevision: String? = null

    init {
        viewModelScope.launch {
            repository.session.collect { saved ->
                mutableState.update {
                    it.copy(
                        serverUrl = saved.serverUrl ?: it.serverUrl,
                        authorized = !saved.token.isNullOrBlank(),
                    )
                }
            }
        }
        viewModelScope.launch {
            discovery.discover { message -> diagnostic("NSD: $message") }
                .catch { error ->
                    diagnostic("NSD flow failed: ${error.message}")
                    setMessage("局域网发现失败：${error.message}")
                }
                .collect { server ->
                    diagnostic("发现服务: ${server.baseUrl}")
                    mutableState.update { current ->
                        current.copy(servers = (current.servers + server).distinctBy { it.baseUrl })
                    }
                }
        }
    }

    fun connect(url: String, onReady: () -> Unit) = launchRequest {
        diagnostic("开始连接: ${url.trim()}")
        val startedAt = System.currentTimeMillis()
        repository.probeServer(url) { diagnostic("探测: $it") }
        repository.validateServer(url)
        val normalized = normalizeServerUrl(url)
        repository.ensureAuthorization(normalized)
        val capabilities = withContext(Dispatchers.Default) { DeviceCapabilitiesReader.read() }
        repository.updateCapabilities(capabilities)
        capabilityRevision = capabilities.revision
        diagnostic(
            "终端能力已同步: ${capabilities.videoDecoders.size} 个视频解码器，" +
                "${capabilities.audioDecoders.size} 个音频解码器",
        )
        diagnostic("连接成功: $normalized (${System.currentTimeMillis() - startedAt}ms)")
        mutableState.update {
            it.copy(
                serverUrl = normalized,
                capabilitySummary = "${capabilities.client.model} · ${capabilities.maxWidth}×${capabilities.maxHeight} · " +
                    "${capabilities.videoDecoders.size} 个视频 / ${capabilities.audioDecoders.size} 个音频解码器",
            )
        }
        onReady()
    }

    fun loadMedia(onUnauthorized: () -> Unit = {}) = launchRequest(onUnauthorized) {
        mutableState.update { it.copy(media = repository.media().items) }
    }

    fun resolve(media: MediaItem, onResolved: () -> Unit) = launchRequest {
        val plan = repository.resolve(
            ResolveRequest(
                mediaId = media.id,
                capabilityRevision = capabilityRevision,
            ),
        )
        diagnostic("播放计划: ${plan.mode} (${plan.reason})")
        mutableState.update { it.copy(selectedMedia = media, playbackPlan = plan) }
        retriedDecoderFailure = false
        onResolved()
    }

    @OptIn(markerClass = [UnstableApi::class])
    fun attachPlayer(context: Context) {
        val plan = state.value.playbackPlan ?: return
        if (controller != null) {
            configureController(plan)
            return
        }
        val token = SessionToken(context, ComponentName(context, LANternPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching { future.get() }
                .onSuccess { connected ->
                    controller = connected
                    mutableState.update { it.copy(player = connected) }
                    observePlayer(connected)
                    configureController(plan)
                }
                .onFailure { setMessage("播放器服务连接失败：${it.message}") }
        }, context.mainExecutor)
    }

    fun stopPlayback() {
        val plan = state.value.playbackPlan ?: return
        progressJob?.cancel()
        progressJob = null
        playerListener?.let { controller?.removeListener(it) }
        playerListener = null
        controller?.stop()
        controller?.release()
        controller = null
        eventSocket?.close()
        eventSocket = null
        viewModelScope.launch {
            runCatching { repository.stop(plan.sessionId) }
            mutableState.update { it.copy(playbackPlan = null, player = null) }
        }
    }

    @OptIn(markerClass = [UnstableApi::class])
    private fun configureController(plan: PlaybackPlan) {
        val args = android.os.Bundle().apply {
            putString(LANternPlaybackService.ARG_URL, plan.url)
            putString(
                LANternPlaybackService.ARG_AUTHORIZATION,
                plan.headers["Authorization"],
            )
            putString(LANternPlaybackService.ARG_CONTENT_TYPE, plan.contentType)
        }
        controller?.sendCustomCommand(LANternPlaybackService.SET_PLAYBACK_PLAN, args)
    }

    private fun observePlayer(player: MediaController) {
        viewModelScope.launch {
            eventSocket = runCatching { repository.openEvents() }.getOrNull()
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                sendEvent(if (isPlaying) "playback.started" else "playback.paused")
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) sendEvent("playback.ended")
            }

            override fun onPlayerError(error: PlaybackException) {
                val failure = PlaybackErrorClassifier.classify(error.errorCode)
                sendEvent("playback.error", error = failure.apiValue, message = error.message)
                if (failure.isDecoder && !retriedDecoderFailure && state.value.playbackPlan?.mode != "transcode") {
                    retriedDecoderFailure = true
                    retryWithTranscode(failure.apiValue)
                } else {
                    setMessage("播放失败：${error.message}")
                }
            }
        }
        playerListener = listener
        player.addListener(listener)
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (true) {
                delay(5_000)
                sendEvent("playback.progress", positionMs = player.currentPosition)
            }
        }
    }

    private fun retryWithTranscode(failure: String) {
        val media = state.value.selectedMedia ?: return
        val previous = state.value.playbackPlan ?: return
        launchRequest {
            val plan = repository.resolve(
                ResolveRequest(
                    mediaId = media.id,
                    capabilityRevision = capabilityRevision,
                    previousSessionId = previous.sessionId,
                    previousFailure = failure,
                ),
            )
            mutableState.update { it.copy(playbackPlan = plan, message = "解码失败，已自动降级为转码。") }
            configureController(plan)
        }
    }

    private fun sendEvent(
        type: String,
        positionMs: Long? = null,
        error: String? = null,
        message: String? = null,
    ) {
        val sessionId = state.value.playbackPlan?.sessionId ?: return
        eventSocket?.send(type, sessionId, positionMs, error, message)
    }

    override fun onCleared() {
        progressJob?.cancel()
        eventSocket?.close()
        controller?.release()
        super.onCleared()
    }

    fun setMessage(message: String?) {
        mutableState.update { it.copy(message = message) }
    }

    private fun diagnostic(message: String) {
        Log.i(TAG, message)
        mutableState.update { current ->
            current.copy(diagnostics = (current.diagnostics + message).takeLast(40))
        }
    }

    private fun launchRequest(
        onUnauthorized: () -> Unit = {},
        block: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            mutableState.update { it.copy(loading = true, message = null) }
            runCatching { block() }.onFailure { error ->
                if (error is retrofit2.HttpException && error.code() == 401) onUnauthorized()
                val detail = generateSequence(error) { it.cause }.last().message
                diagnostic("请求失败: ${error.javaClass.simpleName}: ${detail ?: "无详细信息"}")
                val message = if (error is retrofit2.HttpException && error.code() == 403) {
                    "此设备的授权已在 PC 端撤销，请先在 PC 端恢复授权。"
                } else {
                    "连接失败：${detail ?: error.javaClass.simpleName}"
                }
                setMessage(message)
            }
            mutableState.update { it.copy(loading = false) }
        }
    }

}

private const val TAG = "LANtern.Connect"
