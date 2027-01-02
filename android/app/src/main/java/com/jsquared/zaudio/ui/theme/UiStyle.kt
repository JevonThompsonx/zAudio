package com.jsquared.zaudio.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * UI visual mode. Defined here (not imported from data.store) so the theme layer
 * stays decoupled while storage is being built in parallel. ZAudioApp maps
 * data.store.UiStyle <-> AppUiStyle in one line.
 */
enum class AppUiStyle(
    val storageValue: String,
    val label: String,
    val description: String,
) {
    MATERIAL(
        storageValue = "material",
        label = "Material",
        description = "Standard Android Material 3 surfaces.",
    ),
    LIQUID_GLASS(
        storageValue = "liquid_glass",
        label = "Liquid Glass",
        description = "Translucent glass surfaces with specular highlights.",
    ),
    ;

    companion object {
        fun fromStorage(value: String?): AppUiStyle =
            entries.firstOrNull { it.storageValue == value } ?: MATERIAL
    }
}

/**
 * Tokens for [AppUiStyle.LIQUID_GLASS], derived from the active Material [ColorScheme]
 * so palette changes in Color.kt re-tint both modes.
 */
@Immutable
data class LiquidGlassPalette(
    val isDark: Boolean,
    val backdropBase: Color,
    val backdropTintA: Color,
    val backdropTintB: Color,
    val backdropTintC: Color,
    val glassFill: Color,
    val glassFillQuiet: Color,
    val glassFillChrome: Color,
    val glassFillCare: Color,
    val glassFillStop: Color,
    val glassFillInput: Color,
    val glassHighlightTop: Color,
    val glassHighlightBottom: Color,
    val glassInnerSheen: Color,
    val glassDivider: Color,
    val glassShadow: Color,
    val primaryGlassStart: Color,
    val primaryGlassEnd: Color,
    val onPrimaryGlass: Color,
) {
    /** Backdrop colors a translucent glass surface can sit over. */
    val backdropSamples: List<Color>
        get() = listOf(backdropBase, backdropTintA, backdropTintB, backdropTintC)
}

/** Builds a light-mode Liquid Glass palette from [colors]. */
fun lightLiquidGlassPalette(colors: ColorScheme): LiquidGlassPalette {
    val base = Color.White.copy(alpha = 0.14f).compositeOver(colors.background)
    val tintA = colors.primary.copy(alpha = 0.22f).compositeOver(base)
    val tintB = colors.tertiary.copy(alpha = 0.20f).compositeOver(base)
    val tintC = colors.secondary.copy(alpha = 0.22f).compositeOver(base)
    return LiquidGlassPalette(
        isDark = false,
        backdropBase = base,
        backdropTintA = tintA,
        backdropTintB = tintB,
        backdropTintC = tintC,
        glassFill = Color.White.copy(alpha = 0.20f),
        glassFillQuiet = Color.White.copy(alpha = 0.14f),
        glassFillChrome = Color.White.copy(alpha = 0.26f),
        glassFillCare = colors.tertiaryContainer.copy(alpha = 0.30f),
        glassFillStop = colors.errorContainer.copy(alpha = 0.32f),
        glassFillInput = Color.White.copy(alpha = 0.16f),
        glassHighlightTop = Color.White.copy(alpha = 0.96f),
        glassHighlightBottom = Color.White.copy(alpha = 0.46f),
        glassInnerSheen = Color.White.copy(alpha = 0.26f),
        glassDivider = colors.onSurface.copy(alpha = 0.13f),
        glassShadow = colors.onSurface.copy(alpha = 0.14f),
        primaryGlassStart = Color.White.copy(alpha = 0.14f).compositeOver(colors.primary),
        primaryGlassEnd = colors.primary,
        onPrimaryGlass = colors.onPrimary,
    )
}

/** Builds a dark-mode Liquid Glass palette from [colors]. */
fun darkLiquidGlassPalette(colors: ColorScheme): LiquidGlassPalette {
    val base = Color.Black.copy(alpha = 0.30f).compositeOver(colors.background)
    val tintA = colors.primaryContainer.copy(alpha = 0.60f).compositeOver(base)
    val tintB = colors.tertiaryContainer.copy(alpha = 0.52f).compositeOver(base)
    val tintC = colors.secondaryContainer.copy(alpha = 0.60f).compositeOver(base)
    return LiquidGlassPalette(
        isDark = true,
        backdropBase = base,
        backdropTintA = tintA,
        backdropTintB = tintB,
        backdropTintC = tintC,
        glassFill = Color.White.copy(alpha = 0.08f),
        glassFillQuiet = Color.White.copy(alpha = 0.06f),
        glassFillChrome = Color.White.copy(alpha = 0.10f),
        glassFillCare = colors.tertiaryContainer.copy(alpha = 0.24f),
        glassFillStop = colors.errorContainer.copy(alpha = 0.26f),
        glassFillInput = Color.Black.copy(alpha = 0.14f),
        glassHighlightTop = Color.White.copy(alpha = 0.48f),
        glassHighlightBottom = Color.White.copy(alpha = 0.16f),
        // White under light text lowers contrast in dark mode; rim carries the edge.
        glassInnerSheen = Color.White.copy(alpha = 0.05f),
        glassDivider = Color.White.copy(alpha = 0.16f),
        glassShadow = Color.Black.copy(alpha = 0.36f),
        primaryGlassStart = Color.White.copy(alpha = 0.16f).compositeOver(colors.primary),
        primaryGlassEnd = colors.primary,
        onPrimaryGlass = colors.onPrimary,
    )
}

val LocalAppUiStyle = staticCompositionLocalOf { AppUiStyle.MATERIAL }

val LocalLiquidGlassPalette =
    staticCompositionLocalOf { lightLiquidGlassPalette(ZAudioLightColorScheme) }
