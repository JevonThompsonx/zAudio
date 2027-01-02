package com.jsquared.zaudio.assistant

import org.junit.Assert.fail

suspend fun <T : Throwable> assertThrowsSuspend(
    expected: Class<T>,
    block: suspend () -> Unit,
): T {
    try {
        block()
    } catch (e: Throwable) {
        if (expected.isInstance(e)) {
            @Suppress("UNCHECKED_CAST")
            return e as T
        }
        fail("Expected ${expected.name} but got ${e.javaClass.name}: ${e.message}")
    }
    fail("Expected ${expected.name} but nothing was thrown")
    error("unreachable")
}
