package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.network.BaseUrl
import java.net.URI
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SurlLink(
    val slug: String,
    val url: String,
    val note: String = "",
    @SerialName("created_at")
    val createdAt: Long = 0L,
)

@Serializable
data class SurlListResponse(
    val items: List<SurlLink> = emptyList(),
    @SerialName("next_cursor")
    val nextCursor: String? = null,
)

@Serializable
data class SurlCreateRequest(
    val url: String,
    val slug: String = "",
    val note: String = "",
)

@Serializable
data class SurlErrorEnvelope(
    val error: SurlErrorBody? = null,
)

@Serializable
data class SurlErrorBody(
    val code: String = "",
    val message: String = "",
)

data class SurlConfig(
    val base: String = "",
    val apiToken: String = "",
) {
    val normalizedBase: String
        get() = BaseUrl.normalize(base)

    val isReady: Boolean
        get() = normalizedBase.isNotBlank() && apiToken.isNotBlank()

    fun shortUrlOf(slug: String): String =
        if (normalizedBase.isBlank()) "" else "$normalizedBase/$slug"
}

class SurlApiException(
    message: String,
    val code: String = "",
    val status: Int = 0,
) : RuntimeException(message)

data class SurlUiState(
    val config: SurlConfig = SurlConfig(),
    val configError: String? = null,
    val items: List<SurlLink> = emptyList(),
    val nextCursor: String? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val creating: Boolean = false,
    val listError: String? = null,
    val lastCreated: SurlLink? = null,
)

object SurlVisuals {
    val PALETTE_ARGB: List<Long> = listOf(
        0xFF2563EBL,
        0xFF7C3AEDL,
        0xFF0D9488L,
        0xFF16A34AL,
        0xFFF97316L,
        0xFFDB2777L,
        0xFFCA8A04L,
        0xFF475569L,
    )

    private val ICON_RULES: List<Pair<List<String>, String>> = listOf(
        listOf("github", "gitlab", "gitee", "bitbucket", "stackoverflow", "codepen", "npmjs", "pypi") to "code",
        listOf("bilibili", "b23.tv", "youtube", "youtu.be", "vimeo", "douyin", "iqiyi", "youku", "netflix") to "tv",
        listOf("pan.baidu", "quark", "aliyundrive", "alipan", "drive.google", "icloud", "onedrive", "dropbox", "123pan", "lanzou") to "cloud",
        listOf("docs.google", "notion", "feishu", "lark", "yuque", "shimo", "wolai", "docs.", "wiki") to "file-text",
        listOf("mp.weixin", "zhihu", "juejin", "medium", "substack", "csdn", "cnblogs") to "book-open",
        listOf("taobao", "tmall", "jd.com", "pinduoduo", "amazon", "xiaohongshu") to "shopping-bag",
        listOf("music.163", "y.qq", "spotify", "music.apple") to "music",
    )

    fun extractHost(url: String): String =
        runCatching { URI(url.trim()).host }
            .getOrNull()
            ?.lowercase(Locale.ROOT)
            ?.removePrefix("www.")
            .orEmpty()

    fun displayTitle(link: SurlLink): String =
        link.note.trim().ifEmpty { extractHost(link.url).ifEmpty { link.slug } }

    fun iconForUrl(url: String): String {
        val host = extractHost(url)
        if (host.isEmpty()) return "link-2"
        return ICON_RULES.firstOrNull { (keywords, _) ->
            keywords.any { host.contains(it) }
        }?.second ?: "link-2"
    }

    fun colorIndexFor(link: SurlLink): Int {
        val key = extractHost(link.url).ifEmpty { link.slug }
        return (key.hashCode() and 0x7FFFFFFF) % PALETTE_ARGB.size
    }
}
