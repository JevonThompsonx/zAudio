package com.jsquared.zaudio.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssistantSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val crypto = object : AssistantCrypto {
        override fun encrypt(plain: String) = plain.reversed()
        override fun decrypt(payload: String): String? = payload.reversed()
    }

    @Test
    fun `the key is never in toString`() {
        assertFalse(Service("http://x", "secret").toString().contains("secret"))
    }

    @Test
    fun `servers and place are kept, and can be removed`() = runTest {
        val ai = Service("http://ai.example", "one")
        EncryptedAssistantSettings(context, crypto).apply {
            save(ServiceKind.AI, ai)
            save(ServiceKind.ZMEDIA, Service("http://media.example", "two"))
            setPlace(AiPlace.PHONE_ONLY)
            save(ServiceKind.ZMEDIA, null)
        }
        val again = EncryptedAssistantSettings(context, crypto).state.value
        assertEquals(ai, again.ai)
        assertNull(again.zmedia)
        assertEquals(AiPlace.PHONE_ONLY, again.place)
    }

    @Test
    fun `settings that cannot be read start empty`() = runTest {
        EncryptedAssistantSettings(context, crypto).save(ServiceKind.AI, Service("http://x", "k"))
        val broken = object : AssistantCrypto {
            override fun encrypt(plain: String) = plain
            override fun decrypt(payload: String): String? = null
        }
        assertEquals(AssistantConfig(), EncryptedAssistantSettings(context, broken).state.value)
    }
}
