package com.jsquared.zaudio.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class MediaControllerPlaybackEngine(
    context: Context,
) : PlaybackEngine {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var pendingPlay: Boolean? = null
    private var pendingPrepare: PendingPrepare? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = publishFromController()

        override fun onPlaybackStateChanged(playbackState: Int) = publishFromController()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = publishFromController()

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) = publishFromController()

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _state.update { it.copy(errorMessage = playbackErrorText(error.errorCode)) }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) = publishFromController()
    }

    override fun connect() {
        if (controller != null || controllerFuture != null) return
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val connected = future.get()
                    controller = connected
                    connected.addListener(playerListener)
                    publishFromController()
                    applyPending(connected)
                } catch (e: Exception) {
                    _state.update {
                        it.copy(connected = false, errorMessage = e.message ?: "Could not connect to playback service")
                    }
                } finally {
                    controllerFuture = null
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    override fun prepare(
        playback: PlaybackStartInfo,
        startIndex: Int,
        startPositionMs: Long,
        autoplay: Boolean,
    ) {
        val pending = PendingPrepare(playback, startIndex, startPositionMs, autoplay)
        val current = controller
        if (current == null) {
            pendingPrepare = pending
            connect()
            return
        }
        applyPrepare(current, pending)
    }

    override fun play() {
        val current = controller
        if (current == null) {
            pendingPlay = true
            connect()
        } else {
            current.play()
        }
    }

    override fun pause() {
        val current = controller
        if (current == null) {
            pendingPlay = false
            connect()
        } else {
            current.pause()
        }
    }

    override fun stop() {
        controller?.stop()
        publishFromController()
    }

    override fun seekTo(mediaIndex: Int, positionMs: Long) {
        controller?.seekTo(mediaIndex, positionMs)
        publishFromController()
    }

    override fun seekBack() {
        controller?.seekBack()
        publishFromController()
    }

    override fun seekForward() {
        controller?.seekForward()
        publishFromController()
    }

    override fun setSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
    }

    override fun setVolume(volume: Float) {
        controller?.volume = volume
    }

    override fun refresh() = publishFromController()

    override fun release() {
        controllerFuture?.cancel(true)
        controllerFuture = null
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        pendingPrepare = null
        pendingPlay = null
    }

    private fun applyPending(controller: MediaController) {
        pendingPrepare?.let {
            pendingPrepare = null
            applyPrepare(controller, it)
        }
        pendingPlay?.let { shouldPlay ->
            pendingPlay = null
            if (shouldPlay) controller.play() else controller.pause()
        }
    }

    private fun applyPrepare(controller: MediaController, pending: PendingPrepare) {
        val info = pending.playback
        val mediaItems = info.tracks.mapIndexed { index, track -> buildMediaItem(info, track, index) }
        controller.setMediaItems(mediaItems, pending.startIndex, pending.startPositionMs)
        controller.setPlaybackSpeed(controller.playbackParameters.speed.takeIf { it > 0f } ?: 1f)
        if (pending.autoplay) {
            controller.prepare()
            controller.play()
        }
        publishFromController()
    }

    private fun buildMediaItem(info: PlaybackStartInfo, track: QueueTrack, index: Int): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(info.title.ifBlank { track.title })
            .setArtist(info.author)
            .setAlbumArtist(info.author)
            .setIsBrowsable(false)
            .setIsPlayable(true)
        if (track.durationMs > 0L) metadataBuilder.setDurationMs(track.durationMs)
        if (info.coverBytes != null && info.coverBytes.isNotEmpty()) {
            metadataBuilder.setArtworkData(info.coverBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        } else {
            info.coverUrl?.let { metadataBuilder.setArtworkUri(Uri.parse(it)) }
        }
        val extras = Bundle().apply {
            putString(EXTRA_ITEM_ID, info.itemId)
            putString(EXTRA_EPISODE_ID, info.episodeId)
            putString(EXTRA_SESSION_ID, info.sessionId)
            putInt(EXTRA_TRACK_INDEX, index)
        }
        metadataBuilder.setExtras(extras)
        return MediaItem.Builder()
            .setMediaId("${info.itemId}:${info.episodeId ?: "book"}:$index")
            .setUri(track.playbackUri())
            .setMimeType(track.mimeType)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun publishFromController() {
        val current = controller ?: return
        val duration = current.duration.takeIf { it > 0L } ?: 0L
        _state.update { previous ->
            previous.copy(
                connected = true,
                playing = current.isPlaying,
                playWhenReady = current.playWhenReady,
                buffering = current.playbackState == Player.STATE_BUFFERING,
                ended = current.playbackState == Player.STATE_ENDED,
                positionMs = current.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                mediaIndex = current.currentMediaItemIndex.coerceAtLeast(0),
                mediaId = current.currentMediaItem?.mediaId,
                itemId = current.currentMediaItem?.mediaMetadata?.extras?.getString(EXTRA_ITEM_ID),
                episodeId = current.currentMediaItem?.mediaMetadata?.extras?.getString(EXTRA_EPISODE_ID),
                sessionId = current.currentMediaItem?.mediaMetadata?.extras?.getString(EXTRA_SESSION_ID),
                audioSessionId = current.audioSessionId,
            )
        }
    }

    private data class PendingPrepare(
        val playback: PlaybackStartInfo,
        val startIndex: Int,
        val startPositionMs: Long,
        val autoplay: Boolean,
    )

    companion object {
        const val EXTRA_ITEM_ID = "zaudio_item_id"
        const val EXTRA_EPISODE_ID = "zaudio_episode_id"
        const val EXTRA_SESSION_ID = "zaudio_session_id"
        const val EXTRA_TRACK_INDEX = "zaudio_track_index"
    }
}
