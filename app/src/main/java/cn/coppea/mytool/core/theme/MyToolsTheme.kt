package cn.coppea.mytool.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import ui.feice.mochi.ios.IosPalette
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.ios.iosControlPalette
import ui.feice.mochi.ios.iosMaterials
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.LocalMochiControlPalette
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.ThemeController

/**
 * Fixed iOS-style appearance paired with Android Monet dynamic colors
 * (falling back to Mochi seed palette on Android < 12) and liquid glass surfaces.
 */
@Composable
fun MyToolsTheme(
    content: @Composable () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val controller = remember {
        ThemeController(
            colorSchemeMode = ColorSchemeMode.MonetSystem,
            pureBlackDark = true,
        )
    }

    CompositionLocalProvider(
        LocalMochiControlPalette provides iosControlPalette(isDark),
        LocalIosPalette provides IosPalette.of(isDark, pureBlackDark = true),
    ) {
        MochiTheme(
            controller = controller,
            pureBlackDark = true,
            materials = iosMaterials(glass = true, blur = true),
            content = content,
        )
    }
}
