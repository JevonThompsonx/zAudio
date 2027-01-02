package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.LocalServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SeriesPagingTest {

    @Test
    fun fetchAllSeries_readsEveryPageUntilTheTotal() = runBlocking {
        LocalServer().use { server ->
            server.onRoute("GET", "/api/libraries/lib1/series") { exchange ->
                val query = exchange.requestURI.rawQuery.orEmpty()
                val body = if (query.contains("page=0")) {
                    """{"results":[{"id":"s1","name":"Alpha"}],"total":2,"page":0}"""
                } else {
                    """{"results":[{"id":"s2","name":"Beta"}],"total":2,"page":1}"""
                }
                server.reply(exchange, 200, body.toByteArray(Charsets.UTF_8))
            }

            val series = fetchAllSeries(AbsApiClient(baseUrl = server.baseUrl), "lib1")

            assertEquals(listOf("Alpha", "Beta"), series.map { it.name })
            val pages = server.seen.map { seen -> seen.query.orEmpty().split('&').single { it.startsWith("page=") } }
            assertEquals(listOf("page=0", "page=1"), pages)
        }
    }
}
