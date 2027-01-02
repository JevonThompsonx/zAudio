package com.jsquared.zaudio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.jsquared.zaudio.ui.theme.ZAudioDarkColorScheme
import com.jsquared.zaudio.ui.theme.ZAudioLightColorScheme
import com.jsquared.zaudio.ui.theme.ZAudioPureBlackColorScheme
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {

    @Test
    fun lightScheme_keyTextPairs_meetWcagAa() {
        val s = ZAudioLightColorScheme
        assertContrastAtLeast("light primary/onPrimary", s.primary, s.onPrimary, 4.5)
        assertContrastAtLeast("light background/onBackground", s.background, s.onBackground, 4.5)
        assertContrastAtLeast("light surface/onSurface", s.surface, s.onSurface, 4.5)
        assertContrastAtLeast("light surfaceVariant/onSurfaceVariant", s.surfaceVariant, s.onSurfaceVariant, 4.5)
        assertContrastAtLeast("light primaryContainer/onPrimaryContainer", s.primaryContainer, s.onPrimaryContainer, 4.5)
        assertContrastAtLeast("light error/onError", s.error, s.onError, 4.5)
        assertContrastAtLeast("light errorContainer/onErrorContainer", s.errorContainer, s.onErrorContainer, 4.5)
    }

    @Test
    fun darkScheme_keyTextPairs_meetWcagAa() {
        val s = ZAudioDarkColorScheme
        assertContrastAtLeast("dark primary/onPrimary", s.primary, s.onPrimary, 4.5)
        assertContrastAtLeast("dark background/onBackground", s.background, s.onBackground, 4.5)
        assertContrastAtLeast("dark surface/onSurface", s.surface, s.onSurface, 4.5)
        assertContrastAtLeast("dark surfaceVariant/onSurfaceVariant", s.surfaceVariant, s.onSurfaceVariant, 4.5)
        assertContrastAtLeast("dark primaryContainer/onPrimaryContainer", s.primaryContainer, s.onPrimaryContainer, 4.5)
        assertContrastAtLeast("dark error/onError", s.error, s.onError, 4.5)
        assertContrastAtLeast("dark errorContainer/onErrorContainer", s.errorContainer, s.onErrorContainer, 4.5)
    }

    @Test
    fun pureBlackScheme_keyTextPairs_meetWcagAa() {
        val s = ZAudioPureBlackColorScheme
        assertContrastAtLeast("pureBlack primary/onPrimary", s.primary, s.onPrimary, 4.5)
        assertContrastAtLeast("pureBlack background/onBackground", s.background, s.onBackground, 4.5)
        assertContrastAtLeast("pureBlack surface/onSurface", s.surface, s.onSurface, 4.5)
        assertContrastAtLeast("pureBlack surfaceVariant/onSurfaceVariant", s.surfaceVariant, s.onSurfaceVariant, 4.5)
        assertContrastAtLeast("pureBlack primaryContainer/onPrimaryContainer", s.primaryContainer, s.onPrimaryContainer, 4.5)
        assertContrastAtLeast("pureBlack error/onError", s.error, s.onError, 4.5)
        assertContrastAtLeast("pureBlack errorContainer/onErrorContainer", s.errorContainer, s.onErrorContainer, 4.5)
    }

    private fun assertContrastAtLeast(label: String, a: Color, b: Color, minimum: Double) {
        val ratio = contrastRatio(a, b)
        assertTrue(
            "$label contrast was ${"%.2f".format(ratio)}:1, expected >= ${minimum}:1",
            ratio >= minimum,
        )
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val l1 = a.luminance().toDouble()
        val l2 = b.luminance().toDouble()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }
}
