package com.jsquared.zaudio.assistant

/** One question for a model: an instruction and the facts it may use. */
data class AiPrompt(
    val system: String,
    val user: String,
    val most: Int = 220,
)
