package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.api.AbsSearchBook
import com.jsquared.zaudio.data.api.displayAuthor
import com.jsquared.zaudio.data.api.isPodcast
import com.jsquared.zaudio.ui.screens.htmlToPlainText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// Plain rules for the edit screen: what is in the form, what changed, what to send.
// Only changed fields go to the server. Nothing here talks to the network.

data class SeriesField(val name: String, val sequence: String)

/** The form values. Lists are typed as text, split by commas when compared or sent. */
data class EditDraft(
    val title: String = "",
    val subtitle: String = "",
    val authors: String = "",
    val narrators: String = "",
    val series: List<SeriesField> = emptyList(),
    val genres: String = "",
    val tags: String = "",
    val year: String = "",
    val publisher: String = "",
    val description: String = "",
    val isbn: String = "",
    val asin: String = "",
    val language: String = "",
    val explicit: Boolean = false,
    val abridged: Boolean = false,
    val author: String = "",
    val releaseDate: String = "",
    val feedUrl: String = "",
    val imageUrl: String = "",
    val itunesPageUrl: String = "",
    val itunesId: String = "",
    val itunesArtistId: String = "",
    val podcastType: String = "",
    val autoDownloadEpisodes: Boolean = false,
    val maxEpisodesToKeep: String = "",
    val maxNewEpisodesToDownload: String = "",
)

/** One field that differs, with both values as the person reads them. */
data class FieldChange(val label: String, val before: String, val after: String)

/** Splits a comma list into trimmed, non-empty names. */
fun splitNames(text: String): List<String> = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }

private fun yesNo(value: Boolean): String = if (value) "Yes" else "No"

private fun seriesText(list: List<SeriesField>): String =
    list.joinToString(", ") { s -> if (s.sequence.isBlank()) s.name else "${s.name} #${s.sequence}" }

/** The form values of an item as the server has them now. */
fun draftFromItem(item: AbsLibraryItem): EditDraft {
    val media = item.media
    val metadata = media?.metadata
    val authorNames = metadata?.authors.orEmpty().mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }
    return if (item.isPodcast) {
        EditDraft(
            title = metadata?.title.orEmpty(),
            author = metadata?.author.orEmpty(),
            description = metadata?.description.orEmpty(),
            releaseDate = metadata?.releaseDate.orEmpty(),
            genres = metadata?.genres.orEmpty().joinToString(", "),
            tags = media?.tags.orEmpty().joinToString(", "),
            feedUrl = metadata?.feedUrl.orEmpty(),
            imageUrl = metadata?.imageUrl.orEmpty(),
            itunesPageUrl = metadata?.itunesPageUrl.orEmpty(),
            itunesId = metadata?.itunesId.orEmpty(),
            itunesArtistId = metadata?.itunesArtistId.orEmpty(),
            podcastType = metadata?.type.orEmpty(),
            explicit = metadata?.explicit == true,
            language = metadata?.language.orEmpty(),
            autoDownloadEpisodes = media?.autoDownloadEpisodes == true,
            maxEpisodesToKeep = media?.maxEpisodesToKeep?.toString().orEmpty(),
            maxNewEpisodesToDownload = media?.maxNewEpisodesToDownload?.toString().orEmpty(),
        )
    } else {
        EditDraft(
            title = metadata?.title.orEmpty(),
            subtitle = metadata?.subtitle.orEmpty(),
            authors = (authorNames.ifEmpty { listOfNotNull(metadata?.authorName) }).joinToString(", "),
            narrators = metadata?.narrators.orEmpty().joinToString(", "),
            series = metadata?.series.orEmpty().mapNotNull { s ->
                s.name?.takeIf { it.isNotBlank() }?.let { SeriesField(it, s.sequence.orEmpty()) }
            },
            genres = metadata?.genres.orEmpty().joinToString(", "),
            tags = media?.tags.orEmpty().joinToString(", "),
            year = metadata?.publishedYear.orEmpty(),
            publisher = metadata?.publisher.orEmpty(),
            description = metadata?.description.orEmpty(),
            isbn = metadata?.isbn.orEmpty(),
            asin = metadata?.asin.orEmpty(),
            language = metadata?.language.orEmpty(),
            explicit = metadata?.explicit == true,
            abridged = metadata?.abridged == true,
        )
    }
}

