package cn.coppea.mytool.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.icons.rememberMochiLucideIcon
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiSuperellipse
import ui.feice.mochi.shape.mochiBorder
import ui.feice.mochi.theme.MochiTheme

/** iOS squircle superellipse used consistently across icon tiles. */
val MochiIconTileShape: Shape = MochiSuperellipse()

data class AdaptiveTone(
    val light: Color,
    val dark: Color,
) {
    fun resolve(isDark: Boolean): Color = if (isDark) dark else light
}

/**
 * Harmonious iOS system-inspired light/dark adaptive palette.
 * Dark mode variants are lifted for crisp readability on OLED pure black canvases.
 */
object MochiPalette {
    val Red = AdaptiveTone(Color(0xFFFF3B30), Color(0xFFFF453A))
    val Amber = AdaptiveTone(Color(0xFFD97706), Color(0xFFFF9F0A))
    val Green = AdaptiveTone(Color(0xFF248A3D), Color(0xFF30D158))
    val Blue = AdaptiveTone(Color(0xFF007AFF), Color(0xFF0A84FF))
    val Orange = AdaptiveTone(Color(0xFFE67700), Color(0xFFFF9F0A))
    val Purple = AdaptiveTone(Color(0xFFAF52DE), Color(0xFFBF5AF2))
    val Teal = AdaptiveTone(Color(0xFF0D9488), Color(0xFF40C8E0))
    val Pink = AdaptiveTone(Color(0xFFD6336C), Color(0xFFFF375F))
    val Indigo = AdaptiveTone(Color(0xFF5856D6), Color(0xFF5E5CE6))
    val Slate = AdaptiveTone(Color(0xFF636366), Color(0xFF98989D))

    val ACCENTS: List<AdaptiveTone> = listOf(
        Orange,
        Green,
        Blue,
        Purple,
        Teal,
        Pink,
        Indigo,
        Slate,
    )

    const val ACCENT_COUNT: Int = 8

    private val PRESET_HEX_MAP: Map<String, AdaptiveTone> = mapOf(
        // Current iOS light presets
        "#e67700" to Orange,
        "#248a3d" to Green,
        "#007aff" to Blue,
        "#af52de" to Purple,
        "#0d9488" to Teal,
        "#d6336c" to Pink,
        "#5856d6" to Indigo,
        "#636366" to Slate,
        // Legacy Tailwind hexes saved on existing records
        "#f97316" to Orange,
        "#16a34a" to Green,
        "#2563eb" to Blue,
        "#7c3aed" to Purple,
        "#db2777" to Pink,
        "#ca8a04" to Amber,
        "#475569" to Slate,
    )

    fun accentAt(index: Int, isDark: Boolean): Color =
        ACCENTS[Math.floorMod(index, ACCENTS.size)].resolve(isDark)

    fun parseHex(hex: String): Color {
        val clean = hex.trim().removePrefix("#")
        val rgb = clean.toLongOrNull(16) ?: 0x007AFFL
        return Color((0xFF000000L or rgb).toInt())
    }

    fun resolveHex(hex: String, isDark: Boolean): Color {
        val normalized = hex.trim().lowercase(Locale.ROOT)
        PRESET_HEX_MAP[normalized]?.let { return it.resolve(isDark) }
        val base = parseHex(normalized)
        if (!isDark) return base
        val luma = 0.299f * base.red + 0.587f * base.green + 0.114f * base.blue
        return if (luma < 0.42f) lerp(base, Color.White, 0.22f) else base
    }
}

/**
 * Borderless soft-tinted superellipse Lucide icon tile matching Mochi iOS 26 aesthetics.
 * When [ringColor] is supplied (e.g. active picker state), draws an anti-aliased [mochiBorder].
 */
@Composable
fun MochiIconTile(
    iconName: String,
    tint: Color,
    modifier: Modifier = Modifier,
    fallbackIconName: String = "layers",
    size: Dp = 38.dp,
    iconSize: Dp = size * 0.5f,
    containerColor: Color? = null,
    ringColor: Color? = null,
    ringWidth: Dp = 1.5.dp,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val bg = containerColor ?: tint.copy(alpha = if (isDark) 0.20f else 0.12f)
    val resolvedVector = rememberMochiLucideIcon(iconName)
    val safeName = if (resolvedVector != null) iconName else fallbackIconName

    val boxModifier = modifier
        .size(size)
        .clip(MochiIconTileShape)
        .background(bg)
        .let { base ->
            if (ringColor != null) {
                base.mochiBorder(ringWidth, ringColor, MochiIconTileShape)
            } else {
                base
            }
        }

    Box(
        modifier = boxModifier,
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = safeName,
            size = iconSize,
            tint = tint,
        )
    }
}

/**
 * Borderless soft-tinted capsule tag consistent with `MochiListStatusChip`.
 */
@Composable
fun MochiPill(
    text: String,
    tint: Color,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    maxWidth: Dp = Dp.Unspecified,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val bg = containerColor ?: tint.copy(alpha = if (isDark) 0.20f else 0.12f)

    Box(
        modifier = modifier
            .let { base -> if (maxWidth != Dp.Unspecified) base.widthIn(max = maxWidth) else base }
            .clip(MochiCapsule)
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
