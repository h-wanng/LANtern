package com.lantern.tv.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class DiscoveredServer(
    val name: String,
    val host: String,
    val port: Int,
) {
    val baseUrl: String
        get() {
            val urlHost = if (host.contains(':')) "[$host]" else host
            return "http://$urlHost:$port/"
        }
}

@Singleton
class NsdDiscovery @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val manager = context.getSystemService(NsdManager::class.java)
    private val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

    fun discover(onLog: (String) -> Unit = {}): Flow<DiscoveredServer> = callbackFlow {
        fun log(message: String) {
            Log.i(TAG, message)
            onLog(message)
        }
        log("mDNS search starting: $SERVICE_TYPE")
        val multicastLock = wifiManager?.createMulticastLock("lantern-nsd")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        log("multicast lock acquired: ${multicastLock != null}")
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                log("mDNS search started: $serviceType")
            }
            override fun onDiscoveryStopped(serviceType: String) {
                log("mDNS search stopped: $serviceType")
            }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                log("mDNS start failed: type=$serviceType code=$errorCode")
                close(IllegalStateException("NSD discovery failed: $errorCode"))
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                log("mDNS stop failed: type=$serviceType code=$errorCode")
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                log("mDNS service lost: ${serviceInfo.serviceName}")
            }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                log("mDNS service found: ${serviceInfo.serviceName}")
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        log("mDNS resolve failed: ${info.serviceName} code=$errorCode")
                    }
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val address = info.host?.hostAddress ?: run {
                            log("mDNS resolved without address: ${info.serviceName}")
                            return
                        }
                        log("mDNS resolved: $address:${info.port}")
                        trySend(DiscoveredServer(info.serviceName, address, info.port))
                    }
                })
            }
        }
        manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        val subnetScan = launch(Dispatchers.IO) {
            // Some routers allow TCP between clients but filter multicast DNS packets.
            delay(1_000)
            scanLocalSubnet(::log) { server -> trySend(server) }
        }
        awaitClose {
            subnetScan.cancel()
            log("mDNS search closing")
            runCatching { manager.stopServiceDiscovery(listener) }
            runCatching { multicastLock?.release() }
        }
    }

    private suspend fun scanLocalSubnet(
        log: (String) -> Unit,
        onFound: (DiscoveredServer) -> Unit,
    ) {
        val network = connectivityManager?.activeNetwork
        val capabilities = network?.let(connectivityManager::getNetworkCapabilities)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            log("局域网扫描跳过: 当前活动网络不是 Wi-Fi")
            return
        }
        val linkProperties = network?.let(connectivityManager::getLinkProperties)
        val address = linkProperties?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address && it.prefixLength in 16..30 }
        val ipv4 = address?.address as? Inet4Address
        if (ipv4 == null) {
            log("局域网扫描跳过: 未找到 IPv4 地址")
            return
        }
        val prefixLength = address.prefixLength
        val hostCount = 1 shl (32 - prefixLength)
        if (hostCount > 512) {
            log("局域网扫描跳过: 子网过大 /$prefixLength")
            return
        }
        val localBytes = ipv4.address
        val networkBytes = localBytes.copyOf()
        val fullBytes = prefixLength / 8
        val remainingBits = prefixLength % 8
        if (fullBytes < networkBytes.size) {
            val mask = if (remainingBits == 0) 0 else (0xff shl (8 - remainingBits)) and 0xff
            networkBytes[fullBytes] = (networkBytes[fullBytes].toInt() and mask).toByte()
            for (index in fullBytes + 1 until networkBytes.size) networkBytes[index] = 0
        }
        val networkAddress = ByteBuffer.wrap(networkBytes).int
        val localAddress = ByteBuffer.wrap(localBytes).int
        log("局域网扫描开始: ${ipv4.hostAddress}/$prefixLength，端口 $SERVER_PORT")
        val semaphore = Semaphore(32)
        val found = coroutineScope {
            (1 until hostCount - 1).map { hostNumber ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val candidateBytes = ByteBuffer.allocate(4).putInt(networkAddress + hostNumber).array()
                        if (ByteBuffer.wrap(candidateBytes).int == localAddress) return@withPermit null
                        val candidate = InetAddress.getByAddress(candidateBytes)
                        probe(candidate.hostAddress ?: return@withPermit null)
                    }
                }
            }.awaitAll().filterNotNull()
        }
        found.forEach(onFound)
        log("局域网扫描结束: 发现 ${found.size} 个服务")
    }

    private fun probe(host: String): DiscoveredServer? {
        val socket = runCatching {
            Socket().apply {
                connect(InetSocketAddress(host, SERVER_PORT), 250)
            }
        }.getOrNull() ?: return null
        socket.close()
        val connection = runCatching {
            (URL("http://$host:$SERVER_PORT/api/v1/server").openConnection() as HttpURLConnection).apply {
                connectTimeout = 500
                readTimeout = 500
                requestMethod = "GET"
                useCaches = false
            }
        }.getOrNull() ?: return null
        return try {
            if (connection.responseCode != 200) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            if (!body.contains("\"apiVersion\"")) return null
            DiscoveredServer("LANtern", host, SERVER_PORT)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "LANtern.Nsd"
        const val SERVICE_TYPE = "_pcmedia._tcp."
        const val SERVER_PORT = 9988
    }
}

