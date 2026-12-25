package cn.coppea.mytool.feature.subs

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.MochiIconTileShape
import cn.coppea.mytool.core.ui.MochiPalette
import java.util.Locale
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.icons.rememberMochiLucideIcon
import ui.feice.mochi.theme.MochiTheme

data class SubsIconChoice(
    val key: String,
    val label: String,
)

object SubsIcons {
    val ICON_RE: Regex = Regex("^[a-z0-9-]{1,24}$")

    val CHOICES: List<SubsIconChoice> = listOf(
        // Row 1: recurring brands
        SubsIconChoice("xunlei", "迅雷"),
        SubsIconChoice("tencentcloud", "腾讯云"),
        SubsIconChoice("taobao", "淘宝"),
        SubsIconChoice("jd", "京东"),
        SubsIconChoice("youku", "优酷"),
        SubsIconChoice("youtube", "YouTube"),
        // Row 2: brands + infra
        SubsIconChoice("netease", "网易云"),
        SubsIconChoice("baidu", "百度网盘"),
        SubsIconChoice("onepassword", "1Pass"),
        SubsIconChoice("wps", "WPS"),
        SubsIconChoice("vps", "主机"),
        SubsIconChoice("domain", "域名"),
        // Row 3: categories + expansion
        SubsIconChoice("insurance", "商险"),
        SubsIconChoice("sim", "手机卡"),
        SubsIconChoice("ai", "AI"),
        SubsIconChoice("member", "会员"),
        SubsIconChoice("network", "网络"),
        SubsIconChoice("other", "其他"),
    )

    val VALID_KEYS: Set<String> = CHOICES.mapTo(LinkedHashSet()) { it.key }

    val LUCIDE_BY_KEY: Map<String, String> = mapOf(
        "vps" to "server",
        "domain" to "globe",
        "insurance" to "shield-check",
        "sim" to "smartphone",
        "ai" to "sparkles",
        "member" to "crown",
        "network" to "wifi",
        "other" to "layers",
    )

    private val LEGACY_KEY_ALIASES: Map<String, String> = mapOf(
        "server" to "vps",
        "globe" to "domain",
        "shield-check" to "insurance",
        "smartphone" to "sim",
        "sparkles" to "ai",
        "crown" to "member",
        "wifi" to "network",
        "layers" to "other",
    )

    private val LABEL_BY_KEY: Map<String, String> = CHOICES.associate { it.key to it.label }

    private val KEYWORD_RULES: List<Pair<List<String>, String>> = listOf(
        listOf("迅雷", "xunlei") to "xunlei",
        listOf("腾讯云", "无忧云", "锐驰", "tencent") to "tencentcloud",
        listOf("淘宝", "88vip", "taobao", "天猫") to "taobao",
        listOf("京东", "jd") to "jd",
        listOf("优酷", "youku") to "youku",
        listOf("youtube", "油管") to "youtube",
        listOf("网易云", "netease") to "netease",
        listOf("百度网盘", "百度云", "baidu") to "baidu",
        listOf("1password", "1pass", "密码") to "onepassword",
        listOf("wps") to "wps",
        listOf("sim", "esim", "clubsim", "手机卡", "话费", "流量") to "sim",
        listOf("ai", "gpt", "chatgpt", "claude", "gemini", "openai", "cursor", "copilot", "deepseek") to "ai",
        listOf("保险", "商险", "医疗", "医保", "车险", "寿险", "重疾", "意外险") to "insurance",
        listOf("域名", ".com", ".cn", ".net", ".org", ".io", ".dev", ".xyz", ".top", ".me", ".best", ".win", "cloudflare") to "domain",
        listOf("vps", "服务器", "主机", "server", "轻量", "野草云", "落地", "aws", "vercel", "edgeone") to "vps",
        listOf("宽带", "wifi", "机场", "梯子") to "network",
    )

    fun normalizeKey(raw: String?): String? {
        val clean = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean.isEmpty()) return null
        val mapped = LEGACY_KEY_ALIASES[clean] ?: clean
        return mapped.takeIf { it in VALID_KEYS }
    }

    fun isBrandKey(key: String): Boolean = key in SubsBrandVectors.KEYS

    fun lucideNameFor(key: String, fallbackKey: String = "other"): String =
        LUCIDE_BY_KEY[key] ?: LUCIDE_BY_KEY[fallbackKey] ?: "layers"

    fun labelFor(key: String): String? =
        normalizeKey(key)?.let { LABEL_BY_KEY[it] }

    fun defaultForKind(kindWire: String): String = when (SubsKind.fromWire(kindWire)) {
        SubsKind.MEMBER -> "member"
        SubsKind.INFRA -> "vps"
        SubsKind.DOMAIN -> "domain"
        SubsKind.INSURANCE -> "insurance"
        SubsKind.OTHER -> "other"
    }

    fun inferFromName(name: String): String? {
        val lower = name.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return null
        return KEYWORD_RULES.firstOrNull { (keywords, _) ->
            keywords.any { lower.contains(it) }
        }?.second
    }

    fun resolveIconKey(item: SubsItem): String =
        normalizeKey(item.icon) ?: inferFromName(item.name) ?: defaultForKind(item.kind)
}

@Composable
fun SubsIconGlyph(
    iconKey: String,
    tint: Color,
    fallbackKey: String = "other",
    size: Dp = 19.dp,
    modifier: Modifier = Modifier,
) {
    val brandVector = SubsBrandVectors.forKey(iconKey)
    if (brandVector != null) {
        Image(
            imageVector = brandVector,
            contentDescription = null,
            colorFilter = ColorFilter.tint(tint),
            modifier = modifier.size(size),
        )
    } else {
        val lucideName = SubsIcons.lucideNameFor(iconKey, fallbackKey)
        val resolvedVector = rememberMochiLucideIcon(lucideName)
        val safeName = if (resolvedVector != null) lucideName else SubsIcons.lucideNameFor(fallbackKey)
        MochiLucideIcon(
            name = safeName,
            size = size,
            tint = tint,
            modifier = modifier,
        )
    }
}

@Composable
fun SubsIconTile(
    iconKey: String,
    accent: Color,
    fallbackKey: String = "other",
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp,
    modifier: Modifier = Modifier,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val bg = accent.copy(alpha = if (isDark) 0.20f else 0.12f)
    Box(
        modifier = modifier
            .size(size)
            .clip(MochiIconTileShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        SubsIconGlyph(
            iconKey = iconKey,
            tint = accent,
            fallbackKey = fallbackKey,
            size = iconSize,
        )
    }
}

@Composable
fun SubsIconBadge(
    item: SubsItem,
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp,
    modifier: Modifier = Modifier,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val hex = remember(item.id, item.color) { SubsCalculator.resolveColorHex(item) }
    val accent = remember(hex, isDark) { MochiPalette.resolveHex(hex, isDark) }
    val iconKey = remember(item.icon, item.name, item.kind) { SubsIcons.resolveIconKey(item) }
    val fallback = remember(item.kind) { SubsIcons.defaultForKind(item.kind) }

    SubsIconTile(
        iconKey = iconKey,
        accent = accent,
        fallbackKey = fallback,
        size = size,
        iconSize = iconSize,
        modifier = modifier,
    )
}
