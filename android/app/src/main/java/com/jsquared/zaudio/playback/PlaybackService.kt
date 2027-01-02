package com.jsquared.zaudio.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.okhttp.OkHttpDataSource.Factory as OkHttpDataSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import okhttp3.OkHttpClient

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val scheme = request.url.scheme
                if (scheme == "http" || scheme == "https") {
                    val builder = request.newBuilder()
                    for ((key, value) in PlaybackSessionHeaders.headers) {
                        builder.header(key, value)
                    }
                    chain.proceed(builder.build())
                } else {
                    chain.proceed(request)
                }
            }
            .build()
    }

    private val mediaSourceFactory: DefaultMediaSourceFactory by lazy {
        DefaultMediaSourceFactory(this)
            .setDataSourceFactory(OkHttpDataSourceFactory(okHttpClient))
    }

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val skipBackSeconds = bridge?.defaultSkipBackSeconds() ?: 10
        val skipForwardSeconds = bridge?.defaultSkipForwardSeconds() ?: 30
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(skipBackSeconds * 1_000L)
            .setSeekForwardIncrementMs(skipForwardSeconds * 1_000L)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        val currentPlayer = player ?: return null
        if (mediaSession != null) return mediaSession
        val session = MediaSession.Builder(this, currentPlayer)
            .setCallback(object : MediaSession.Callback {})
            .setSessionActivity(createSessionActivityPendingIntent())
            .build()
        addSession(session)
        mediaSession = session
        sessionToken = session.token
        return session
    }

    override fun onTaskRemoved(intent: Intent?) {
        val currentPlayer = player
        if (currentPlayer != null && currentPlayer.isPlaying()) {
            // The task removal does not stop an active playback.
            return
        }
        stopSelf()
    }

    override fun onDestroy() {
        val currentPlayer = player
        if (currentPlayer != null) {
            currentPlayer.release()
        }
        val currentSession = mediaSession
        if (currentSession != null) {
            removeSession(currentSession)
            currentSession.release()
        }
        super.onDestroy()
    }

    private fun createSessionActivityPendingIntent(): PendingIntent {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        return PendingIntent.getActivity(
            this,
            0,
            intent ?: Intent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        @Volatile
        var bridge: PlaybackBridge? = null

        @Volatile
        var sessionToken: SessionToken? = null
    }
}
