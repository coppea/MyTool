package cn.coppea.mytool.feature.subs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import cn.coppea.mytool.core.theme.AppTone
import java.util.Locale
import ui.feice.mochi.theme.MochiTheme

/**
 * 用户自选订阅标签色（数据层持久化 hex），与 UI 主题语义色分离。
 */
object SubsPalette {
    private val PRESET_HEX_MAP: Map<String, AppTone> = mapOf(
        // Current iOS light presets
        "#e67700" to AppTone.Orange,
        "#248a3d" to AppTone.Green,
        "#007aff" to AppTone.Blue,
        "#af52de" to AppTone.Purple,
        "#0d9488" to AppTone.Teal,
        "#d6336c" to AppTone.Pink,
        "#5856d6" to AppTone.Indigo,
        "#636366" to AppTone.Slate,
        // Legacy Tailwind hexes saved on existing records
        "#f97316" to AppTone.Orange,
        "#16a34a" to AppTone.Green,
        "#2563eb" to AppTone.Blue,
        "#7c3aed" to AppTone.Purple,
        "#db2777" to AppTone.Pink,
        "#ca8a04" to AppTone.Amber,
        "#475569" to AppTone.Slate,
    )

    fun parseHex(hex: String): Color {
        val clean = hex.trim().removePrefix("#")
        val rgb = clean.toLongOrNull(16) ?: 0x007AFFL
        return Color((0xFF000000L or rgb).toInt())
    }

    fun resolveHex(hex: String, isDark: Boolean): Color {
        val normalized = hex.trim().lowercase(Locale.ROOT)
        PRESET_HEX_MAP[normalized]?.let { return if (isDark) it.dark else it.light }
        val base = parseHex(normalized)
        if (!isDark) return base
        val luma = 0.299f * base.red + 0.587f * base.green + 0.114f * base.blue
        return if (luma < 0.42f) lerp(base, Color.White, 0.22f) else base
    }
}

@Composable
fun rememberSubsColor(hex: String): Color {
    val isDark = MochiTheme.colorScheme.isDark
    return remember(hex, isDark) { SubsPalette.resolveHex(hex, isDark) }
}
