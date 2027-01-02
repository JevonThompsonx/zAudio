package com.jsquared.zaudio.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** The first JSON object in what a model wrote. */
fun jsonIn(answer: String): JsonObject? {
    val start = answer.indexOf('{')
    val end = answer.lastIndexOf('}')
    if (start < 0 || end < start) return null
    return try {
        Json.parseToJsonElement(answer.substring(start, end + 1)) as? JsonObject
    } catch (_: Exception) {
        null
    }
}

private const val DOT = '\u2024'
private val ABBREVIATIONS =
    Regex("""\b(Mr|Mrs|Ms|Dr|St|Prof|Jr|Sr|Capt|Col|Gen|Lt|Sgt|Rev|vs|[A-Z])\.(?= )""")

// Chinese and Japanese put no space after a sentence.
private val SENTENCE =
    Regex(""".+?(?:[。！？]+["”’)」』]*|[.!?…]+["”’)]*(?=\s|$))""")
private val TAG = Regex("""<[^>]{1,40}>""")
private val MARKS = Regex("""[*#`_]+""")
private val SPACES = Regex("""\s+""")
private val LETTER = Regex("""\p{L}""")

/**
 * The first sentences, without the marks of a chat. A model that was cut off
 * ends in half a sentence, which goes. Null when nothing is left.
 */
fun sentences(answer: String, most: Int): String? {
    val text = ABBREVIATIONS.replace(
        SPACES.replace(MARKS.replace(TAG.replace(answer, " "), ""), " ").trim(),
    ) { match -> match.groupValues[1] + DOT }

    val found = LinkedHashSet<String>()
    for (match in SENTENCE.findAll(text)) {
        val sentence = match.value
        if (LETTER.containsMatchIn(sentence)) {
            found.add(sentence.trim().replace(DOT, '.'))
        }
    }
    return if (found.isEmpty()) null else found.take(most).joinToString(" ")
}

/** As many genres as a small model can take in. */
fun genreList(genres: List<String>): String = cut(genres.joinToString(", "), 1200, ", ")

/** The start of [text], ended at [at] when it is too long. */
fun cut(text: String, most: Int, at: String = " "): String {
    if (text.length <= most) return text
    val end = text.lastIndexOf(at, most)
    return text.substring(0, if (end > 0) end else most)
}
