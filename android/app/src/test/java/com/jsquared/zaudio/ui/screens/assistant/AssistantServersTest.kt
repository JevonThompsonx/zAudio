package com.jsquared.zaudio.ui.screens.assistant

import com.jsquared.zaudio.assistant.AiException
import com.jsquared.zaudio.assistant.AiPlace
import com.jsquared.zaudio.assistant.AssistantConfig
import com.jsquared.zaudio.assistant.AssistantSettings
import com.jsquared.zaudio.assistant.Service
import com.jsquared.zaudio.assistant.ServiceKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSettings(config: AssistantConfig = AssistantConfig()) : AssistantSettings {
    override val state = MutableStateFlow(config)
    override suspend fun save(kind: ServiceKind, service: Service?) = state.update {
        if (kind == ServiceKind.AI) it.copy(ai = service) else it.copy(zmedia = service)
    }
    override suspend fun setPlace(place: AiPlace) = state.update { it.copy(place = place) }
}

class AssistantServersTest {
    private val old = Service("https://ai.example", "old-key")
    private val asked = mutableListOf<Service>()

    private fun TestScope.screen(settings: FakeSettings, answer: () -> String? = { "model" }) =
        AssistantServersState(settings, this, { asked += it; answer() }, { asked += it })

    @Test
    fun `a server is saved after a good check`() = runTest {
        val settings = FakeSettings()
        val state = screen(settings)
        state.setAddress(ServiceKind.AI, "ai.example")
        state.setKey(ServiceKind.AI, " k ")
        state.save(ServiceKind.AI)
        advanceUntilIdle()
        assertEquals(Service("https://ai.example", "k"), settings.state.value.ai)
        assertEquals("", state.form(ServiceKind.AI).value.key)
    }

    @Test
    fun `a failed check keeps the text and saves nothing`() = runTest {
        val settings = FakeSettings()
        val state = screen(settings) { throw AiException("no") }
        state.setAddress(ServiceKind.AI, "ai.example")
        state.setKey(ServiceKind.AI, "k")
        state.save(ServiceKind.AI)
        advanceUntilIdle()
        assertNull(settings.state.value.ai)
        val form = state.form(ServiceKind.AI).value
        assertEquals(listOf("ai.example", "k", "no", false), listOf(form.address, form.key, form.error, form.busy))
    }

    @Test
    fun `the saved key is not shown, and an empty key keeps it for the same server`() = runTest {
        val settings = FakeSettings(AssistantConfig(ai = old))
        val state = screen(settings)
        assertEquals("", state.form(ServiceKind.AI).value.key)
        state.setAddress(ServiceKind.AI, "https://ai.example/v2")
        state.save(ServiceKind.AI)
        advanceUntilIdle()
        assertEquals("old-key", settings.state.value.ai?.key)
    }

    @Test
    fun `the saved key never goes to another server, port or to plain http`() = runTest {
        for (address in listOf("https://evil.example", "https://ai.example:8443", "http://ai.example")) {
            val settings = FakeSettings(AssistantConfig(ai = old))
            val state = screen(settings)
            state.setAddress(ServiceKind.AI, address)
            state.save(ServiceKind.AI)
            advanceUntilIdle()
            assertNotNull(state.form(ServiceKind.AI).value.error)
            assertEquals(old, settings.state.value.ai)
        }
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a server without a text model is still saved`() = runTest {
        val settings = FakeSettings(AssistantConfig(ai = old))
        val state = screen(settings) { null }
        state.save(ServiceKind.AI)
        advanceUntilIdle()
        assertTrue(state.form(ServiceKind.AI).value.savedMessage!!.contains("no text model"))
    }

    @Test
    fun `remove clears the server and the form`() = runTest {
        val settings = FakeSettings(AssistantConfig(ai = old))
        val state = screen(settings)
        state.remove(ServiceKind.AI)
        advanceUntilIdle()
        assertNull(settings.state.value.ai)
        assertEquals("", state.form(ServiceKind.AI).value.address)
    }
}
