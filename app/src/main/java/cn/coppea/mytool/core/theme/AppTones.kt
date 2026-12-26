package cn.coppea.mytool.core.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import ui.feice.mochi.theme.MochiTheme

/**
 * Harmonious iOS system-inspired light/dark adaptive semantic tones.
 * Dark mode variants are lifted for crisp readability on OLED pure black canvases.
 */
enum class AppTone(
    val light: Color,
    val dark: Color,
) {
    Red(Color(0xFFFF3B30), Color(0xFFFF453A)),
    Amber(Color(0xFFD97706), Color(0xFFFF9F0A)),
    Green(Color(0xFF248A3D), Color(0xFF30D158)),
    Blue(Color(0xFF007AFF), Color(0xFF0A84FF)),
    Orange(Color(0xFFE67700), Color(0xFFFF9F0A)),
    Purple(Color(0xFFAF52DE), Color(0xFFBF5AF2)),
    Teal(Color(0xFF0D9488), Color(0xFF40C8E0)),
    Pink(Color(0xFFD6336C), Color(0xFFFF375F)),
    Indigo(Color(0xFF5856D6), Color(0xFF5E5CE6)),
    Slate(Color(0xFF636366), Color(0xFF98989D)),
}

@Composable
@ReadOnlyComposable
fun appTone(tone: AppTone): Color =
    if (MochiTheme.colorScheme.isDark) tone.dark else tone.light

@Composable
@ReadOnlyComposable
fun softTint(color: Color, subtle: Boolean = false): Color =
    color.copy(
        alpha = if (MochiTheme.colorScheme.isDark) {
            if (subtle) 0.16f else 0.20f
        } else {
            if (subtle) 0.10f else 0.12f
        },
    )

@Composable
@ReadOnlyComposable
fun softNeutralTint(strong: Boolean = false): Color =
    MochiTheme.colorScheme.onSurface.copy(
        alpha = if (MochiTheme.colorScheme.isDark) {
            if (strong) 0.14f else 0.08f
        } else {
            if (strong) 0.08f else 0.05f
        },
    )

@Composable
@ReadOnlyComposable
fun surfaceVariantTint(): Color =
    MochiTheme.colorScheme.surfaceVariant.copy(
        alpha = if (MochiTheme.colorScheme.isDark) 0.55f else 0.70f,
    )
