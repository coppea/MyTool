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
import androidx.compose.ui.res.painterResource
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

data class SubsIconGroup(
    val title: String,
    val choices: List<SubsIconChoice>,
)

object SubsIcons {
    val ICON_RE: Regex = Regex("^[a-z0-9-]{1,24}$")

    val GROUPS: List<SubsIconGroup> = listOf(
        SubsIconGroup(
            title = "常用分类",
            choices = listOf(
                SubsIconChoice("vps", "主机"),
                SubsIconChoice("domain", "域名"),
                SubsIconChoice("insurance", "商险"),
                SubsIconChoice("sim", "手机卡"),
                SubsIconChoice("ai", "AI"),
                SubsIconChoice("member", "会员"),
                SubsIconChoice("network", "网络"),
                SubsIconChoice("other", "其他"),
            ),
        ),
        SubsIconGroup(
            title = "影音娱乐",
            choices = listOf(
                SubsIconChoice("youku", "优酷"),
                SubsIconChoice("tencentvideo", "腾讯视频"),
                SubsIconChoice("iqiyi", "爱奇艺"),
                SubsIconChoice("bilibili", "B站"),
                SubsIconChoice("youtube", "YouTube"),
                SubsIconChoice("netflix", "Netflix"),
                SubsIconChoice("netease", "网易云"),
                SubsIconChoice("qqmusic", "QQ音乐"),
                SubsIconChoice("kugou", "酷狗"),
                SubsIconChoice("spotify", "Spotify"),
                SubsIconChoice("applemusic", "Apple Music"),
            ),
        ),
        SubsIconGroup(
            title = "电商社交",
            choices = listOf(
                SubsIconChoice("taobao", "淘宝"),
                SubsIconChoice("jd", "京东"),
                SubsIconChoice("meituan", "美团"),
                SubsIconChoice("wechat", "微信"),
                SubsIconChoice("alipay", "支付宝"),
                SubsIconChoice("qq", "QQ"),
                SubsIconChoice("douyin", "抖音"),
                SubsIconChoice("xiaohongshu", "小红书"),
                SubsIconChoice("zhihu", "知乎"),
                SubsIconChoice("weread", "微信读书"),
            ),
        ),
        SubsIconGroup(
            title = "网盘效率",
            choices = listOf(
                SubsIconChoice("xunlei", "迅雷"),
                SubsIconChoice("baidu", "百度网盘"),
                SubsIconChoice("aliyundrive", "阿里云盘"),
                SubsIconChoice("quark", "夸克"),
                SubsIconChoice("pan115", "115网盘"),
                SubsIconChoice("pikpak", "PikPak"),
                SubsIconChoice("onedrive", "OneDrive"),
                SubsIconChoice("icloud", "iCloud"),
                SubsIconChoice("wps", "WPS"),
                SubsIconChoice("onepassword", "1Password"),
            ),
        ),
        SubsIconGroup(
            title = "AI 与云服务",
            choices = listOf(
                SubsIconChoice("chatgpt", "ChatGPT"),
                SubsIconChoice("claude", "Claude"),
                SubsIconChoice("gemini", "Gemini"),
                SubsIconChoice("deepseek", "DeepSeek"),
                SubsIconChoice("tencentcloud", "腾讯云"),
                SubsIconChoice("aliyun", "阿里云"),
                SubsIconChoice("cloudflare", "Cloudflare"),
                SubsIconChoice("aws", "AWS"),
                SubsIconChoice("oracle", "甲骨文云"),
                SubsIconChoice("gcp", "Google Cloud"),
                SubsIconChoice("azure", "Azure"),
                SubsIconChoice("digitalocean", "DigitalOcean"),
                SubsIconChoice("proxmox", "Proxmox"),
                SubsIconChoice("github", "GitHub"),
                SubsIconChoice("telegram", "Telegram"),
                SubsIconChoice("steam", "Steam"),
                SubsIconChoice("duolingo", "多邻国"),
            ),
        ),
    )

    val CHOICES: List<SubsIconChoice> = GROUPS.flatMap { it.choices }

    val VALID_KEYS: Set<String> = CHOICES.mapTo(LinkedHashSet()) { it.key }

    val LUCIDE_BY_KEY: Map<String, String> = mapOf(
        "ai" to "sparkles",
        "member" to "crown",
        "network" to "wifi",
        "other" to "layers",
    )

    private val LEGACY_KEY_ALIASES: Map<String, String> = mapOf(
        "server" to "vps",
        "globe" to "domain",
        "globe-lock" to "domain",
        "shield-check" to "insurance",
        "heart-pulse" to "insurance",
        "smartphone" to "sim",
        "card-sim" to "sim",
        "sparkles" to "ai",
        "crown" to "member",
        "wifi" to "network",
        "layers" to "other",
    )

    private val LABEL_BY_KEY: Map<String, String> = CHOICES.associate { it.key to it.label }

