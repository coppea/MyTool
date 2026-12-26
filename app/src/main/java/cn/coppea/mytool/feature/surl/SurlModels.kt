package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.network.BaseUrl
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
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
data class SurlUpdateRequest(
    val url: String,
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
    val updating: Boolean = false,
    val listError: String? = null,
)

object SurlVisuals {
    private val SCHEME_RE = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val WWW_RE = Regex("^www\\.", RegexOption.IGNORE_CASE)
    private val SAME_YEAR_FMT = DateTimeFormatter.ofPattern("M/d", Locale.ROOT)
    private val CROSS_YEAR_FMT = DateTimeFormatter.ofPattern("yy/M/d", Locale.ROOT)

    fun extractRawHost(url: String): String =
        runCatching { URI(url.trim()).host }
            .getOrNull()
            ?.lowercase(Locale.ROOT)
            .orEmpty()

    fun extractHost(url: String): String =
        extractRawHost(url).removePrefix("www.")

    fun displayTitle(link: SurlLink): String =
        link.note.trim().ifEmpty { extractHost(link.url).ifEmpty { link.slug } }

    fun displaySubtitle(link: SurlLink): String {
        val compact = compactUrl(link.url)
        if (link.note.isNotBlank()) return compact
        val host = extractHost(link.url)
        if (host.isNotBlank() && compact.startsWith(host, ignoreCase = true)) {
            val remainder = compact.substring(host.length)
            if (remainder.isNotBlank()) return remainder
        }
        return compact
    }

    fun formatRelativeTime(
        epochMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (epochMs <= 0L) return ""
        val diffSec = maxOf(0L, (nowMs - epochMs) / 1000L)
        return when {
            diffSec < 120L -> "刚刚"
            diffSec < 3600L -> "${diffSec / 60L}分钟前"
            diffSec < 86400L -> "${diffSec / 3600L}小时前"
            diffSec < 7L * 86400L -> "${diffSec / 86400L}天前"
            else -> {
                val created = Instant.ofEpochMilli(epochMs).atZone(zoneId)
                val now = Instant.ofEpochMilli(nowMs).atZone(zoneId)
                val fmt = if (created.year == now.year) SAME_YEAR_FMT else CROSS_YEAR_FMT
                created.format(fmt)
            }
        }
    }

    fun compactUrl(url: String): String {
        val trimmed = url.trim()
        val stripped = trimmed
            .replaceFirst(SCHEME_RE, "")
            .replaceFirst(WWW_RE, "")
            .trimEnd('/')
        return stripped.ifEmpty { trimmed }
    }
}