/** Value of one field as the person reads it, for the change list. */
private fun fieldsOf(draft: EditDraft, isPodcast: Boolean): List<Pair<String, String>> =
    if (isPodcast) {
        listOf(
            "Title" to draft.title,
            "Author" to draft.author,
            "Description" to draft.description,
            "Release date" to draft.releaseDate,
            "Genres" to draft.genres,
            "Tags" to draft.tags,
            "Feed address" to draft.feedUrl,
            "Image address" to draft.imageUrl,
            "Apple Podcasts page" to draft.itunesPageUrl,
            "Apple Podcasts ID" to draft.itunesId,
            "Apple artist ID" to draft.itunesArtistId,
            "Type" to draft.podcastType,
            "Explicit" to yesNo(draft.explicit),
            "Language" to draft.language,
            "Download new episodes automatically" to yesNo(draft.autoDownloadEpisodes),
            "Episodes to keep" to draft.maxEpisodesToKeep,
            "New episodes to download" to draft.maxNewEpisodesToDownload,
        )
    } else {
        listOf(
            "Title" to draft.title,
            "Subtitle" to draft.subtitle,
            "Authors" to draft.authors,
            "Narrators" to draft.narrators,
            "Series" to seriesText(draft.series),
            "Genres" to draft.genres,
            "Tags" to draft.tags,
            "Year" to draft.year,
            "Publisher" to draft.publisher,
            "Description" to draft.description,
            "ISBN" to draft.isbn,
            "ASIN" to draft.asin,
            "Language" to draft.language,
            "Explicit" to yesNo(draft.explicit),
            "Abridged" to yesNo(draft.abridged),
        )
    }

/** Every field whose value differs from the server. Text is compared after trimming. */
fun editChanges(original: EditDraft, draft: EditDraft, isPodcast: Boolean): List<FieldChange> =
    fieldsOf(original, isPodcast).zip(fieldsOf(draft, isPodcast)).mapNotNull { (old, new) ->
        val a = old.second.trim()
        val b = new.second.trim()
        if (a == b) null else FieldChange(new.first, a.ifEmpty { "(empty)" }, b.ifEmpty { "(empty)" })
    }

private fun normalizedSeries(list: List<SeriesField>): List<Pair<String, String>> =
    list.map { it.name.trim() to it.sequence.trim() }.filter { it.first.isNotEmpty() }

/**
 * The body for one PATCH of the item media. Null when nothing changed, so nothing is sent.
 * [authorIds] keeps the link to an author that already exists on the server when its name stays.
 */
fun editBody(
    original: EditDraft,
    draft: EditDraft,
    isPodcast: Boolean,
    authorIds: Map<String, String> = emptyMap(),
): JsonObject? {
    if (editChanges(original, draft, isPodcast).isEmpty()) return null
    fun changed(a: String, b: String) = a.trim() != b.trim()
    val metadata = buildJsonObject {
        if (isPodcast) {
            if (changed(original.title, draft.title)) put("title", draft.title.trim())
            if (changed(original.author, draft.author)) put("author", draft.author.trim())
            if (changed(original.description, draft.description)) put("description", draft.description.trim())
            if (changed(original.releaseDate, draft.releaseDate)) put("releaseDate", draft.releaseDate.trim())
            if (changed(original.genres, draft.genres)) putStringList("genres", splitNames(draft.genres))
            if (changed(original.feedUrl, draft.feedUrl)) put("feedUrl", draft.feedUrl.trim())
            if (changed(original.imageUrl, draft.imageUrl)) put("imageUrl", draft.imageUrl.trim())
            if (changed(original.itunesPageUrl, draft.itunesPageUrl)) put("itunesPageUrl", draft.itunesPageUrl.trim())
            if (changed(original.itunesId, draft.itunesId)) put("itunesId", draft.itunesId.trim())
            if (changed(original.itunesArtistId, draft.itunesArtistId)) put("itunesArtistId", draft.itunesArtistId.trim())
            if (changed(original.podcastType, draft.podcastType)) put("type", draft.podcastType.trim())
            if (original.explicit != draft.explicit) put("explicit", draft.explicit)
            if (changed(original.language, draft.language)) put("language", draft.language.trim())
        } else {
            if (changed(original.title, draft.title)) put("title", draft.title.trim())
            if (changed(original.subtitle, draft.subtitle)) put("subtitle", draft.subtitle.trim())
            if (changed(original.authors, draft.authors)) {
                putJsonArray("authors") {
                    splitNames(draft.authors).forEach { name ->
                        add(buildJsonObject {
                            authorIds[name]?.let { put("id", it) }
                            put("name", name)
                        })
                    }
                }
            }
            if (changed(original.narrators, draft.narrators)) putStringList("narrators", splitNames(draft.narrators))
            if (normalizedSeries(original.series) != normalizedSeries(draft.series)) {
                putJsonArray("series") {
                    normalizedSeries(draft.series).forEach { (name, sequence) ->
                        add(buildJsonObject {
                            put("name", name)
                            put("sequence", sequence)
                        })
                    }
                }
            }
            if (changed(original.genres, draft.genres)) putStringList("genres", splitNames(draft.genres))
            if (changed(original.year, draft.year)) put("publishedYear", draft.year.trim())
            if (changed(original.publisher, draft.publisher)) put("publisher", draft.publisher.trim())
            if (changed(original.description, draft.description)) put("description", draft.description.trim())
            if (changed(original.isbn, draft.isbn)) put("isbn", draft.isbn.trim())
            if (changed(original.asin, draft.asin)) put("asin", draft.asin.trim())
            if (changed(original.language, draft.language)) put("language", draft.language.trim())
            if (original.explicit != draft.explicit) put("explicit", draft.explicit)
            if (original.abridged != draft.abridged) put("abridged", draft.abridged)
        }
    }
    val body = buildJsonObject {
        if (metadata.isNotEmpty()) put("metadata", metadata)
        if (changed(original.tags, draft.tags)) putStringList("tags", splitNames(draft.tags))
        if (isPodcast) {
            if (original.autoDownloadEpisodes != draft.autoDownloadEpisodes) put("autoDownloadEpisodes", draft.autoDownloadEpisodes)
            if (changed(original.maxEpisodesToKeep, draft.maxEpisodesToKeep)) {
                put("maxEpisodesToKeep", draft.maxEpisodesToKeep.trim().toIntOrNull() ?: 0)
            }
            if (changed(original.maxNewEpisodesToDownload, draft.maxNewEpisodesToDownload)) {
                put("maxNewEpisodesToDownload", draft.maxNewEpisodesToDownload.trim().toIntOrNull() ?: 0)
            }
        }
    }
    return body.takeIf { it.isNotEmpty() }
}

