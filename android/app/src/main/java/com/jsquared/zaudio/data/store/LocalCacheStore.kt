package com.jsquared.zaudio.data.store

import android.content.Context
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LocalCacheStore(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val cacheDir: File get() = File(appContext.filesDir, "cache").apply { mkdirs() }
    private val unsyncedFile: File get() = File(cacheDir, "unsynced_sessions.json")
    private val historyFile: File get() = File(cacheDir, "playback_history.json")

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

    fun getUnsyncedSessions(): List<UnsyncedSession> = synchronized(lock) {
        readList(unsyncedFile, UnsyncedSession.serializer())
    }

    fun removeUnsyncedSession(id: String) {
        synchronized(lock) {
            val current = readList(unsyncedFile, UnsyncedSession.serializer()).filterNot { it.id == id }
            writeList(unsyncedFile, current, UnsyncedSession.serializer())
        }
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

    fun clearCache() {
        synchronized(lock) {
            val keep = setOf(unsyncedFile.name, historyFile.name)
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
        return runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(serializer), raw) }
            .getOrDefault(emptyList())
    }

    private fun <T> writeList(
        file: File,
        value: List<T>,
        serializer: kotlinx.serialization.KSerializer<T>,
    ) {
        val raw = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(serializer), value)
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

        internal fun sanitizeKey(key: String): String {
            val cleaned = key.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
            return cleaned.take(120).ifBlank { "entry" }
        }
    }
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
