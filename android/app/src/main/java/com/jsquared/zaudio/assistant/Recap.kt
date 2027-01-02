package com.jsquared.zaudio.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.job
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class PieceNotReady : Exception("not ready")

enum class RecapStage { AUDIO, WORDS, SUMMARY }

data class Recap(
    val heard: String,
    val summary: String? = null,
    val tier: AiTier? = null,
    val failure: String? = null,
)

data class RecapState(
    val stage: RecapStage? = null,
    val heard: String = "",
    val summary: String? = null,
    val tier: AiTier? = null,
    val error: String? = null,
)

data class RecapTrack(val contentUrl: String)
data class RecapSession(val id: String, val audioTracks: List<RecapTrack> = emptyList())

interface RecapSource {
    suspend fun open(itemId: String, episodeId: String? = null): RecapSession
    suspend fun playlist(url: String): String
    suspend fun piece(url: String): ByteArray
    suspend fun close(sessionId: String)
}

const val recapLengthMinutes = 3

fun recapPrompt(heard: String): AiPrompt {
    val body = if (heard.length <= 4500) heard else heard.substring(heard.length - 4500)
    return AiPrompt(
        "You remind a listener where they stopped in an audiobook. Say in at most " +
            "four short sentences who is there and what just happened. Tell it from " +
            "outside, with names, never as \"I\". Use only the text given. Do not guess " +
            "what comes next.",
        body,
    )
}

fun canRecap(reader: AiReader): Boolean = reader.mayUseServer

fun segmentsBefore(
    playlist: String,
    position: Duration,
    back: Duration = 3.minutes,
): List<String> {
    val to = position.inWholeMilliseconds / 1000.0
    val from = to - back.inWholeMilliseconds / 1000.0
    val picked = mutableListOf<String>()
    var start = 0.0
    var length = 0.0
    for (line in playlist.split('\n').map { it.trim() }) {
        if (line.startsWith("#EXTINF:")) {
            length = line.substring(8).split(',').first().toDoubleOrNull() ?: 0.0
        } else if (line.isNotEmpty() && !line.startsWith("#")) {
            if (start < to && start + length > from) picked.add(line)
            start += length
        }
    }
    return picked
}

suspend fun makeRecap(
    reader: AiReader,
    audio: suspend () -> ByteArray,
    onStage: (RecapStage) -> Unit = {},
): Recap {
    if (!canRecap(reader)) throw AiException(RECAP_NOT_SET_UP)
    val server = reader.serverNow() ?: throw AiException(RECAP_NOT_SET_UP)
    onStage(RecapStage.AUDIO)
    val sound = coroutineScope {
        val warmDeferred = async { server.warm() }
        val audioBytes = audio()
        warmDeferred.await()
        audioBytes
    }
    if (!coroutineContext.isActive) throw CancellationException()
    if (!canRecap(reader)) throw AiException(RECAP_NOT_SET_UP)
    onStage(RecapStage.WORDS)
    val heard = server.transcribe(sound).trim()
    if (!coroutineContext.isActive) throw CancellationException()
    if (heard.isEmpty()) return Recap(heard)
    onStage(RecapStage.SUMMARY)
    return summarize(heard, reader)
}

suspend fun summarize(
    heard: String,
    reader: AiReader,
): Recap {
    return try {
        val result = reader.read(recapPrompt(heard), { answer ->
            sentences(answer, 4)
        }, writes = true)
        Recap(heard, summary = result.value, tier = result.tier)
    } catch (e: TiersExhausted) {
        Recap(heard, failure = e.message)
    }
}

class RecapAudio(val source: RecapSource) {
    suspend fun fetch(
        itemId: String,
        position: Duration,
        episodeId: String? = null,
    ): ByteArray {
        if (!coroutineContext.isActive) throw CancellationException()
        val session = source.open(itemId, episodeId)
        try {
            if (!coroutineContext.isActive) throw CancellationException()
            val tracks = session.audioTracks
            if (tracks.size != 1) throw AiException(RECAP_FAILED)
            val track = tracks.single()
            val url = track.contentUrl
            val folder = url.substring(0, url.lastIndexOf('/'))
            val playlist = source.playlist(url)
            val audio = java.io.ByteArrayOutputStream()
            for (name in segmentsBefore(playlist, position = position)) {
                if (!coroutineContext.isActive) throw CancellationException()
                audio.write(fetchSegment(pieceAddress(folder, name)))
            }
            if (audio.size() == 0) throw AiException(RECAP_FAILED)
            return audio.toByteArray()
        } finally {
            withContext(NonCancellable) {
                try {
                    source.close(session.id)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** A piece lies next to its list. Anything else could send the sign-in elsewhere. */
    private fun pieceAddress(folder: String, name: String): String {
        if (name.startsWith("/") || "://" in name || ".." in name) {
            throw AiException(RECAP_FAILED)
        }
        return "$folder/$name"
    }

    private suspend fun fetchSegment(path: String): ByteArray {
        for (attempt in 0..20) {
            if (!coroutineContext.isActive) throw CancellationException()
            try {
                return source.piece(path)
            } catch (e: PieceNotReady) {
                if (attempt == 20) throw e
                delay(500)
            }
        }
        error("unreachable")
    }
}

/** Runs one recap at a time. [RecapState.stage] is null when nothing runs. */
class RecapRunner(
    val reader: AiReader,
    val audio: RecapAudio,
    val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(RecapState())
    val state: StateFlow<RecapState> = _state.asStateFlow()
    private var job: Job? = null
    private var again: (() -> Unit)? = null

    fun start(itemId: String, episodeId: String?, position: Duration) {
        again = { start(itemId, episodeId, position) }
        run(RecapState(stage = RecapStage.AUDIO)) { onStage ->
            makeRecap(reader, { audio.fetch(itemId, position, episodeId) }, onStage)
        }
    }

    /** Sums up the words that are there already, or starts over without them. */
    fun retry() {
        val heard = _state.value.heard
        if (heard.isEmpty()) {
            again?.invoke()
            return
        }
        run(RecapState(stage = RecapStage.SUMMARY, heard = heard)) { summarize(heard, reader) }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = _state.value.copy(stage = null)
    }

    private fun run(begin: RecapState, work: suspend ((RecapStage) -> Unit) -> Recap) {
        job?.cancel()
        _state.value = begin
        job = scope.launch {
            val mine = currentCoroutineContext().job
            fun show(next: RecapState) {
                if (mine.isActive) _state.value = next
            }
            try {
                val recap = work { stage -> show(_state.value.copy(stage = stage)) }
                show(RecapState(null, recap.heard, recap.summary, recap.tier, recap.failure))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show(begin.copy(stage = null, error = e.message ?: RECAP_FAILED))
            }
        }
    }
}