private fun JsonObjectBuilder.putStringList(key: String, values: List<String>) {
    put(key, JsonArray(values.map { JsonPrimitive(it) }))
}

/** Problems that stop saving, by plain message. Empty when the form can be saved. */
fun draftProblems(draft: EditDraft, isPodcast: Boolean): List<String> = buildList {
    if (draft.title.isBlank()) add("Title cannot be empty.")
    if (!isPodcast) {
        val year = draft.year.trim()
        if (year.isNotEmpty() && !year.matches(Regex("\\d{1,4}"))) add("Year must be a number, for example 2007.")
        if (draft.series.any { it.name.isBlank() && it.sequence.isNotBlank() }) {
            add("A series needs a name when it has a number.")
        }
    } else {
        listOf(draft.maxEpisodesToKeep, draft.maxNewEpisodesToDownload).forEach { value ->
            val text = value.trim()
            if (text.isNotEmpty() && text.toIntOrNull()?.let { it >= 0 } != true) {
                add("Episode limits must be whole numbers, 0 for no limit.")
            }
        }
    }
}

/** A field a metadata source can fill in. */
enum class MatchField(val label: String) {
    TITLE("Title"),
    SUBTITLE("Subtitle"),
    AUTHORS("Author"),
    NARRATORS("Narrator"),
    SERIES("Series"),
    GENRES("Genres"),
    YEAR("Year"),
    PUBLISHER("Publisher"),
    DESCRIPTION("Description"),
    ISBN("ISBN"),
    ASIN("ASIN"),
    LANGUAGE("Language"),
    EXPLICIT("Explicit"),
    ABRIDGED("Abridged"),
    COVER("Cover"),
}

/** One row of the comparison: what the phone has, what the source has, and whether they differ. */
data class MatchRow(val field: MatchField, val present: String, val found: String) {
    val differs: Boolean get() = present.trim() != found.trim()
}

private fun seriesFromFound(book: AbsSearchBook): String =
    book.series.mapNotNull { s ->
        s.series?.takeIf { it.isNotBlank() }?.let { name -> s.sequence?.takeIf { it.isNotBlank() }?.let { "$name #$it" } ?: name }
    }.joinToString(", ")

