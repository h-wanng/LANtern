package com.lantern.tv.playback

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.lantern.tv.BuildConfig
import com.lantern.tv.network.AudioDecoderCapability
import com.lantern.tv.network.Capabilities
import com.lantern.tv.network.CodecProfileLevel
import com.lantern.tv.network.DeviceClientInfo
import com.lantern.tv.network.VideoDecoderCapability
import java.security.MessageDigest

object DeviceCapabilitiesReader {
    private const val MEDIA3_VERSION = "1.5.0"

    fun read(): Capabilities {
        val videoDecoders = mutableListOf<VideoDecoderCapability>()
        val audioDecoders = mutableListOf<AudioDecoderCapability>()
        val codecInfos = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            .codecInfos
            .asSequence()
            .filterNot { it.isEncoder }
            .sortedBy { it.name }
            .toList()

        codecInfos.forEach { codecInfo ->
            codecInfo.supportedTypes
                .asSequence()
                .map(String::lowercase)
                .sorted()
                .forEach { mimeType ->
                    val capabilities = runCatching {
                        codecInfo.getCapabilitiesForType(mimeType)
                    }.getOrNull() ?: return@forEach
                    val profiles = capabilities.profileLevels
                        .map { CodecProfileLevel(profile = it.profile, level = it.level) }
                        .sortedWith(compareBy(CodecProfileLevel::profile, CodecProfileLevel::level))
                    if (mimeType.startsWith("video/")) {
                        val video = capabilities.videoCapabilities
                        videoDecoders += VideoDecoderCapability(
                            name = codecInfo.name,
                            mimeType = mimeType,
                            hardwareAccelerated = codecInfo.isHardwareDecoder(),
                            profileLevels = profiles,
                            maxWidth = video?.supportedWidths?.upper ?: 0,
                            maxHeight = video?.supportedHeights?.upper ?: 0,
                            maxFrameRate = video?.supportedFrameRates?.upper?.toInt() ?: 0,
                        )
                    } else if (mimeType.startsWith("audio/")) {
                        val audio = capabilities.audioCapabilities
                        audioDecoders += AudioDecoderCapability(
                            name = codecInfo.name,
                            mimeType = mimeType,
                            hardwareAccelerated = codecInfo.isHardwareDecoder(),
                            profileLevels = profiles,
                            maxChannelCount = audio?.maxInputChannelCount ?: 0,
                            sampleRates = audio?.supportedSampleRates?.sorted() ?: emptyList(),
                        )
                    }
                }
        }

        val client = DeviceClientInfo(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            androidApiLevel = Build.VERSION.SDK_INT,
            appVersion = BuildConfig.VERSION_NAME,
            media3Version = MEDIA3_VERSION,
        )
        val base = Capabilities(
            revision = "",
            client = client,
            containerMimeTypes = listOf(
                "video/mp4",
                "video/x-matroska",
                "video/webm",
                "video/mp2t",
            ),
            videoMimeTypes = videoDecoders.map { it.mimeType }.distinct().sorted(),
            audioMimeTypes = audioDecoders.map { it.mimeType }.distinct().sorted(),
            videoDecoders = videoDecoders,
            audioDecoders = audioDecoders,
            maxWidth = videoDecoders.maxOfOrNull { it.maxWidth }?.takeIf { it > 0 } ?: 1920,
            maxHeight = videoDecoders.maxOfOrNull { it.maxHeight }?.takeIf { it > 0 } ?: 1080,
            supportsHlsMpegTs = true,
            supportsHlsFmp4 = true,
        )
        return base.copy(revision = base.fingerprint())
    }

    private fun MediaCodecInfo.isHardwareDecoder(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isHardwareAccelerated
        } else {
            !name.startsWith("OMX.google.", ignoreCase = true) &&
                !name.startsWith("c2.android.", ignoreCase = true)
        }

    private fun Capabilities.fingerprint(): String {
        val canonical = buildString {
            append(schemaVersion).append('|')
            append(client.manufacturer).append('|')
            append(client.model).append('|')
            append(client.androidApiLevel).append('|')
            append(client.appVersion).append('|')
            append(client.media3Version).append('|')
            append(containerMimeTypes.joinToString(",")).append('|')
            videoDecoders.forEach { decoder ->
                append(decoder.name).append(':')
                append(decoder.mimeType).append(':')
                append(decoder.hardwareAccelerated).append(':')
                append(decoder.maxWidth).append('x').append(decoder.maxHeight).append('@')
                append(decoder.maxFrameRate).append(':')
                append(decoder.profileLevels.joinToString(",") { "${it.profile}-${it.level}" })
                append('|')
            }
            audioDecoders.forEach { decoder ->
                append(decoder.name).append(':')
                append(decoder.mimeType).append(':')
                append(decoder.hardwareAccelerated).append(':')
                append(decoder.maxChannelCount).append(':')
                append(decoder.sampleRates.joinToString(",")).append(':')
                append(decoder.profileLevels.joinToString(",") { "${it.profile}-${it.level}" })
                append('|')
            }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}

