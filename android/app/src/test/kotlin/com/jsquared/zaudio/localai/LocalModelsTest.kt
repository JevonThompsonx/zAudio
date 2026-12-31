package com.jsquared.zaudio.localai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelsTest {
    @Test
    fun `release offers models only where the arm64 library is packaged`() {
        assertEquals(LocalModels.all, LocalModels.forAbis(arrayOf("arm64-v8a"), debuggable = false))
        assertTrue(LocalModels.forAbis(arrayOf("x86_64"), debuggable = false).isEmpty())
        assertTrue(LocalModels.forAbis(arrayOf("armeabi-v7a", "x86"), debuggable = false).isEmpty())
    }

    @Test
    fun `debug keeps the emulator's x86_64`() {
        assertEquals(LocalModels.all, LocalModels.forAbis(arrayOf("arm64-v8a", "x86_64"), debuggable = true))
        assertEquals(LocalModels.all, LocalModels.forAbis(arrayOf("x86_64"), debuggable = true))
    }
}
