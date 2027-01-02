package com.jsquared.zaudio.data.api

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNotNull
import org.junit.Test

class AwaitTest {
    /** On a phone the caller is the main thread, and reading a socket there throws without a message. */
    @Test
    fun `the answer is read away from the calling thread`() = runBlocking {
        var readOn: Thread? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val source = object : ForwardingSource(Buffer().writeUtf8("x".repeat(200_000))) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    readOn = Thread.currentThread()
                    return super.read(sink, byteCount)
                }
            }.buffer()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(object : ResponseBody() {
                    override fun contentType(): MediaType? = null
                    override fun contentLength() = -1L
                    override fun source(): BufferedSource = source
                }).build()
        }.build()

        val text = client.newCall(Request.Builder().url("http://books.test/").build()).await().body.string()

        assertEquals(200_000, text.length)
        assertNotNull(readOn)
        assertNotSame(Thread.currentThread(), readOn)
    }
}
