package com.jsquared.zaudio.assistant

import com.jsquared.zaudio.data.api.AbsDirectCalls
import com.jsquared.zaudio.data.api.ApiException
import okhttp3.OkHttpClient

/** Cuts the last minutes of a book on the Audiobookshelf server, the way the recap needs them. */
class AbsRecapSource(
    private val baseUrl: () -> String?,
    private val headers: () -> Map<String, String>,
    private val http: () -> OkHttpClient,
    private val onUnauthorized: (suspend () -> Boolean)? = null,
) : RecapSource {
    private val calls get() = AbsDirectCalls(baseUrl, headers, http(), onUnauthorized)

    override suspend fun open(itemId: String, episodeId: String?): RecapSession {
        val answer = calls.startRecapSession(itemId, episodeId)
        val tracks = answer.audioTracks.mapNotNull { track -> track.contentUrl?.let { RecapTrack(it) } }
        return RecapSession(id = answer.id, audioTracks = tracks)
    }

    override suspend fun playlist(url: String): String = calls.getText(url)

    /** 404 means the server has not written this piece yet. The caller waits and asks again. */
    override suspend fun piece(url: String): ByteArray {
        try {
            return calls.getBytes(url)
        } catch (e: ApiException) {
            if (e.code == 404) throw PieceNotReady()
            throw e
        }
    }

    override suspend fun close(sessionId: String) = calls.closeSession(sessionId)
}
