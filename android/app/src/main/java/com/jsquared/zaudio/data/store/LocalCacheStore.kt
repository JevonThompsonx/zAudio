package com.jsquared.zaudio.data.store

import android.content.Context
import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

class LocalCacheStore(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val cacheDir: File get() = File(appContext.filesDir, "cache").apply { mkdirs() }
    private val unsyncedFile: File get() = File(cacheDir, "unsynced_sessions.json")
    private val pendingSyncFile: File get() = File(cacheDir, "pending_sync_events.json")
    private val historyFile: File get() = File(cacheDir, "playback_history.json")
    private val playbackEventsFile: File get() = File(cacheDir, "playback_history_events.json")
    private val progressFile: File get() = File(cacheDir, "playback_progress.json")

    fun saveJson(key: String, jsonString: String) {
        synchronized(lock) {
            atomicWrite(fileForKey(key), jsonString)
        }
    }

    fun loadJson(key: String): String? {
        synchronized(lock) {
            val file = fileForKey(key)
            if (!file.exists()) return null
            return runCatching { file.readText() }.getOrNull()
        }
    }

    fun enqueueUnsyncedSession(session: UnsyncedSession) {
        synchronized(lock) {
            val current = readList(unsyncedFile, UnsyncedSession.serializer()).toMutableList()
            val idx = current.indexOfFirst { it.id == session.id }
            if (idx >= 0) current[idx] = session else current.add(session)
            writeList(unsyncedFile, current, UnsyncedSession.serializer())
        }
    }

    fun getUnsyncedSessions(accountId: String? = null): List<UnsyncedSession> = synchronized(lock) {
        val legacy = readList(unsyncedFile, UnsyncedSession.serializer())
        // An entry whose session part is delivered only keeps sub-second listened time: nothing to show.
        val pending = readList(pendingSyncFile, PendingSync.serializer())
            .filter { (accountId == null || it.belongsTo(accountId)) && (!it.sessionDelivered || it.finished) }
            .map { it.toUnsyncedSession() }
        (legacy + pending).distinctBy { it.id }
    }

    fun removeUnsyncedSession(id: String) {
        synchronized(lock) {
            val current = readList(unsyncedFile, UnsyncedSession.serializer()).filterNot { it.id == id }
            writeList(unsyncedFile, current, UnsyncedSession.serializer())
        }
    }

    fun upsertPendingSync(session: PendingSync) {
        synchronized(lock) {
            val current = readList(pendingSyncFile, PendingSync.serializer()).toMutableList()
            val index = current.indexOfFirst { it.id == session.id }
            if (index >= 0) current[index] = session else current.add(session)
            writeList(pendingSyncFile, current, PendingSync.serializer())
        }
    }

    /** Pending syncs of one server account. Entries written before accounts were stored count for any account. */
    fun getPendingSyncs(accountId: String): List<PendingSync> = synchronized(lock) {
        readList(pendingSyncFile, PendingSync.serializer()).filter { it.belongsTo(accountId) }
    }

    fun removePendingSync(id: String) {
        synchronized(lock) {
            val current = readList(pendingSyncFile, PendingSync.serializer()).filterNot { it.id == id }
            writeList(pendingSyncFile, current, PendingSync.serializer())
        }
    }

    fun replacePendingSync(oldId: String, replacement: PendingSync) {
        synchronized(lock) {
            val current = readList(pendingSyncFile, PendingSync.serializer()).toMutableList()
            current.removeAll { it.id == oldId || it.id == replacement.id }
            current.add(replacement)
            writeList(pendingSyncFile, current, PendingSync.serializer())
        }
    }

    fun saveProgress(progress: PlaybackProgress) {
        synchronized(lock) {
            val current = readList(progressFile, PlaybackProgress.serializer()).toMutableList()
            val index = current.indexOfFirst {
                it.itemId == progress.itemId && it.episodeId == progress.episodeId &&
                    it.accountId == progress.accountId
            }
            if (index >= 0) current[index] = progress else current.add(progress)
            writeList(progressFile, current, PlaybackProgress.serializer())
        }
    }

    fun getProgress(itemId: String, episodeId: String?, accountId: String): PlaybackProgress? = synchronized(lock) {
        readList(progressFile, PlaybackProgress.serializer())
            .filter { it.itemId == itemId && it.episodeId == episodeId && (it.accountId == null || it.accountId == accountId) }
            .maxByOrNull { it.updatedAtMs }
    }

    fun recordHistory(entry: PlaybackHistoryEntry) {
        synchronized(lock) {
            val current = readList(historyFile, PlaybackHistoryEntry.serializer()).toMutableList()
            current.removeAll { it.itemId == entry.itemId && it.episodeId == entry.episodeId }
            current.add(0, entry)
            val trimmed = if (current.size > MAX_HISTORY) current.take(MAX_HISTORY) else current
            writeList(historyFile, trimmed, PlaybackHistoryEntry.serializer())
        }
    }

    fun getHistory(): List<PlaybackHistoryEntry> = synchronized(lock) {
        readList(historyFile, PlaybackHistoryEntry.serializer())
    }

    fun recordPlaybackEvent(event: PlaybackHistoryRecord) {
        synchronized(lock) {
            val current = readList(playbackEventsFile, PlaybackHistoryRecord.serializer()).toMutableList()
            current.add(event)
            val trimmed = if (current.size > MAX_EVENTS) {
                current.takeLast(MAX_EVENTS)
            } else {
                current
            }
            writeList(playbackEventsFile, trimmed, PlaybackHistoryRecord.serializer())
        }
    }

    fun getPlaybackEvents(): List<PlaybackHistoryRecord> = synchronized(lock) {
        readList(playbackEventsFile, PlaybackHistoryRecord.serializer())
    }

    fun clearCache() {
        synchronized(lock) {
            val keep = setOf(
                unsyncedFile.name,
                pendingSyncFile.name,
                historyFile.name,
                playbackEventsFile.name,
                progressFile.name,
            )
            cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name !in keep) {
                    file.delete()
                }
            }
        }
    }

    private fun fileForKey(key: String): File = File(cacheDir, sanitizeKey(key) + ".json")

    private fun <T> readList(
        file: File,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): List<T> {
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return json.decodeListOrSalvage(serializer, raw) {
            runCatching { file.copyTo(File(file.parentFile, file.name + ".damaged"), overwrite = true) }
        }
    }

    private fun <T> writeList(
        file: File,
        value: List<T>,
        serializer: kotlinx.serialization.KSerializer<T>,
    ) {
        val raw = json.encodeToString(ListSerializer(serializer), value)
        atomicWrite(file, raw)
    }

    private fun atomicWrite(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    companion object {
        private const val MAX_HISTORY = 100
        private const val MAX_EVENTS = 500

        internal fun sanitizeKey(key: String): String {
            val cleaned = key.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
            return cleaned.take(120).ifBlank { "entry" }
        }
    }
}

