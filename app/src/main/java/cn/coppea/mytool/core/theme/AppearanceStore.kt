package cn.coppea.mytool.core.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppearanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(load())
    val config: StateFlow<AppearanceConfig> = _config.asStateFlow()

    fun update(transform: (AppearanceConfig) -> AppearanceConfig) {
        val next = transform(_config.value)
        if (next == _config.value) return
        _config.value = next
        prefs.edit()
            .putString(KEY_PRESET, next.preset.name)
            .putString(KEY_DARK, next.dark.name)
            .putBoolean(KEY_PURE_BLACK, next.pureBlackDark)
            .putBoolean(KEY_DYNAMIC_COLOR, next.dynamicColor)
            .putBoolean(KEY_GLASS, next.glass)
            .apply()
    }

    private fun load(): AppearanceConfig {
        val presetName = prefs.getString(KEY_PRESET, null)
        val darkName = prefs.getString(KEY_DARK, null)
        return AppearanceConfig(
            preset = ThemePreset.entries.firstOrNull { it.name == presetName } ?: ThemePreset.Default,
            dark = DarkPreference.entries.firstOrNull { it.name == darkName } ?: DarkPreference.System,
            pureBlackDark = prefs.getBoolean(KEY_PURE_BLACK, false),
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, true),
            glass = prefs.getBoolean(KEY_GLASS, false),
        )
    }

    private companion object {
        const val PREFS_NAME = "mytool_appearance"
        const val KEY_PRESET = "preset"
        const val KEY_DARK = "dark"
        const val KEY_PURE_BLACK = "pure_black_dark"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_GLASS = "glass"
    }
}
