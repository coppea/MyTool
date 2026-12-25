package cn.coppea.mytool.feature.gist

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val GIST_API_BASE = "https://api.github.com"
const val GIST_MAX_FILE_BYTES = 1024 * 1024

data class GistConfig(
    val token: String = "",
    val gistId: String = "",
) {
    val normalizedToken: String get() = token.trim()
    val normalizedGistId: String get() = GistRefs.parseGistRef(gistId)
    val hasToken: Boolean get() = normalizedToken.isNotEmpty()
    val hasGistId: Boolean get() = normalizedGistId.isNotEmpty()
    val isReady: Boolean get() = hasToken
}

data class GistFile(
    val name: String,
    val content: String,
    val truncated: Boolean,
    val rawUrl: String,
    val size: Long,
)

data class GistDoc(
    val id: String,
    val description: String,
    val files: List<GistFile>,
    val version: String,
    val updatedAt: String,
)

data class GistFileSummary(
    val name: String,
    val size: Long,
)

data class GistListItem(
    val id: String,
    val description: String,
    val files: List<GistFileSummary>,
    val updatedAt: String,
    val isPublic: Boolean,
)

enum class GistEditorMode {
    VISUAL,
    SOURCE,
}

open class GistApiException(
    message: String,
    val statusCode: Int = 0,
) : Exception(message)

class GistConflictException(
    val remote: GistDoc,
) : GistApiException("远端 Gist 已被其他设备更新", 409)

object GistRefs {
    private val GIST_URL_RE = Regex(
        "gist\\.github\\.com/(?:[^/\\s?#]+/)?([0-9a-f]{5,})(?:\\.git)?(?:[/?#].*)?$",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_ID_RE = Regex("^[0-9a-f]{5,}$", RegexOption.IGNORE_CASE)
    private val SHORT_TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

    /**
     * Extracts a lowercase hex Gist ID from a full gist.github.com URL, `.git` URL, or bare ID.
     * Returns an empty string if unrecognized.
     */
    fun parseGistRef(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""
        val urlMatch = GIST_URL_RE.find(cleaned)
        if (urlMatch != null) return urlMatch.groupValues[1].lowercase(Locale.ROOT)
        val noGit = cleaned.removeSuffix(".git")
        if (BARE_ID_RE.matches(noGit)) return noGit.lowercase(Locale.ROOT)
        return ""
    }

    fun utf8ByteLength(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    fun isOverLimit(text: String): Boolean = utf8ByteLength(text) > GIST_MAX_FILE_BYTES

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
        }
    }

    fun formatShortTime(iso: String): String {
        val trimmed = iso.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            Instant.parse(trimmed)
                .atZone(ZoneId.systemDefault())
                .format(SHORT_TIME_FORMATTER)
        }.getOrElse {
            trimmed.replace('T', ' ').take(16)
        }
    }
}
