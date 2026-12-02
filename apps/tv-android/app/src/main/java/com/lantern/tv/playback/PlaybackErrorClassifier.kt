package com.lantern.tv.playback

import androidx.media3.common.PlaybackException

enum class PlaybackFailure {
    NETWORK,
    SOURCE,
    DECODER_INIT,
    DECODER_RUNTIME,
    UNKNOWN,
    ;

    val apiValue: String
        get() = when (this) {
            NETWORK -> "network"
            SOURCE -> "source"
            DECODER_INIT -> "decoderInit"
            DECODER_RUNTIME -> "decoderRuntime"
            UNKNOWN -> "unknown"
        }

    val isDecoder: Boolean get() = this == DECODER_INIT || this == DECODER_RUNTIME
}

object PlaybackErrorClassifier {
    fun classify(errorCode: Int): PlaybackFailure = when (errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
            PlaybackFailure.DECODER_INIT
        PlaybackException.ERROR_CODE_DECODING_FAILED ->
            PlaybackFailure.DECODER_RUNTIME
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            PlaybackFailure.NETWORK
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
            PlaybackFailure.SOURCE
        else -> PlaybackFailure.UNKNOWN
    }
}

