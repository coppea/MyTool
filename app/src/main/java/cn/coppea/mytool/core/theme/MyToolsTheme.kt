package cn.coppea.mytool.core.theme

import androidx.compose.runtime.Composable
import ui.feice.mochi.ios.MochiIosTheme

/**
 * Pure iOS 26.5 appearance with liquid glass and frosted scroll edge blur.
 * Automatically follows system light/dark mode with OLED pure black dark canvas.
 */
@Composable
fun MyToolsTheme(
    content: @Composable () -> Unit,
) {
    MochiIosTheme(
        pureBlackDark = true,
        glass = true,
        blur = true,
        content = content,
    )
}
