package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.AbsApiClient
import com.jsquared.zaudio.data.api.LocalServer
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the library page request puts on the wire, checked against a local server. */
class LibraryRequestTest {
    @Test
    fun pageRequestSendsPageNumberSortDirectionAndBase64Filter() {
        LocalServer().use { server ->
            server.on("GET", "/api/libraries/lib-1/items", body = """{"results":[],"total":0,"limit":50,"page":1}""")
            val api = AbsApiClient(
                baseUrl = server.baseUrl,
                authHeadersProvider = { mapOf("Authorization" to "Bearer token-1") },
            )
            val filter = FilterOption(group = "genres", value = "Fantasy", label = "Fantasy").apiFilter()
            runBlocking {
                api.getLibraryItems(
                    libraryId = "lib-1",
                    limit = LIBRARY_PAGE_SIZE,
                    page = 1,
                    sort = LibrarySort.ADDED.apiKey,
                    desc = true,
                    filter = filter,
                )
            }

            val query = server.seen.single().query.orEmpty()
            assertEquals("50", param(query, "limit"))
            assertEquals("1", param(query, "page"))
            assertEquals("addedAt", param(query, "sort"))
            assertEquals("1", param(query, "desc"))
            // base64 of "Fantasy" ends in "==", which must arrive unchanged after decoding.
            assertEquals("genres.RmFudGFzeQ==", param(query, "filter"))
        }
    }

    @Test
    fun allFilterSendsNoFilterParameter() {
        LocalServer().use { server ->
            server.on("GET", "/api/libraries/lib-1/items", body = """{"results":[],"total":0}""")
            val api = AbsApiClient(baseUrl = server.baseUrl, authHeadersProvider = { emptyMap() })
            runBlocking {
                api.getLibraryItems(
                    libraryId = "lib-1",
                    limit = LIBRARY_PAGE_SIZE,
                    page = 0,
                    sort = LibrarySort.TITLE.apiKey,
                    desc = false,
                    filter = FilterOption("all", "", "All").apiFilter(),
                )
            }
            val query = server.seen.single().query.orEmpty()
            assertEquals(null, queryParams(query)["filter"])
            assertEquals("0", param(query, "desc"))
        }
    }

    private fun param(query: String, name: String): String? = queryParams(query)[name]

    private fun queryParams(query: String): Map<String, String> =
        query.split("&").filter { it.isNotEmpty() }.associate { part ->
            val name = part.substringBefore("=")
            val value = part.substringAfter("=", "")
            name to URLDecoder.decode(value, "UTF-8")
        }
}
