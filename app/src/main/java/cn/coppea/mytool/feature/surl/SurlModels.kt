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
    val lastCreated: SurlLink? = null,
)

object SurlVisuals {
    private val SCHEME_RE = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val WWW_RE = Regex("^www\\.", RegexOption.IGNORE_CASE)
    private val CREATED_AT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault())

    fun extractHost(url: String): String =
        runCatching { URI(url.trim()).host }
            .getOrNull()
            ?.lowercase(Locale.ROOT)
            ?.removePrefix("www.")
            .orEmpty()

    fun displayTitle(link: SurlLink): String =
        link.note.trim().ifEmpty { extractHost(link.url).ifEmpty { link.slug } }

    fun displaySubtitle(link: SurlLink): String {
        val compact = compactUrl(link.url)
        if (link.note.isNotBlank()) return compact
        val host = extractHost(link.url)
        return if (host.isNotBlank() && compact.startsWith(host, ignoreCase = true)) {
            compact.substring(host.length)
        } else {
            compact
        }
    }

    fun faviconCandidates(url: String): List<String> {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return emptyList()
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return emptyList()
        if (scheme != "http" && scheme != "https") return emptyList()
        val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val portSuffix = if (uri.port > 0) ":${uri.port}" else ""
        val origin = "$scheme://$host$portSuffix"
        return listOf("$origin/favicon.ico", "$origin/apple-touch-icon.png")
    }

    fun formatCreatedAt(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (epochMs <= 0L) return "—"
        return Instant.ofEpochMilli(epochMs).atZone(zoneId).format(CREATED_AT_FMT)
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
