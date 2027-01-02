package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.data.api.AbsAuthorRef
import com.jsquared.zaudio.data.api.AbsBookMetadata
import com.jsquared.zaudio.data.api.AbsJson
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsMedia
import com.jsquared.zaudio.data.api.AbsProviderSeries
import com.jsquared.zaudio.data.api.AbsSearchBook
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditDraftTest {

    private val original = EditDraft(
        title = "Dune",
        authors = "Frank Herbert",
        narrators = "Scott Brick",
        series = listOf(SeriesField("Dune", "1")),
        genres = "Science Fiction",
        tags = "classic",
        year = "1965",
        language = "English",
    )

    private fun bookBody(draft: EditDraft, ids: Map<String, String> = emptyMap()): JsonObject? =
        editBody(original, draft, isPodcast = false, authorIds = ids)

    @Test
    fun `nothing changed means nothing is sent`() {
        assertTrue(editChanges(original, original, isPodcast = false).isEmpty())
        assertNull(bookBody(original))
    }

    @Test
    fun `spaces around a value are not a change`() {
        val draft = original.copy(title = "  Dune  ")
        assertNull(bookBody(draft))
    }

    @Test
    fun `only the changed book field is sent, inside metadata`() {
        val draft = original.copy(title = "Dune (Revised)")

        val body = bookBody(draft)!!

        assertEquals(setOf("metadata"), body.keys)
        assertEquals(setOf("title"), body["metadata"]!!.jsonObject.keys)
        assertEquals("Dune (Revised)", body["metadata"]!!.jsonObject["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a renamed author keeps the id of an author whose name stays`() {
        val draft = original.copy(authors = "Frank Herbert, Brian Herbert")

        val authors = bookBody(draft, ids = mapOf("Frank Herbert" to "author-1"))!!
            .getValue("metadata").jsonObject.getValue("authors").jsonArray

        assertEquals(2, authors.size)
        assertEquals("author-1", authors[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("Brian Herbert", authors[1].jsonObject["name"]!!.jsonPrimitive.content)
        assertNull(authors[1].jsonObject["id"])
    }

    @Test
    fun `series changes are sent as a whole list with sequence`() {
        val draft = original.copy(series = listOf(SeriesField("Dune", "2"), SeriesField("Dune Prelude", "")))

        val series = bookBody(draft)!!.getValue("metadata").jsonObject.getValue("series").jsonArray

        assertEquals("Dune", series[0].jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("2", series[0].jsonObject["sequence"]!!.jsonPrimitive.content)
        assertEquals("", series[1].jsonObject["sequence"]!!.jsonPrimitive.content)
    }

    @Test
    fun `tags are sent at the top level, not in metadata`() {
        val body = bookBody(original.copy(tags = "classic, space opera"))!!

        assertEquals(listOf("classic", "space opera"), body["tags"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertFalse(body.containsKey("metadata"))
    }

    @Test
    fun `a cleared year is sent as empty text`() {
        val body = bookBody(original.copy(year = ""))!!

        assertEquals("", body["metadata"]!!.jsonObject["publishedYear"]!!.jsonPrimitive.content)
    }

    @Test
    fun `changes list names the fields in the order of the form`() {
        val draft = original.copy(title = "Dune 2", year = "1969")

        val changes = editChanges(original, draft, isPodcast = false)

        assertEquals(listOf("Title", "Year"), changes.map { it.label })
        assertEquals("Dune", changes[0].before)
        assertEquals("Dune 2", changes[0].after)
    }

    @Test
    fun `podcast sends episode limits as numbers at the top level`() {
        val before = EditDraft(title = "The Tidal Hour", maxEpisodesToKeep = "0", maxNewEpisodesToDownload = "3")
        val after = before.copy(maxEpisodesToKeep = "10", autoDownloadEpisodes = true)

        val body = editBody(before, after, isPodcast = true)!!

        assertEquals(10, body["maxEpisodesToKeep"]!!.jsonPrimitive.content.toInt())
        assertTrue(body["autoDownloadEpisodes"]!!.jsonPrimitive.content.toBoolean())
        assertFalse(body.containsKey("maxNewEpisodesToDownload"))
        assertFalse(body.containsKey("metadata") && body["metadata"]!!.jsonObject.containsKey("title"))
    }

    @Test
    fun `a blank title stops saving`() {
        val problems = draftProblems(original.copy(title = "   "), isPodcast = false)

        assertEquals(listOf("Title cannot be empty."), problems)
    }

    @Test
    fun `year must be a number and episode limits whole numbers`() {
        assertEquals(
            listOf("Year must be a number, for example 2007."),
            draftProblems(original.copy(year = "19x5"), isPodcast = false),
        )
        assertEquals(
            listOf("Episode limits must be whole numbers, 0 for no limit."),
            draftProblems(EditDraft(title = "Pod", maxEpisodesToKeep = "-1"), isPodcast = true),
        )
        assertTrue(draftProblems(original, isPodcast = false).isEmpty())
    }

    @Test
    fun `a series number without a name stops saving`() {
        val problems = draftProblems(original.copy(series = listOf(SeriesField("", "4"))), isPodcast = false)

        assertEquals(listOf("A series needs a name when it has a number."), problems)
    }

    private val found = AbsSearchBook(
        title = "Dune Messiah",
        subtitle = "Book Two",
        author = "Frank Herbert",
        narrator = "",
        publishedYear = "1969",
        description = "<p>Second book</p>",
        cover = "https://example.com/c.jpg",
        isbn = "9781427202376",
        genres = listOf("Science Fiction"),
        series = listOf(AbsProviderSeries("Dune", "2")),
        explicit = false,
    )

    @Test
    fun `match rows offer only what the source has and mark what differs`() {
        val rows = matchRows(original, found)

        assertEquals(
            listOf(
                MatchField.TITLE,
                MatchField.SUBTITLE,
                MatchField.AUTHORS,
                MatchField.SERIES,
                MatchField.GENRES,
                MatchField.YEAR,
                MatchField.DESCRIPTION,
                MatchField.ISBN,
                MatchField.EXPLICIT,
                MatchField.COVER,
            ),
            rows.map { it.field },
        )
        val authorRow = rows.single { it.field == MatchField.AUTHORS }
        assertFalse(authorRow.differs)
        assertTrue(rows.single { it.field == MatchField.TITLE }.differs)
        assertEquals("Second book", rows.single { it.field == MatchField.DESCRIPTION }.found)
    }

    @Test
    fun `applying a match takes only the ticked fields`() {
        val result = applyMatch(original, found, setOf(MatchField.TITLE, MatchField.SERIES))

        assertEquals("Dune Messiah", result.title)
        assertEquals(listOf(SeriesField("Dune", "2")), result.series)
        assertEquals("1965", result.year)
        assertEquals("Frank Herbert", result.authors)
    }

    @Test
    fun `a cover is only taken when it is ticked and the source has one`() {
        assertTrue(wantsCover(setOf(MatchField.COVER), found))
        assertFalse(wantsCover(setOf(MatchField.TITLE), found))
        assertFalse(wantsCover(setOf(MatchField.COVER), found.copy(cover = null)))
    }

    @Test
    fun `the form of a recorded item matches the item it came from`() {
        val stream = javaClass.classLoader!!.getResourceAsStream("abs/item.json")!!
        val item: AbsLibraryItem = AbsJson.decodeFromString(stream.bufferedReader().use { it.readText() })

        val form = draftFromItem(item)

        assertTrue(form.title.isNotBlank())
        assertTrue(editChanges(form, form, isPodcast = false).isEmpty())
        val ids = authorIdsOf(item)
        assertTrue(ids.keys.all { it in splitNames(form.authors) })
    }

    @Test
    fun `author names and series are read from the item media`() {
        val item = AbsLibraryItem(
            media = AbsMedia(
                metadata = AbsBookMetadata(
                    title = "Book",
                    authors = listOf(AbsAuthorRef(id = "a1", name = "Ann Author")),
                    series = listOf(com.jsquared.zaudio.data.api.AbsSeriesRef(id = "s1", name = "Saga", sequence = "3")),
                ),
            ),
        )

        val form = draftFromItem(item)

        assertEquals("Ann Author", form.authors)
        assertEquals(listOf(SeriesField("Saga", "3")), form.series)
        assertEquals(mapOf("Ann Author" to "a1"), authorIdsOf(item))
    }

    @Test
    fun `a cover address must be a web address`() {
        assertNull(webAddressProblem("https://example.com/cover.jpg"))
        assertNull(webAddressProblem("  http://example.com/a.png  "))
        assertEquals("Type a web address first.", webAddressProblem("   "))
        assertEquals("The address must start with https:// or http://.", webAddressProblem("file:///sdcard/a.jpg"))
        assertEquals("The address must start with https:// or http://.", webAddressProblem("example.com/a.jpg"))
        assertEquals("The address is missing its server name.", webAddressProblem("https://"))
    }
}
