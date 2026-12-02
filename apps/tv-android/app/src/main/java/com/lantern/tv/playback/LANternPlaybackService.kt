package com.lantern.tv.playback

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import okhttp3.OkHttpClient

@UnstableApi
class LANternPlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var httpFactory: OkHttpDataSource.Factory
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        httpFactory = OkHttpDataSource.Factory(OkHttpClient())
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        session = MediaSession.Builder(this, player)
            .setCallback(Callback())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.release()
        player.release()
        session = null
        super.onDestroy()
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(
                SessionCommands.Builder().add(SET_PLAYBACK_PLAN).build(),
            )
            .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != ACTION_SET_PLAYBACK_PLAN) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            val url = args.getString(ARG_URL)
                ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
            val authorization = args.getString(ARG_AUTHORIZATION)
            val contentType = args.getString(ARG_CONTENT_TYPE)
            httpFactory.setDefaultRequestProperties(
                authorization?.let { mapOf("Authorization" to it) } ?: emptyMap(),
            )
            val mediaItem = MediaItem.Builder()
                .setUri(url)
                .apply {
                    if (!contentType.isNullOrBlank()) setMimeType(contentType)
                }
                .build()
            player.setMediaItem(mediaItem)
            player.prepare()
            player.play()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    companion object {
        const val ACTION_SET_PLAYBACK_PLAN = "com.lantern.tv.SET_PLAYBACK_PLAN"
        const val ARG_URL = "url"
        const val ARG_AUTHORIZATION = "authorization"
        const val ARG_CONTENT_TYPE = "content_type"
        val SET_PLAYBACK_PLAN = SessionCommand(ACTION_SET_PLAYBACK_PLAN, Bundle.EMPTY)
    }
}
