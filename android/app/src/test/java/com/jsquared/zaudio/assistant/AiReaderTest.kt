package com.jsquared.zaudio.assistant

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private typealias Answer = suspend () -> String

private fun says(text: String): Answer = { text }
private fun fails(why: String): Answer = { throw AiException(why) }

private class FakePhone(val small: Answer? = null, val large: Answer? = null) : PhoneTextModel {
    override suspend fun ask(system: String, user: String, most: Int, writes: Boolean): String? =
        (if (writes) large else small ?: large)?.invoke()
}

class FakeAiServer(
    val heard: String = "",
    val answer: suspend () -> String = { "" },
) : AiServer(Service("http://127.0.0.1:1", "k")) {
    val calls = mutableListOf<String>()
    override suspend fun chat(system: String, user: String): String {
        calls += "chat"
        return answer()
    }
    override suspend fun warm() { calls += "warm" }
    override suspend fun transcribe(audio: ByteArray): String {
        calls += "transcribe"
        return heard
    }
}

class AiReaderTest {
    private val prompt = AiPrompt("system", "user")
    private fun book(title: String, genre: String) =
        BookInfo(id = title, title = title, authors = listOf("Ann"), genres = listOf(genre))
    private val books = listOf(book("Night Road", "Horror"), book("Sun", "Romance"))

    @Test
    fun `the phone answers first and the server hears nothing`() = runTest {
        val server = FakeAiServer(answer = says("server"))
        val result = AiReader(AiPlace.AUTO, FakePhone(says("phone")), server).read(prompt, { it })
        assertEquals("phone", result.value)
        assertEquals(AiTier.PHONE, result.tier)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a tier that is not set up is passed over in silence`() = runTest {
        val result = AiReader(AiPlace.AUTO, FakePhone(), FakeAiServer(answer = says("server")))
            .read(prompt, { it })
        assertEquals(AiTier.SERVER, result.tier)
        assertTrue(result.failures.isEmpty())
    }

    @Test
    fun `a failure and an answer without sense go to the next tier`() = runTest {
        for (phone in listOf(fails("hot"), says("no"))) {
            val result = AiReader(AiPlace.AUTO, FakePhone(phone), FakeAiServer(answer = says("yes")))
                .read(prompt, { if (it == "yes") it else null })
            assertEquals(AiTier.SERVER, result.tier)
            assertEquals(AiTier.PHONE, result.failures.single().tier)
        }
    }

    @Test
    fun `phone only never reaches the server`() = runTest {
        val server = FakeAiServer(answer = says("server"))
        val reader = AiReader(AiPlace.PHONE_ONLY, FakePhone(fails("hot")), server)
        val error = assertThrowsSuspend(TiersExhausted::class.java) { reader.read(prompt, { it }) }
        assertEquals("hot", error.message)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `choosing phone only while the phone thinks stops the server`() = runTest {
        val server = FakeAiServer(answer = says("server"))
        var place = AiPlace.AUTO
        val phone = FakePhone({
            place = AiPlace.PHONE_ONLY
            throw AiException("hot")
        })
        val reader = AiReader(phone = phone, server = server, routeNow = { place })
        assertThrowsSuspend(TiersExhausted::class.java) { reader.read(prompt, { it }) }
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `stopping it does not start the next tier`() = runTest {
        val server = FakeAiServer(answer = says("server"))
        val reader = AiReader(AiPlace.AUTO, FakePhone({ throw AiCancelled() }), server)
        assertThrowsSuspend(AiCancelled::class.java) { reader.read(prompt, { it }) }
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `a model names the genre and the rules find the book`() = runTest {
        val reader = AiReader(AiPlace.AUTO, FakePhone(says("{\"genres\":[\"Horror\"]}")))
        val answer = askModel("something spooky", books, reader)
        assertEquals(listOf("Night Road"), answer.books.map { it.title })
        assertEquals(AiTier.PHONE, answer.tier)
        // "spooky" itself is in no book, and the owner should know.
        assertTrue(answer.closest)
    }

    @Test
    fun `words that fit nothing give way to the genre, and it says so`() {
        val answer = answerWith(SmartQuery(genres = listOf("Horror"), words = listOf("submarine")), books)
        assertTrue(answer.closest)
        assertEquals("Night Road", answer.books.single().title)
    }

    @Test
    fun `without any model the rules stand, with no error`() = runTest {
        val answer = askModel("spooky", books, AiReader(AiPlace.AUTO, FakePhone()))
        assertTrue(answer.books.isEmpty())
        assertNull(answer.tier)
        assertNull(answer.failure)
    }

    @Test
    fun `the small model on the phone never writes a recap`() = runTest {
        val server = FakeAiServer("Ann ran.", says("Ann ran away. She was"))
        val stages = mutableListOf<RecapStage>()
        val recap = makeRecap(
            AiReader(AiPlace.AUTO, FakePhone(says("Wrong.")), server), { ByteArray(4) }, { stages += it },
        )
        // The half sentence at the end is dropped.
        assertEquals("Ann ran away.", recap.summary)
        assertEquals(AiTier.SERVER, recap.tier)
        assertEquals(RecapStage.entries, stages)
        assertEquals(setOf("warm", "transcribe", "chat"), server.calls.toSet())
    }

    @Test
    fun `what was said is kept when no model can sum it up`() = runTest {
        val server = FakeAiServer("Ann ran.", fails("Busy."))
        val recap = makeRecap(AiReader(AiPlace.AUTO, FakePhone(), server), { ByteArray(4) })
        assertEquals("Ann ran.", recap.heard)
        assertNull(recap.summary)
        assertEquals("Busy.", recap.failure)
    }

    @Test
    fun `phone only sends no audio`() = runTest {
        val server = FakeAiServer("x", says("x"))
        val reader = AiReader(AiPlace.PHONE_ONLY, FakePhone(large = says("x")), server)
        assertThrowsSuspend(AiException::class.java) { makeRecap(reader, { ByteArray(4) }) }
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `closing it while the audio is cut sends no audio`() = runTest {
        val server = FakeAiServer("x", says("x"))
        val cutting = CompletableDeferred<Unit>()
        val job = launch {
            makeRecap(AiReader(AiPlace.AUTO, null, server), {
                cutting.complete(Unit)
                CompletableDeferred<ByteArray>().await()
            })
        }
        cutting.await()
        job.cancelAndJoin()
        assertFalse("transcribe" in server.calls)
    }

    @Test
    fun `long speech keeps its end`() {
        val long = recapPrompt("a".repeat(6000) + "end")
        assertTrue(long.user.endsWith("end"))
        assertTrue(long.user.length + long.system.length < 5400)
    }

    @Test
    fun `chat marks and half sentences are removed`() {
        assertEquals("Ann left. Bo stayed.", sentences("**Ann** left. Bo stayed. And th", 4))
        assertNull(sentences("no end", 4))
        assertEquals(
            "Mr. Hill left. Mrs. Hill, aged 3.5, stayed.",
            sentences("Mr. Hill left. Mrs. Hill, aged 3.5, stayed. Mr. Hill left.", 4),
        )
        assertEquals("他走了。", sentences("他走了。她留下了。", 1))
    }
}
