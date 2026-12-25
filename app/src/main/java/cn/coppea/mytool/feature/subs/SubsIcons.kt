package cn.coppea.mytool.feature.subs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.icons.rememberMochiLucideIcon
import ui.feice.mochi.theme.MochiTheme
import java.util.Locale

data class SubsIconChoice(
    val key: String,
    val label: String,
)

object SubsIcons {
    val ICON_RE: Regex = Regex("^[a-z0-9-]{1,24}$")

    val CHOICES: List<SubsIconChoice> = listOf(
        SubsIconChoice("crown", "会员"),
        SubsIconChoice("tv", "视频"),
        SubsIconChoice("music", "音乐"),
        SubsIconChoice("film", "影视"),
        SubsIconChoice("gamepad-2", "游戏"),
        SubsIconChoice("book-open", "阅读"),
        SubsIconChoice("sparkles", "AI"),
        SubsIconChoice("bot", "助手"),
        SubsIconChoice("server", "主机"),
        SubsIconChoice("cloud", "云盘"),
        SubsIconChoice("globe", "域名"),
        SubsIconChoice("wifi", "网络"),
        SubsIconChoice("database", "存储"),
        SubsIconChoice("hard-drive", "硬盘"),
        SubsIconChoice("code", "开发"),
        SubsIconChoice("zap", "加速"),
        SubsIconChoice("shield-check", "商险"),
        SubsIconChoice("heart-pulse", "健康"),
        SubsIconChoice("car", "出行"),
        SubsIconChoice("home", "居家"),
        SubsIconChoice("smartphone", "通信"),
        SubsIconChoice("mail", "邮箱"),
        SubsIconChoice("credit-card", "账单"),
        SubsIconChoice("layers", "其他"),
    )

    val VALID_KEYS: Set<String> = CHOICES.mapTo(LinkedHashSet()) { it.key }

    private val LABEL_BY_KEY: Map<String, String> = CHOICES.associate { it.key to it.label }

    private val KEYWORD_RULES: List<Pair<List<String>, String>> = listOf(
        listOf("ai", "gpt", "chatgpt", "claude", "gemini", "openai", "cursor", "copilot", "deepseek") to "sparkles",
        listOf("音乐", "music", "spotify", "网易云", "qq音乐") to "music",
        listOf("视频", "影视", "b站", "bilibili", "爱奇艺", "优酷", "netflix", "youtube", "disney", "芒果") to "tv",
        listOf("游戏", "steam", "playstation", "psn", "xbox", "switch", "任天堂") to "gamepad-2",
        listOf("读书", "阅读", "kindle", "微信读书", "杂志", "期刊") to "book-open",
        listOf("保险", "商险", "医疗", "医保", "车险", "寿险", "重疾", "意外险") to "shield-check",
        listOf("健身", "健康", "体检") to "heart-pulse",
        listOf("网盘", "icloud", "onedrive", "夸克", "百度网盘", "dropbox", "oss") to "cloud",
        listOf("域名", ".com", ".cn", ".net", ".org", ".io", ".dev", ".xyz", ".top", ".me", "cloudflare") to "globe",
        listOf("vps", "服务器", "主机", "server", "轻量", "云", "aws", "github", "vercel", "edgeone") to "server",
        listOf("宽带", "流量", "话费", "手机", "电信", "联通", "移动", "esim", "wifi", "机场", "梯子") to "wifi",
        listOf("邮箱", "mail", "gmail", "outlook") to "mail",
        listOf("停车", "加油", "etc", "车") to "car",
        listOf("房", "物业", "水电", "燃气") to "home",
    )

    fun labelFor(key: String): String? = LABEL_BY_KEY[key.trim().lowercase(Locale.ROOT)]

    fun defaultForKind(kindWire: String): String = when (SubsKind.fromWire(kindWire)) {
        SubsKind.MEMBER -> "crown"
        SubsKind.INFRA -> "server"
        SubsKind.DOMAIN -> "globe"
        SubsKind.INSURANCE -> "shield-check"
        SubsKind.OTHER -> "layers"
    }

    fun inferFromName(name: String): String? {
        val lower = name.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return null
        return KEYWORD_RULES.firstOrNull { (keywords, _) ->
            keywords.any { lower.contains(it) }
        }?.second
    }

    fun resolveIconName(item: SubsItem): String {
        val custom = item.icon.trim().lowercase(Locale.ROOT)
        if (custom.isNotEmpty() && custom in VALID_KEYS) return custom
        return inferFromName(item.name) ?: defaultForKind(item.kind)
    }
}

@Composable
fun SubsIconTile(
    iconName: String,
    accent: Color,
    fallbackIconName: String = "layers",
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val shape = RoundedCornerShape(size * 0.27f)
    val bg = accent.copy(alpha = if (isDark) 0.22f else 0.13f)
    val borderColor = accent.copy(alpha = if (isDark) 0.34f else 0.22f)
    val resolvedVector = rememberMochiLucideIcon(iconName)
    val safeName = if (resolvedVector != null) iconName else fallbackIconName

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bg)
            .border(0.75.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = safeName,
            size = iconSize,
            tint = accent,
        )
    }
}

@Composable
fun SubsIconBadge(
    item: SubsItem,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    val hex = remember(item.id, item.color) { SubsCalculator.resolveColorHex(item) }
    val accent = remember(hex) { parseHexColor(hex) }
    val iconName = remember(item.icon, item.name, item.kind) { SubsIcons.resolveIconName(item) }
    val fallback = remember(item.kind) { SubsIcons.defaultForKind(item.kind) }

    SubsIconTile(
        iconName = iconName,
        accent = accent,
        fallbackIconName = fallback,
        size = size,
        iconSize = iconSize,
        modifier = modifier,
    )
}
