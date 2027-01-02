package com.jsquared.zaudio.data.store

import android.content.Context

enum class UiStyle {
    MATERIAL,
    LIQUID_GLASS,
}

class UiStyleStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UiStyle {
        val raw = prefs.getString(KEY_UI_STYLE, UiStyle.MATERIAL.name) ?: return UiStyle.MATERIAL
        return runCatching { UiStyle.valueOf(raw) }.getOrDefault(UiStyle.MATERIAL)
    }

    fun save(style: UiStyle) {
        prefs.edit().putString(KEY_UI_STYLE, style.name).apply()
    }

    companion object {
        private const val PREFS_NAME = "ui_preferences"
        private const val KEY_UI_STYLE = "ui_style"
    }
}
