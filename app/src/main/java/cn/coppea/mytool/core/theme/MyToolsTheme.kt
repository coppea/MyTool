package cn.coppea.mytool.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import ui.feice.mochi.ios.MochiIosTheme
import ui.feice.mochi.ios.iosMaterials
import ui.feice.mochi.nothing.MochiNothingTheme
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.ThemeController

@Composable
fun MyToolsTheme(
    config: AppearanceConfig,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (config.dark) {
        DarkPreference.System -> systemDark
        DarkPreference.Light -> false
        DarkPreference.Dark -> true
    }
    val materials = if (config.glass) {
        iosMaterials(glass = true, blur = true)
    } else {
        MochiMaterials()
    }

    when (config.preset) {
        ThemePreset.Default -> {
            val mode = when {
                config.dynamicColor && config.dark == DarkPreference.System -> ColorSchemeMode.MonetSystem
                config.dynamicColor && config.dark == DarkPreference.Light -> ColorSchemeMode.MonetLight
                config.dynamicColor -> ColorSchemeMode.MonetDark
                config.dark == DarkPreference.System -> ColorSchemeMode.System
                config.dark == DarkPreference.Light -> ColorSchemeMode.Light
                else -> ColorSchemeMode.Dark
            }
            val controller = remember {
                ThemeController(
                    colorSchemeMode = mode,
                    pureBlackDark = config.pureBlackDark,
                )
            }
            LaunchedEffect(mode, config.pureBlackDark) {
                controller.colorSchemeMode = mode
                controller.pureBlackDark = config.pureBlackDark
            }
            MochiTheme(
                controller = controller,
                pureBlackDark = config.pureBlackDark,
                materials = materials,
                content = content,
            )
        }

        ThemePreset.Ios -> {
            MochiIosTheme(
                isDark = isDark,
                pureBlackDark = config.pureBlackDark,
                glass = config.glass,
                blur = true,
                content = content,
            )
        }

        ThemePreset.Nothing -> {
            MochiNothingTheme(
                isDark = isDark,
                pureBlackDark = config.pureBlackDark,
                materials = materials,
                content = content,
            )
        }
    }
}
