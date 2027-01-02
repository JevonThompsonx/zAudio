package com.jsquared.zaudio.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@UnstableApi
internal fun playbackDataSourceFactory(context: Context): DefaultDataSource.Factory =
    DefaultDataSource.Factory(
        context,
        OkHttpDataSource.Factory { request -> PlaybackHttp.client().newCall(request) },
    )

@UnstableApi
class PlaybackService : MediaLibraryService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var skipPlayer: ConfigurableSkipPlayer? = null
    private var mediaSession: MediaLibraryService.MediaLibrarySession? = null
    private var coverLoader: PlaybackCoverLoader? = null

    /** Opens server addresses with the account's client, and downloaded files from the phone. */
    private val dataSourceFactory: DefaultDataSource.Factory by lazy { playbackDataSourceFactory(this) }

    private val mediaSourceFactory: DefaultMediaSourceFactory by lazy {
        DefaultMediaSourceFactory(this).setDataSourceFactory(dataSourceFactory)
    }

    override fun onCreate() {
        super.onCreate()
        coverLoader = PlaybackCoverLoader(this)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs((bridge?.playbackSettings()?.skipBackSeconds ?: 10) * 1000L)
            .setSeekForwardIncrementMs((bridge?.playbackSettings()?.skipForwardSeconds ?: 30) * 1000L)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
        val wrapped = ConfigurableSkipPlayer(exo) { bridge?.playbackSettings() }
        player = exo
        skipPlayer = wrapped
        val bitmapLoader = DataSourceBitmapLoader(
            DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(),
            dataSourceFactory,
        )
        mediaSession = MediaLibraryService.MediaLibrarySession.Builder(this, wrapped, SessionCallback())
            .setId("zaudio-${UUID.randomUUID()}")
            .setSessionActivity(createSessionActivityPendingIntent())
            .setBitmapLoader(bitmapLoader)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibraryService.MediaLibrarySession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val current = skipPlayer
        if (current != null && !current.isPlaying) {
            current.pause()
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.launch {
            runCatching { onSessionReleased?.invoke() }
        }
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
        skipPlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createSessionActivityPendingIntent(): PendingIntent {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private inner class SessionCallback : MediaLibraryService.MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .add(Player.COMMAND_SEEK_BACK)
                .add(Player.COMMAND_SEEK_FORWARD)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailablePlayerCommands(commands)
                .build()
        }

        override fun onGetLibraryRoot(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(AbsPlaybackBridge.ROOT)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("zAudio")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            val activeBrowser = browserDelegate
            if (activeBrowser == null) {
                future.set(LibraryResult.ofItemList(emptyList(), params))
                return future
            }
            serviceScope.launch {
                val size = pageSize.takeIf { it in 1..100 } ?: 80
                val nodes = runCatching { activeBrowser.children(parentId, page, size) }
                    .getOrDefault(emptyList())
                val items = nodes.map { node ->
                    node.toMediaItem(coverLoader?.loadArtworkBytes(node.coverUrl))
                }
                future.set(LibraryResult.ofItemList(items, params))
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            val activeBrowser = browserDelegate
            if (activeBrowser == null) {
                future.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
                return future
            }
            serviceScope.launch {
                try {
                    val node = activeBrowser.describe(mediaId)
                    future.set(
                        if (node != null) {
                            LibraryResult.ofItem(node.toMediaItem(), null)
                        } else {
                            LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                        },
                    )
                } catch (cancellation: CancellationException) {
                    future.cancel(true)
                    throw cancellation
                } catch (error: Exception) {
                    future.setException(error)
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = Futures.immediateFuture(LibraryResult.ofVoid())

        override fun onGetSearchResult(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            val activeBrowser = browserDelegate
            if (activeBrowser == null || query.isBlank()) {
                future.set(LibraryResult.ofItemList(emptyList(), params))
                return future
            }
            serviceScope.launch {
                val size = pageSize.takeIf { it in 1..100 } ?: 20
                val all = runCatching { activeBrowser.search(query) }.getOrDefault(emptyList())
                val items = all.drop(page * size).take(size).map { node ->
                    node.toMediaItem(coverLoader?.loadArtworkBytes(node.coverUrl))
                }
                future.set(LibraryResult.ofItemList(items, params))
            }
            return future
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            val activeBridge = bridge
            val unit = mediaItems.firstOrNull { it.playableIds() != null }
            if (activeBridge == null || unit == null || mediaItems.all { it.localConfiguration?.uri != null }) {
                future.set(MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs))
                return future
            }
            // One book or episode per playback: the first playable item is the one that plays.
            val (itemId, episodeId) = checkNotNull(unit.playableIds())
            serviceScope.launch {
                try {
                    val info = activeBridge.preparePlayback(itemId, episodeId).getOrThrow()
                    adoptedPlaybackStartInfo = info
                    activeBridge.saveSnapshot(info.toSnapshot(activeBridge.loadSnapshot()))
                    val target = Timeline.fromTracks(info.tracks).seek(
                        if (startPositionMs != C.TIME_UNSET) startPositionMs else info.initialPositionMs,
                    )
                    val items = info.tracks.mapIndexed { index, track -> buildPlayableMediaItem(info, track, index) }
                    future.set(MediaSession.MediaItemsWithStartPosition(items, target.mediaIndex, target.positionInTrackMs))
                } catch (cancellation: CancellationException) {
                    future.cancel(true)
                    throw cancellation
                } catch (error: Exception) {
                    future.setException(error)
                }
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            if (mediaItems.all { it.localConfiguration?.uri != null }) {
                return Futures.immediateFuture(mediaItems)
            }
            val future = SettableFuture.create<List<MediaItem>>()
            val activeBridge = bridge
            if (activeBridge == null) {
                future.set(mediaItems)
                return future
            }
            serviceScope.launch {
                val resolved = mutableListOf<MediaItem>()
                for (item in mediaItems) {
                    val ids = item.playableIds() ?: continue
                    val info = activeBridge.preparePlayback(ids.first, ids.second).getOrNull() ?: continue
                    adoptedPlaybackStartInfo = info
                    activeBridge.saveSnapshot(info.toSnapshot(activeBridge.loadSnapshot()))
                    info.tracks.forEachIndexed { index, track ->
                        resolved += buildPlayableMediaItem(info, track, index)
                    }
                }
                future.set(resolved)
            }
            return future
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            val activeBridge = bridge
            if (activeBridge == null) {
                future.setException(IllegalStateException("Playback is unavailable"))
                return future
            }
            serviceScope.launch {
                val snapshot = activeBridge.loadSnapshot()
                if (snapshot == null || snapshot.tracks.isEmpty()) {
                    future.setException(NoSuchElementException("No saved playback"))
                    return@launch
                }
                val info = snapshot.toPlaybackStartInfo()
                adoptedPlaybackStartInfo = info
                val target = Timeline.fromTracks(info.tracks).seek(snapshot.positionMs)
                val items = info.tracks.mapIndexed { index, track -> buildPlayableMediaItem(info, track, index) }
                future.set(
                    MediaSession.MediaItemsWithStartPosition(
                        items,
                        target.mediaIndex,
                        target.positionInTrackMs,
                    ),
                )
            }
            return future
        }
    }

    private fun BrowseNode.toMediaItem(artwork: ByteArray? = null): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtist(subtitle)
            .setIsBrowsable(browsable)
            .setIsPlayable(playable)
            .apply {
                if (artwork?.isNotEmpty() == true) {
                    setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                } else {
                    coverUrl?.let { setArtworkUri(android.net.Uri.parse(it)) }
                }
                val extras = Bundle()
                itemId?.let { extras.putString(MediaControllerPlaybackEngine.EXTRA_ITEM_ID, it) }
                episodeId?.let { extras.putString(MediaControllerPlaybackEngine.EXTRA_EPISODE_ID, it) }
                setExtras(extras)
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildPlayableMediaItem(info: PlaybackStartInfo, track: QueueTrack, index: Int): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(info.title.ifBlank { track.title })
            .setArtist(info.author)
            .setAlbumArtist(info.author)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .apply {
                if (info.coverBytes?.isNotEmpty() == true) {
                    setArtworkData(info.coverBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                } else {
                    info.coverUrl?.let { setArtworkUri(android.net.Uri.parse(it)) }
                }
                val extras = Bundle().apply {
                    putString(MediaControllerPlaybackEngine.EXTRA_ITEM_ID, info.itemId)
                    putString(MediaControllerPlaybackEngine.EXTRA_EPISODE_ID, info.episodeId)
                    putString(MediaControllerPlaybackEngine.EXTRA_SESSION_ID, info.sessionId)
                    putInt(MediaControllerPlaybackEngine.EXTRA_TRACK_INDEX, index)
                }
                setExtras(extras)
            }
            .build()
        return MediaItem.Builder()
            .setMediaId("${info.itemId}:${info.episodeId ?: "book"}:$index")
            .setUri(track.playbackUri())
            .setMimeType(track.mimeType)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.playableIds(): Pair<String, String?>? {
        mediaMetadata.extras?.let { extras ->
            val itemId = extras.getString(MediaControllerPlaybackEngine.EXTRA_ITEM_ID)
            if (!itemId.isNullOrBlank()) {
                return itemId to extras.getString(MediaControllerPlaybackEngine.EXTRA_EPISODE_ID)
            }
        }
        return when {
            mediaId.startsWith(AbsPlaybackBridge.EPISODE_PREFIX) -> {
                val parts = mediaId.split(":")
                if (parts.size >= 3) parts[1] to parts[2] else null
            }
            mediaId.startsWith(AbsPlaybackBridge.ITEM_PREFIX) ->
                mediaId.removePrefix(AbsPlaybackBridge.ITEM_PREFIX) to null
            else -> null
        }
    }

    /** The snapshot a car or headset start leaves behind. It keeps the speed and, for the same item, the queue. */
    private fun PlaybackStartInfo.toSnapshot(previous: PlaybackSnapshot?): PlaybackSnapshot {
        val entry = QueueEntry(itemId, episodeId, title, author, coverUrl, durationMs)
        val sameItem = previous?.takeIf { it.entry.itemId == itemId && it.entry.episodeId == episodeId }
        return PlaybackSnapshot(
            entry = entry,
            sessionId = sessionId,
            tracks = tracks,
            chapters = chapters,
            positionMs = initialPositionMs,
            durationMs = durationMs,
            speed = previous?.speed?.takeIf { it > 0f } ?: 1.0f,
            isOffline = isOffline,
            queue = sameItem?.queue?.takeIf { it.isNotEmpty() } ?: listOf(entry),
            queueIndex = sameItem?.queueIndex ?: 0,
            savedAtMs = System.currentTimeMillis(),
        )
    }

    private fun PlaybackSnapshot.toPlaybackStartInfo(): PlaybackStartInfo = PlaybackStartInfo(
        sessionId = sessionId,
        itemId = entry.itemId,
        episodeId = entry.episodeId,
        title = entry.title,
        author = entry.author,
        coverUrl = entry.coverUrl,
        tracks = tracks,
        chapters = chapters,
        initialPositionMs = positionMs,
        durationMs = durationMs,
        isOffline = isOffline,
    )

    private class ConfigurableSkipPlayer(
        private val delegate: ExoPlayer,
        private val settingsProvider: () -> PlaybackSettings?,
    ) : androidx.media3.common.ForwardingPlayer(delegate) {
        override fun seekBack() = seekBy((settingsProvider()?.skipBackSeconds ?: 10) * -1000L)

        override fun seekForward() = seekBy((settingsProvider()?.skipForwardSeconds ?: 30) * 1000L)

        override fun seekToPrevious() = seekBack()

        override fun seekToNext() = seekForward()

        private fun seekBy(deltaMs: Long) {
            val timeline = delegate.currentTimeline
            if (timeline.isEmpty) {
                delegate.seekTo((delegate.currentPosition + deltaMs).coerceAtLeast(0L))
                return
            }
            // An unknown duration (C.TIME_UNSET) must not make coerceIn throw: treat it as no limit.
            fun knownDuration(window: androidx.media3.common.Timeline.Window): Long =
                window.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
            var index = delegate.currentMediaItemIndex
            var position = delegate.currentPosition + deltaMs
            val window = androidx.media3.common.Timeline.Window()
            while (position < 0L && index > 0) {
                timeline.getWindow(index, window)
                position += knownDuration(window).takeIf { it != Long.MAX_VALUE } ?: 0L
                index -= 1
            }
            while (index < timeline.windowCount - 1) {
                timeline.getWindow(index, window)
                if (position <= knownDuration(window)) break
                position -= knownDuration(window)
                index += 1
            }
            timeline.getWindow(index, window)
            // Past the end of the book stays at its end; before the start stays at zero.
            delegate.seekTo(index, position.coerceIn(0L, knownDuration(window)))
        }
    }

    companion object {
        @Volatile
        var bridge: PlaybackBridge? = null

        /** The item a car, headset or lock screen started. PlayerController adopts it once. */
        @Volatile
        var adoptedPlaybackStartInfo: PlaybackStartInfo? = null

        @Volatile
        var browserDelegate: PlaybackBrowser? = null

        @Volatile
        var onSessionReleased: (() -> Unit)? = null
    }
}
