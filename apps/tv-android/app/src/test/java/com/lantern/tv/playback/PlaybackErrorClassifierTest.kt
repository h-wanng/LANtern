package com.lantern.tv.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test
import com.lantern.tv.data.normalizeServerUrl

class PlaybackErrorClassifierTest {
    @Test
    fun normalizesManualServerAddresses() {
        assertEquals(
            "http://192.168.3.171:9988/",
            normalizeServerUrl("192.168.3.171"),
        )
        assertEquals(
            "http://10.0.2.2:9990/",
            normalizeServerUrl("http://10.0.2.2:9990"),
        )
    }

    @Test
    fun classifiesDecoderNetworkAndSourceFailures() {
        assertEquals(
            PlaybackFailure.DECODER_INIT,
            PlaybackErrorClassifier.classify(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED),
        )
        assertEquals(
            PlaybackFailure.NETWORK,
            PlaybackErrorClassifier.classify(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            ),
        )
        assertEquals(
            PlaybackFailure.SOURCE,
            PlaybackErrorClassifier.classify(
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            ),
        )
    }
}
