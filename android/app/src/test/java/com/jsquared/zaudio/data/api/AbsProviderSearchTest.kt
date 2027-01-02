package com.jsquared.zaudio.data.api

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsProviderSearchTest {

    // Shape copied from a real server answer (made-up library, public metadata source).
    private val bookAnswer = """
        [{"title":"Dune Messiah","subtitle":"Book Two in the Dune Chronicles","author":"Frank Herbert",
          "narrator":"Scott Brick, Euan Morton","publisher":"Macmillan Audio","publishedYear":"2007",
          "description":"<p>Frank Herbert's second installment</p>","cover":"https://example.com/a.jpg",
          "asin":"B002V8H660","isbn":"9781427202376","genres":["Science Fiction & Fantasy"],
          "tags":["Classics"],"series":[{"series":"Dune","sequence":"2"}],"language":"English",
          "duration":537,"region":"us","rating":"4.4","abridged":false,"explicit":false}]
    """.trimIndent()

    @Test
    fun `book search sends provider, item, title and author and reads the answer`() = runBlocking {
        LocalServer().use { server ->
            server.on("GET", "/api/search/books", body = bookAnswer)
            val api = AbsApiClient(baseUrl = server.baseUrl, authHeaders = mapOf("Authorization" to "Bearer t"))

            val found = api.searchBooks(provider = "audible", itemId = "item-1", title = "Dune Messiah", author = "Frank Herbert")

            val sent = server.seen.single()
            assertTrue(sent.query!!.contains("provider=audible"))
            assertTrue(sent.query!!.contains("id=item-1"))
            assertTrue(sent.query!!.contains("title=Dune+Messiah") || sent.query!!.contains("title=Dune%20Messiah"))
            assertTrue(sent.query!!.contains("author=Frank+Herbert") || sent.query!!.contains("author=Frank%20Herbert"))
            assertEquals("Bearer t", sent.authorization)
            val book = found.single()
            assertEquals("Dune Messiah", book.title)
            assertEquals("Frank Herbert", book.author)
            assertEquals(537.0, book.duration!!, 0.0)
            assertEquals("2", book.series.single().sequence)
            assertEquals("https://example.com/a.jpg", book.cover)
        }
    }

    @Test
    fun `book search leaves out an author that is not known`() = runBlocking {
        LocalServer().use { server ->
            server.on("GET", "/api/search/books", body = "[]")
            AbsApiClient(baseUrl = server.baseUrl).searchBooks("audible", "item-1", "Dune", author = null)

            assertFalse(server.seen.single().query!!.contains("author"))
        }
    }

    @Test
    fun `cover search returns the links in results`() = runBlocking {
        LocalServer().use { server ->
            server.on(
                "GET",
                "/api/search/covers",
                body = """{"results":["https://example.com/1.jpg","https://example.com/2.jpg"]}""",
            )
            val links = AbsApiClient(baseUrl = server.baseUrl).searchCovers("google", "item-1", "Dune")

            assertEquals(listOf("https://example.com/1.jpg", "https://example.com/2.jpg"), links)
            assertFalse(server.seen.single().query!!.contains("isPodcast"))
        }
    }

    @Test
    fun `cover search for a podcast says so`() = runBlocking {
        LocalServer().use { server ->
            server.on("GET", "/api/search/covers", body = """{"results":[]}""")
            AbsApiClient(baseUrl = server.baseUrl).searchCovers("itunes", "item-2", "The Tidal Hour", isPodcast = true)

            assertTrue(server.seen.single().query!!.contains("isPodcast=1"))
        }
    }

    @Test
    fun `providers decode into the three lists`() = runBlocking {
        LocalServer().use { server ->
            server.on(
                "GET",
                "/api/search/providers",
                body = """{"providers":{"books":[{"value":"audible","text":"Audible.com"}],""" +
                    """"booksCovers":[{"value":"best","text":"Best"}],"podcasts":[{"value":"itunes","text":"iTunes"}]}}""",
            )
            val providers = AbsApiClient(baseUrl = server.baseUrl).getMetadataProviders().providers

            assertEquals("audible", providers.books.single().value)
            assertEquals("Best", providers.booksCovers.single().text)
            assertEquals("itunes", providers.podcasts.single().value)
        }
    }
}
