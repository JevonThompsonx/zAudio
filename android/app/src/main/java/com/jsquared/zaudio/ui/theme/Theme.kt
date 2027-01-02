package com.jsquared.zaudio.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Crisp default shapes for Material mode. */
val AppShapes =
    Shapes(
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

/** Softer, pill-leaning shapes for Liquid Glass mode. */
val GlassShapes =
    Shapes(
        extraSmall = RoundedCornerShape(16.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(22.dp),
        large = RoundedCornerShape(26.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )

/**
 * zAudio theme. Own teal palette by default; optional dynamic (wallpaper) color
 * and optional pure-black OLED surfaces. [uiStyle] switches Material vs Liquid Glass
 * without separate screens.
 */
@Composable
fun ZAudioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pureBlack: Boolean = false,
    dynamicColor: Boolean = false,
    uiStyle: AppUiStyle = AppUiStyle.MATERIAL,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme =
        when {
            dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
            dynamicColor -> dynamicLightColorScheme(context)
            darkTheme && pureBlack -> ZAudioPureBlackColorScheme
            darkTheme -> ZAudioDarkColorScheme
            else -> ZAudioLightColorScheme
        }
    val glassPalette =
        remember(colorScheme, darkTheme) {
            if (darkTheme) darkLiquidGlassPalette(colorScheme) else lightLiquidGlassPalette(colorScheme)
        }
    val shapes = if (uiStyle == AppUiStyle.LIQUID_GLASS) GlassShapes else AppShapes
    CompositionLocalProvider(
        LocalAppUiStyle provides uiStyle,
        LocalLiquidGlassPalette provides glassPalette,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ZAudioTypography,
            shapes = shapes,
            content = content,
        )
    }
}
