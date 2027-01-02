package com.jsquared.zaudio.assistant

// Plain words for failures, matching the English strings of the old app.
const val SERVER_KEY_REFUSED = "The server did not accept the key."
const val SERVER_UNREACHABLE = "The server could not be reached."
const val SERVER_TOO_SLOW = "The server took too long."
const val SERVER_UNKNOWN_ANSWER =
    "Something answered, but not what was expected at this address."

fun serverAnswered(code: Int): String = "The server answered with an error ($code)."

const val AI_NO_SENSE = "The answer made no sense."
const val RECAP_NOT_SET_UP =
    "This needs your AI server, which writes down what was said. It is not set up, or AI is set to phone only."
const val RECAP_FAILED = "The last minutes could not be read."