/**
 * Reads a list. When it does not decode, [onDamaged] runs first, so the caller can keep a copy, and
 * every entry that still can be read is returned: one bad entry never costs all the others.
 */
internal fun <T> Json.decodeListOrSalvage(serializer: KSerializer<T>, raw: String, onDamaged: () -> Unit): List<T> =
    try {
        decodeFromString(ListSerializer(serializer), raw)
    } catch (_: SerializationException) {
        onDamaged()
        val entries = runCatching { parseToJsonElement(raw) as? JsonArray }.getOrNull().orEmpty()
        entries.mapNotNull { runCatching { decodeFromJsonElement(serializer, it) }.getOrNull() }
    }

@Serializable
data class UnsyncedSession(
    val id: String,
    val itemId: String,
    val episodeId: String? = null,
    val currentTimeSec: Double,
    val timeListenedSec: Double,
    val durationSec: Double,
    val isFinished: Boolean,
    val recordedAtMs: Long,
)

@Serializable
data class PendingSync(
    val id: String,
    val accountId: String? = null,
    val serverSessionId: String? = null,
    val local: Boolean = false,
    val itemId: String,
    val episodeId: String? = null,
    val positionMs: Long,
    /** Listened time not yet counted by the server. Whole seconds are sent; the rest stays here. */
    val listenedMs: Long,
    val durationMs: Long,
    /** All listened time of a session the phone made itself: the server keeps the last number, it does not add. */
    val totalListenedMs: Long = 0L,
    val startedAtMs: Long = 0L,
    val startPositionMs: Long = 0L,
    val closeRequested: Boolean = false,
    /** Set when the session part was accepted; only the finished mark (if any) is still to send. */
    val sessionDelivered: Boolean = false,
    val finished: Boolean = false,
    val reason: String = "periodic",
    val updatedAtMs: Long,
) {
    fun belongsTo(activeAccountId: String): Boolean = accountId == null || accountId == activeAccountId

    fun toUnsyncedSession(): UnsyncedSession = UnsyncedSession(
        id = id,
        itemId = itemId,
        episodeId = episodeId,
        currentTimeSec = positionMs / 1000.0,
        timeListenedSec = listenedMs / 1000.0,
        durationSec = durationMs / 1000.0,
        isFinished = false,
        recordedAtMs = updatedAtMs,
    )
}

@Serializable
data class PlaybackProgress(
    val itemId: String,
    val accountId: String? = null,
    val episodeId: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val finished: Boolean = false,
    val updatedAtMs: Long,
    val sessionId: String? = null,
)

@Serializable
data class PlaybackHistoryEntry(
    val itemId: String,
    val episodeId: String? = null,
    val title: String,
    val author: String,
    val coverUrl: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val playedAtMs: Long,
)

@Serializable
data class PlaybackHistoryRecord(
    val id: String,
    val itemId: String,
    val episodeId: String? = null,
    val kind: String,
    val positionMs: Long,
    val listenedMs: Long = 0L,
    val atMs: Long,
)
