package com.jsquared.zaudio.assistant

/** A text model that can answer one instruction with one piece of text. */
interface TextModel {
    val name: String

    suspend fun answer(system: String, user: String): String
}
