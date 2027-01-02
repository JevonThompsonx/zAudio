package com.jsquared.zaudio.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// zAudio signature teal palette. Change values here, not in screens.
// Contrast is measured by ui/PaletteTest.kt (WCAG AA >= 4.5:1 for key pairs).

val ZAudioLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF0F766E),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCCFBF1),
        onPrimaryContainer = Color(0xFF042F2E),
        secondary = Color(0xFF3F5F5B),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDCEBE8),
        onSecondaryContainer = Color(0xFF172B29),
        tertiary = Color(0xFF8A4B12),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFBE4C8),
        onTertiaryContainer = Color(0xFF3B1F00),
        error = Color(0xFFB3261E),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFF9DEDC),
        onErrorContainer = Color(0xFF410E0B),
        background = Color(0xFFF7FAF9),
        onBackground = Color(0xFF161D1C),
        surface = Color(0xFFF7FAF9),
        onSurface = Color(0xFF161D1C),
        surfaceVariant = Color(0xFFDAE5E3),
        onSurfaceVariant = Color(0xFF3F4947),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF2F7F6),
        surfaceContainer = Color(0xFFEDF2F1),
        surfaceContainerHigh = Color(0xFFE7ECEB),
        surfaceContainerHighest = Color(0xFFE1E7E6),
        outline = Color(0xFF6F7978),
        outlineVariant = Color(0xFFBEC9C7),
        inverseSurface = Color(0xFF2B3231),
        inverseOnSurface = Color(0xFFECF2F1),
        inversePrimary = Color(0xFF5EEAD4),
        scrim = Color(0xFF000000),
    )

val ZAudioDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF5EEAD4),
        onPrimary = Color(0xFF003731),
        primaryContainer = Color(0xFF115E59),
        onPrimaryContainer = Color(0xFFCCFBF1),
        secondary = Color(0xFFB1CCC8),
        onSecondary = Color(0xFF1C3533),
        secondaryContainer = Color(0xFF334B49),
        onSecondaryContainer = Color(0xFFCDE8E4),
        tertiary = Color(0xFFF2BF82),
        onTertiary = Color(0xFF4A2800),
        tertiaryContainer = Color(0xFF693C00),
        onTertiaryContainer = Color(0xFFFFDCC0),
        error = Color(0xFFF2B8B5),
        onError = Color(0xFF601410),
        errorContainer = Color(0xFF8C1D18),
        onErrorContainer = Color(0xFFF9DEDC),
        background = Color(0xFF0E1413),
        onBackground = Color(0xFFDDE4E2),
        surface = Color(0xFF0E1413),
        onSurface = Color(0xFFDDE4E2),
        surfaceVariant = Color(0xFF3F4947),
        onSurfaceVariant = Color(0xFFBEC9C7),
        surfaceContainerLowest = Color(0xFF090F0E),
        surfaceContainerLow = Color(0xFF161D1C),
        surfaceContainer = Color(0xFF1A211F),
        surfaceContainerHigh = Color(0xFF252B2A),
        surfaceContainerHighest = Color(0xFF303635),
        outline = Color(0xFF899391),
        outlineVariant = Color(0xFF3F4947),
        inverseSurface = Color(0xFFDDE4E2),
        inverseOnSurface = Color(0xFF2B3231),
        inversePrimary = Color(0xFF0F766E),
        scrim = Color(0xFF000000),
    )

val ZAudioPureBlackColorScheme =
    darkColorScheme(
        primary = Color(0xFF5EEAD4),
        onPrimary = Color(0xFF003731),
        primaryContainer = Color(0xFF115E59),
        onPrimaryContainer = Color(0xFFCCFBF1),
        secondary = Color(0xFFB1CCC8),
        onSecondary = Color(0xFF1C3533),
        secondaryContainer = Color(0xFF2A3F3D),
        onSecondaryContainer = Color(0xFFCDE8E4),
        tertiary = Color(0xFFF2BF82),
        onTertiary = Color(0xFF4A2800),
        tertiaryContainer = Color(0xFF693C00),
        onTertiaryContainer = Color(0xFFFFDCC0),
        error = Color(0xFFF2B8B5),
        onError = Color(0xFF601410),
        errorContainer = Color(0xFF8C1D18),
        onErrorContainer = Color(0xFFF9DEDC),
        background = Color(0xFF000000),
        onBackground = Color(0xFFE3EAE8),
        surface = Color(0xFF0A0F0E),
        onSurface = Color(0xFFE3EAE8),
        surfaceVariant = Color(0xFF1A2322),
        onSurfaceVariant = Color(0xFFC2CDCB),
        surfaceContainerLowest = Color(0xFF000000),
        surfaceContainerLow = Color(0xFF0A0F0E),
        surfaceContainer = Color(0xFF111817),
        surfaceContainerHigh = Color(0xFF171F1E),
        surfaceContainerHighest = Color(0xFF1F2827),
        outline = Color(0xFF8C9694),
        outlineVariant = Color(0xFF3A4443),
        inverseSurface = Color(0xFFE3EAE8),
        inverseOnSurface = Color(0xFF1A211F),
        inversePrimary = Color(0xFF0F766E),
        scrim = Color(0xFF000000),
    )

// Accent colors for playback and status indicators.
val ProgressInProgress = Color(0xFF14B8A6)
val ProgressFinished = Color(0xFF2DD4BF)
val DownloadedBadge = Color(0xFF0F766E)
val DownloadedBadgeOn = Color(0xFFFFFFFF)
