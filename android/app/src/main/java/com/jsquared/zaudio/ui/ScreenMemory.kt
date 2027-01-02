package com.jsquared.zaudio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/**
 * Keeps what a screen has loaded while another screen is on top of it, so going back shows the
 * same list at the same place instead of loading it again. It lives in memory only, holds the
 * [most] screens used last, and is emptied when the account changes. Use from the main thread.
 */
class ScreenMemory(private val most: Int = 60) {
    private val kept = object : LinkedHashMap<String, MutableState<*>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableState<*>>) = size > most
    }

    /** A key must always be used with the same type. */
    @Suppress("UNCHECKED_CAST")
    fun <T> state(key: String, initial: () -> T): MutableState<T> =
        kept.getOrPut(key) { mutableStateOf(initial()) } as MutableState<T>

    fun clear() = kept.clear()
}

@Composable
fun <T> ScreenMemory.rememberKept(key: String, initial: () -> T): MutableState<T> =
    remember(this, key) { state(key, initial) }
