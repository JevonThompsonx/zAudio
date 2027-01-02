package com.jsquared.zaudio.data.api

import kotlinx.serialization.Serializable

/** The metadata sources the server offers, as /api/search/providers lists them. */
@Serializable
data class AbsMetadataProviders(
    val providers: AbsProviderLists = AbsProviderLists(),
)

@Serializable
data class AbsProviderLists(
    val books: List<AbsProviderOption> = emptyList(),
    val booksCovers: List<AbsProviderOption> = emptyList(),
    val podcasts: List<AbsProviderOption> = emptyList(),
)

@Serializable
data class AbsProviderOption(
    val value: String = "",
    val text: String = "",
)

/** One book from a metadata source, as /api/search/books returns it. Any field may be missing. */
@Serializable
data class AbsSearchBook(
    val title: String? = null,
    val subtitle: String? = null,
    val author: String? = null,
    val narrator: String? = null,
    val publisher: String? = null,
    val publishedYear: String? = null,
    val description: String? = null,
    val cover: String? = null,
    val asin: String? = null,
    val isbn: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val series: List<AbsProviderSeries> = emptyList(),
    val language: String? = null,
    val duration: Double? = null,
    val abridged: Boolean? = null,
    val explicit: Boolean? = null,
)

@Serializable
data class AbsProviderSeries(
    val series: String? = null,
    val sequence: String? = null,
)

@Serializable
internal data class AbsCoverSearchResponse(
    val results: List<String> = emptyList(),
)
