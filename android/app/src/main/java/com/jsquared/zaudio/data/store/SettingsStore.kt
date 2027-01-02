package com.jsquared.zaudio.data.store

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pureBlack: Boolean = false,
    val dynamicColor: Boolean = false,
    val uiStyle: UiStyle = UiStyle.MATERIAL,
    val fontScale: Float = 1.0f,
    val skipBackSeconds: Int = 10,
    val skipForwardSeconds: Int = 30,
    val defaultSpeed: Float = 1.0f,
    val wifiOnlyDownloads: Boolean = true,
    val autoDeleteFinished: Boolean = false,
    val sleepFadeOut: Boolean = true,
    val shakeToReset: Boolean = false,
    val equalizerEnabled: Boolean = false,
    val activeServerId: String? = null,
    val activeLibraryId: String? = null,
    val startupTab: String = "home",
    val gridView: Boolean = true,
    val librarySort: String = "TITLE",
    val librarySortDesc: Boolean? = null,
    val libraryFilterGroup: String = "all",
    val libraryFilterValue: String = "",
)

class SettingsStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        write(next)
    }

    private fun read(): AppSettings {
        return AppSettings(
            themeMode = prefs.getEnum(KEY_THEME_MODE, ThemeMode.SYSTEM),
            pureBlack = prefs.getBoolean(KEY_PURE_BLACK, false),
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, false),
            uiStyle = prefs.getEnum(KEY_UI_STYLE, UiStyle.MATERIAL),
            fontScale = prefs.getFloat(KEY_FONT_SCALE, 1.0f),
            skipBackSeconds = prefs.getInt(KEY_SKIP_BACK, 10),
            skipForwardSeconds = prefs.getInt(KEY_SKIP_FORWARD, 30),
            defaultSpeed = prefs.getFloat(KEY_DEFAULT_SPEED, 1.0f),
            wifiOnlyDownloads = prefs.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, true),
            autoDeleteFinished = prefs.getBoolean(KEY_AUTO_DELETE_FINISHED, false),
            sleepFadeOut = prefs.getBoolean(KEY_SLEEP_FADE_OUT, true),
            shakeToReset = prefs.getBoolean(KEY_SHAKE_TO_RESET, false),
            equalizerEnabled = prefs.getBoolean(KEY_EQUALIZER_ENABLED, false),
            activeServerId = prefs.getString(KEY_ACTIVE_SERVER_ID, null),
            activeLibraryId = prefs.getString(KEY_ACTIVE_LIBRARY_ID, null),
            startupTab = prefs.getString(KEY_STARTUP_TAB, "home") ?: "home",
            gridView = prefs.getBoolean(KEY_GRID_VIEW, true),
            librarySort = prefs.getString(KEY_LIBRARY_SORT, "TITLE") ?: "TITLE",
            librarySortDesc = if (prefs.contains(KEY_LIBRARY_SORT_DESC)) prefs.getBoolean(KEY_LIBRARY_SORT_DESC, false) else null,
            libraryFilterGroup = prefs.getString(KEY_LIBRARY_FILTER_GROUP, "all") ?: "all",
            libraryFilterValue = prefs.getString(KEY_LIBRARY_FILTER_VALUE, "") ?: "",
        )
    }

    private fun write(s: AppSettings) {
        prefs.edit()
            .putString(KEY_THEME_MODE, s.themeMode.name)
            .putBoolean(KEY_PURE_BLACK, s.pureBlack)
            .putBoolean(KEY_DYNAMIC_COLOR, s.dynamicColor)
            .putString(KEY_UI_STYLE, s.uiStyle.name)
            .putFloat(KEY_FONT_SCALE, s.fontScale)
            .putInt(KEY_SKIP_BACK, s.skipBackSeconds)
            .putInt(KEY_SKIP_FORWARD, s.skipForwardSeconds)
            .putFloat(KEY_DEFAULT_SPEED, s.defaultSpeed)
            .putBoolean(KEY_WIFI_ONLY_DOWNLOADS, s.wifiOnlyDownloads)
            .putBoolean(KEY_AUTO_DELETE_FINISHED, s.autoDeleteFinished)
            .putBoolean(KEY_SLEEP_FADE_OUT, s.sleepFadeOut)
            .putBoolean(KEY_SHAKE_TO_RESET, s.shakeToReset)
            .putBoolean(KEY_EQUALIZER_ENABLED, s.equalizerEnabled)
            .putString(KEY_ACTIVE_SERVER_ID, s.activeServerId)
            .putString(KEY_ACTIVE_LIBRARY_ID, s.activeLibraryId)
            .putString(KEY_STARTUP_TAB, s.startupTab)
            .putBoolean(KEY_GRID_VIEW, s.gridView)
            .putString(KEY_LIBRARY_SORT, s.librarySort)
            .putString(KEY_LIBRARY_FILTER_GROUP, s.libraryFilterGroup)
            .putString(KEY_LIBRARY_FILTER_VALUE, s.libraryFilterValue)
            .apply()
        // Store nullable desc separately so "default" can be represented.
        prefs.edit().apply {
            if (s.librarySortDesc == null) remove(KEY_LIBRARY_SORT_DESC) else putBoolean(KEY_LIBRARY_SORT_DESC, s.librarySortDesc)
        }.apply()
    }

    private inline fun <reified T : Enum<T>> android.content.SharedPreferences.getEnum(
        key: String,
        default: T,
    ): T {
        val raw = getString(key, default.name) ?: return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }

    companion object {
        private const val PREFS_NAME = "zaudio_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_PURE_BLACK = "pure_black"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_UI_STYLE = "ui_style"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_SKIP_BACK = "skip_back_seconds"
        private const val KEY_SKIP_FORWARD = "skip_forward_seconds"
        private const val KEY_DEFAULT_SPEED = "default_speed"
        private const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
        private const val KEY_AUTO_DELETE_FINISHED = "auto_delete_finished"
        private const val KEY_SLEEP_FADE_OUT = "sleep_fade_out"
        private const val KEY_SHAKE_TO_RESET = "shake_to_reset"
        private const val KEY_EQUALIZER_ENABLED = "equalizer_enabled"
        private const val KEY_ACTIVE_SERVER_ID = "active_server_id"
        private const val KEY_ACTIVE_LIBRARY_ID = "active_library_id"
        private const val KEY_STARTUP_TAB = "startup_tab"
        private const val KEY_GRID_VIEW = "grid_view"
        private const val KEY_LIBRARY_SORT = "library_sort"
        private const val KEY_LIBRARY_SORT_DESC = "library_sort_desc"
        private const val KEY_LIBRARY_FILTER_GROUP = "library_filter_group"
        private const val KEY_LIBRARY_FILTER_VALUE = "library_filter_value"
    }
}
