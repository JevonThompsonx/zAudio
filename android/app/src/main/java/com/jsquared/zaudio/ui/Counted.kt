package com.jsquared.zaudio.ui

/** "1 book", "3 books". For words that take a plain s. */
internal fun counted(count: Int, word: String): String = if (count == 1) "1 $word" else "$count ${word}s"