    // Ordered specific-before-generic so compound brands (e.g. 阿里云盘 / 腾讯视频) match first.
    private val KEYWORD_RULES: List<Pair<List<String>, String>> = listOf(
        listOf("迅雷", "xunlei") to "xunlei",
        listOf("腾讯视频", "tencentvideo") to "tencentvideo",
        listOf("腾讯云", "无忧云", "锐驰", "tencent") to "tencentcloud",
        listOf("阿里云盘", "aliyundrive") to "aliyundrive",
        listOf("阿里云", "aliyun", "alibabacloud") to "aliyun",
        listOf("爱奇艺", "iqiyi") to "iqiyi",
        listOf("b站", "哔哩哔哩", "bilibili", "大会员") to "bilibili",
        listOf("优酷", "youku") to "youku",
        listOf("youtube", "油管") to "youtube",
        listOf("netflix", "奈飞", "网飞") to "netflix",
        listOf("网易云", "netease") to "netease",
        listOf("qq音乐", "qqmusic") to "qqmusic",
        listOf("酷狗", "kugou") to "kugou",
        listOf("spotify") to "spotify",
        listOf("apple music", "applemusic") to "applemusic",
        listOf("淘宝", "88vip", "taobao", "天猫") to "taobao",
        listOf("京东", "jd") to "jd",
        listOf("美团", "meituan") to "meituan",
        listOf("微信读书", "weread") to "weread",
        listOf("微信", "wechat") to "wechat",
        listOf("支付宝", "alipay") to "alipay",
        listOf("qq", "svip") to "qq",
        listOf("抖音", "douyin", "tiktok") to "douyin",
        listOf("小红书", "xiaohongshu") to "xiaohongshu",
        listOf("知乎", "zhihu") to "zhihu",
        listOf("百度网盘", "百度云", "baidu") to "baidu",
        listOf("夸克", "quark") to "quark",
        listOf("115网盘", "115") to "pan115",
        listOf("pikpak") to "pikpak",
        listOf("onedrive", "office 365", "microsoft 365") to "onedrive",
        listOf("icloud") to "icloud",
        listOf("wps") to "wps",
        listOf("1password", "1pass", "密码") to "onepassword",
        listOf("chatgpt", "openai", "gpt") to "chatgpt",
        listOf("claude", "anthropic") to "claude",
        listOf("gemini") to "gemini",
        listOf("deepseek") to "deepseek",
        listOf("cloudflare") to "cloudflare",
        listOf("aws", "amazon") to "aws",
        listOf("甲骨文", "oracle") to "oracle",
        listOf("google cloud", "gcp") to "gcp",
        listOf("azure") to "azure",
        listOf("digitalocean") to "digitalocean",
        listOf("proxmox", "pve") to "proxmox",
        listOf("github") to "github",
        listOf("telegram", "tg") to "telegram",
        listOf("steam") to "steam",
        listOf("多邻国", "duolingo") to "duolingo",
        // Generic categories
        listOf("sim", "esim", "clubsim", "手机卡", "话费", "流量") to "sim",
        listOf("ai", "cursor", "copilot", "perplexity", "kimi") to "ai",
        listOf("保险", "商险", "医疗", "医保", "车险", "寿险", "重疾", "意外险") to "insurance",
        listOf("域名", ".com", ".cn", ".net", ".org", ".io", ".dev", ".xyz", ".top", ".me", ".best", ".win") to "domain",
        listOf("vps", "服务器", "主机", "server", "轻量", "野草云", "落地", "wap", "ix", "vercel", "edgeone") to "vps",
        listOf("宽带", "wifi", "机场", "梯子") to "network",
    )

    fun normalizeKey(raw: String?): String? {
        val clean = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean.isEmpty()) return null
        val mapped = LEGACY_KEY_ALIASES[clean] ?: clean
        return mapped.takeIf { it in VALID_KEYS }
    }

    fun hasVectorDrawable(key: String): Boolean = key in SubsVectorDrawables.KEYS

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
            keywords.any { matchesKeyword(lower, it) }
        }?.second
    }

    fun resolveIconKey(item: SubsItem): String =
        normalizeKey(item.icon) ?: inferFromName(item.name) ?: defaultForKind(item.kind)

    private fun isAsciiAlnum(ch: Char): Boolean = ch in 'a'..'z' || ch in '0'..'9'

    /**
     * Uses ASCII alphanumeric boundary checks for short pure-ASCII tokens (e.g. `jd`, `ix`, `ai`, `115`)
     * to avoid false positives inside unrelated words or numbers.
     */
    private fun matchesKeyword(lower: String, keyword: String): Boolean {
        val needsBoundary = keyword.length <= 3 && keyword.all(::isAsciiAlnum)
        if (!needsBoundary) return lower.contains(keyword)
        var start = 0
        while (start <= lower.length - keyword.length) {
            val idx = lower.indexOf(keyword, start)
            if (idx < 0) return false
            val beforeOk = idx == 0 || !isAsciiAlnum(lower[idx - 1])
            val afterIdx = idx + keyword.length
            val afterOk = afterIdx == lower.length || !isAsciiAlnum(lower[afterIdx])
            if (beforeOk && afterOk) return true
            start = idx + 1
        }
        return false
    }
}

@Composable
fun SubsIconGlyph(
    iconKey: String,
    tint: Color,
    fallbackKey: String = "other",
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    val vectorSpec = SubsVectorDrawables.forKey(iconKey)
    if (vectorSpec != null) {
        Image(
            painter = painterResource(vectorSpec.resId),
            contentDescription = null,
            colorFilter = ColorFilter.tint(tint),
            modifier = modifier.size(size * vectorSpec.opticalScale),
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
    iconSize: Dp = 22.dp,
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
    iconSize: Dp = 22.dp,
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