/** The rows to show for one search result. Fields the source leaves empty are not offered. */
fun matchRows(draft: EditDraft, found: AbsSearchBook): List<MatchRow> {
    val candidates = listOf(
        MatchRow(MatchField.TITLE, draft.title, found.title.orEmpty()),
        MatchRow(MatchField.SUBTITLE, draft.subtitle, found.subtitle.orEmpty()),
        MatchRow(MatchField.AUTHORS, draft.authors, found.author.orEmpty()),
        MatchRow(MatchField.NARRATORS, draft.narrators, found.narrator.orEmpty()),
        MatchRow(MatchField.SERIES, seriesText(draft.series), seriesFromFound(found)),
        MatchRow(MatchField.GENRES, draft.genres, found.genres.joinToString(", ")),
        MatchRow(MatchField.YEAR, draft.year, found.publishedYear.orEmpty()),
        MatchRow(MatchField.PUBLISHER, draft.publisher, found.publisher.orEmpty()),
        MatchRow(MatchField.DESCRIPTION, draft.description, htmlToPlainText(found.description)),
        MatchRow(MatchField.ISBN, draft.isbn, found.isbn.orEmpty()),
        MatchRow(MatchField.ASIN, draft.asin, found.asin.orEmpty()),
        MatchRow(MatchField.LANGUAGE, draft.language, found.language.orEmpty()),
        MatchRow(MatchField.EXPLICIT, yesNo(draft.explicit), found.explicit?.let { yesNo(it) }.orEmpty()),
        MatchRow(MatchField.ABRIDGED, yesNo(draft.abridged), found.abridged?.let { yesNo(it) }.orEmpty()),
        MatchRow(MatchField.COVER, "", found.cover.orEmpty()),
    )
    return candidates.filter { it.found.isNotBlank() }
}

/** The form with the chosen fields taken from the search result. Cover is not part of the form. */
fun applyMatch(draft: EditDraft, found: AbsSearchBook, chosen: Set<MatchField>): EditDraft {
    var next = draft
    for (field in chosen) {
        next = when (field) {
            MatchField.TITLE -> next.copy(title = found.title.orEmpty())
            MatchField.SUBTITLE -> next.copy(subtitle = found.subtitle.orEmpty())
            MatchField.AUTHORS -> next.copy(authors = found.author.orEmpty())
            MatchField.NARRATORS -> next.copy(narrators = found.narrator.orEmpty())
            MatchField.SERIES -> next.copy(
                series = found.series.mapNotNull { s ->
                    s.series?.takeIf { it.isNotBlank() }?.let { SeriesField(it, s.sequence.orEmpty()) }
                },
            )
            MatchField.GENRES -> next.copy(genres = found.genres.joinToString(", "))
            MatchField.YEAR -> next.copy(year = found.publishedYear.orEmpty())
            MatchField.PUBLISHER -> next.copy(publisher = found.publisher.orEmpty())
            MatchField.DESCRIPTION -> next.copy(description = htmlToPlainText(found.description))
            MatchField.ISBN -> next.copy(isbn = found.isbn.orEmpty())
            MatchField.ASIN -> next.copy(asin = found.asin.orEmpty())
            MatchField.LANGUAGE -> next.copy(language = found.language.orEmpty())
            MatchField.EXPLICIT -> next.copy(explicit = found.explicit ?: next.explicit)
            MatchField.ABRIDGED -> next.copy(abridged = found.abridged ?: next.abridged)
            MatchField.COVER -> next
        }
    }
    return next
}

/** True when a match includes a cover, which is sent as its own request after the text is saved. */
fun wantsCover(chosen: Set<MatchField>, found: AbsSearchBook): Boolean =
    MatchField.COVER in chosen && !found.cover.isNullOrBlank()

/** Display name for the author of an item, used as a search hint. */
fun firstAuthorName(item: AbsLibraryItem): String? =
    item.media?.metadata?.authors?.firstOrNull { !it.name.isNullOrBlank() }?.name
        ?: item.displayAuthor?.takeIf { it.isNotBlank() }

/** Author ids by name, so an unchanged author keeps its link. */
fun authorIdsOf(item: AbsLibraryItem): Map<String, String> =
    item.media?.metadata?.authors.orEmpty().mapNotNull { a ->
        val name = a.name?.takeIf { it.isNotBlank() }
        val id = a.id?.takeIf { it.isNotBlank() }
        if (name != null && id != null) name to id else null
    }.toMap()

/** Why a web address cannot be used for a cover, or null when it can. Only http and https are allowed. */
fun webAddressProblem(text: String): String? {
    val address = text.trim()
    if (address.isEmpty()) return "Type a web address first."
    val scheme = address.substringBefore("://", missingDelimiterValue = "").lowercase()
    if (scheme != "http" && scheme != "https") return "The address must start with https:// or http://."
    if (address.substringAfter("://").isBlank()) return "The address is missing its server name."
    return null
}
