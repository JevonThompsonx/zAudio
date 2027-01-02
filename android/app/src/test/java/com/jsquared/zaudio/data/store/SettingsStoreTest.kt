package com.jsquared.zaudio.data.store

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun everyRowValueIsKeptAfterARestart() {
        val first = SettingsStore(context)
        first.update {
            it.copy(
                themeMode = ThemeMode.DARK,
                pureBlack = true,
                dynamicColor = true,
                uiStyle = UiStyle.LIQUID_GLASS,
                fontScale = 1.25f,
                skipBackSeconds = 15,
                skipForwardSeconds = 45,
                defaultSpeed = 1.5f,
                wifiOnlyDownloads = false,
                sleepFadeOut = false,
                shakeToReset = true,
                gridView = false,
            )
        }

        val restarted = SettingsStore(context).settings.value

        assertEquals(ThemeMode.DARK, restarted.themeMode)
        assertTrue(restarted.pureBlack)
        assertTrue(restarted.dynamicColor)
        assertEquals(UiStyle.LIQUID_GLASS, restarted.uiStyle)
        assertEquals(1.25f, restarted.fontScale, 0.0001f)
        assertEquals(15, restarted.skipBackSeconds)
        assertEquals(45, restarted.skipForwardSeconds)
        assertEquals(1.5f, restarted.defaultSpeed, 0.0001f)
        assertFalse(restarted.wifiOnlyDownloads)
        assertFalse(restarted.sleepFadeOut)
        assertTrue(restarted.shakeToReset)
        assertFalse(restarted.gridView)
    }

    @Test
    fun aFreshInstallUsesTheDocumentedDefaults() {
        context.getSharedPreferences("zaudio_settings", Context.MODE_PRIVATE).edit().clear().commit()

        val defaults = SettingsStore(context).settings.value

        assertEquals(ThemeMode.SYSTEM, defaults.themeMode)
        assertEquals(10, defaults.skipBackSeconds)
        assertEquals(30, defaults.skipForwardSeconds)
        assertEquals(1.0f, defaults.defaultSpeed, 0.0001f)
        assertTrue(defaults.wifiOnlyDownloads)
        assertTrue(defaults.sleepFadeOut)
    }
}
