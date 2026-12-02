package com.lantern.tv.network

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query

@Serializable data class ServerInfo(val serverId: String, val name: String, val port: Int, val apiVersion: String)
@Serializable data class RegisterDeviceRequest(val deviceId: String, val deviceName: String)
@Serializable data class RegisterDeviceResponse(val token: String)
@Serializable data class MediaItem(
    val id: String,
    val fileName: String,
    val container: String,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val width: Int? = null,
    val height: Int? = null,
)
@Serializable data class MediaPage(val items: List<MediaItem>, val total: Int)
@Serializable data class DeviceClientInfo(
    val manufacturer: String,
    val model: String,
    val androidApiLevel: Int,
    val appVersion: String,
    val media3Version: String,
)
@Serializable data class CodecProfileLevel(
    val profile: Int,
    val level: Int,
)
@Serializable data class VideoDecoderCapability(
    val name: String,
    val mimeType: String,
    val hardwareAccelerated: Boolean,
    val profileLevels: List<CodecProfileLevel>,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFrameRate: Int,
)
@Serializable data class AudioDecoderCapability(
    val name: String,
    val mimeType: String,
    val hardwareAccelerated: Boolean,
    val profileLevels: List<CodecProfileLevel>,
    val maxChannelCount: Int,
    val sampleRates: List<Int>,
)
@Serializable data class Capabilities(
    val schemaVersion: Int = 1,
    val revision: String,
    val client: DeviceClientInfo,
    val containerMimeTypes: List<String>,
    val videoMimeTypes: List<String>,
    val audioMimeTypes: List<String>,
    val videoDecoders: List<VideoDecoderCapability>,
    val audioDecoders: List<AudioDecoderCapability>,
    val maxWidth: Int,
    val maxHeight: Int,
    val supportsHlsMpegTs: Boolean,
    val supportsHlsFmp4: Boolean,
)
@Serializable data class ResolveRequest(
    val mediaId: String,
    val capabilities: Capabilities? = null,
    val capabilityRevision: String? = null,
    val forceMode: String? = null,
    val previousSessionId: String? = null,
    val previousFailure: String? = null,
)
@Serializable data class PlaybackPlan(
    val sessionId: String,
    val mode: String,
    val url: String,
    val contentType: String = "application/octet-stream",
    val reason: String = "",
    val headers: Map<String, String>,
)
@Serializable data class PlaybackEvent(
    val type: String,
    val sessionId: String,
    val timestamp: String,
    val positionMs: Long? = null,
    val error: String? = null,
    val message: String? = null,
)

interface LANternApi {
    @GET("api/v1/server") suspend fun server(): ServerInfo
    @POST("api/v1/devices/register") suspend fun registerDevice(@Body request: RegisterDeviceRequest): RegisterDeviceResponse
    @PUT("api/v1/devices/capabilities") suspend fun updateCapabilities(@Body capabilities: Capabilities)
    @GET("api/v1/media") suspend fun media(@Query("offset") offset: Int = 0, @Query("limit") limit: Int = 100): MediaPage
    @POST("api/v1/playback/resolve") suspend fun resolve(@Body request: ResolveRequest): PlaybackPlan
    @DELETE("api/v1/playback/sessions/{sessionId}") suspend fun stop(@Path("sessionId") sessionId: String)
}

