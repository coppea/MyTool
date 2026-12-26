package cn.coppea.mytool.feature.ghpic

import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class GhpicCopyFormat(
    val wire: String,
    val label: String,
) {
    URL("url", "直链"),
    MARKDOWN("markdown", "Markdown"),
    ;

    fun format(url: String): String = when (this) {
        URL -> url
        MARKDOWN -> "![]($url)"
    }

    fun formatAll(urls: List<String>): String =
        urls.filter { it.isNotBlank() }.joinToString("\n") { format(it) }

    companion object {
        fun fromWire(raw: String?): GhpicCopyFormat =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: URL
    }
}

data class GhpicConfig(
    val token: String = "",
    val owner: String = "",
    val repo: String = "",
    val branch: String = DEFAULT_BRANCH,
    val dir: String = DEFAULT_DIR,
    val urlTpl: String = DEFAULT_URL_TEMPLATE,
) {
    val isReady: Boolean
        get() = token.isNotBlank() && owner.isNotBlank() && repo.isNotBlank()

    val normalizedDir: String
        get() = GhpicUrls.normalizeDir(dir)

    val effectiveBranch: String
        get() = branch.trim().ifBlank { DEFAULT_BRANCH }

    val effectiveUrlTpl: String
        get() = urlTpl.trim().ifBlank { DEFAULT_URL_TEMPLATE }

    fun urlFor(path: String): String = GhpicUrls.buildUrl(
        tpl = effectiveUrlTpl,
        owner = owner.trim(),
        repo = repo.trim(),
        branch = effectiveBranch,
        path = path,
    )

    companion object {
        const val DEFAULT_URL_TEMPLATE = "https://cdn.jsdelivr.net/gh/{owner}/{repo}@{branch}/{path}"
        const val DEFAULT_BRANCH = "main"
        const val DEFAULT_DIR = "app"
        const val MAX_HISTORY = 200
    }
}

@Serializable
data class GhpicHistoryItem(
    val path: String,
    val name: String,
    val url: String,
    val sha: String = "",
    val size: Long = 0L,
    val uploadedAt: Long = 0L,
)

data class GhpicRemoteImage(
    val name: String,
    val path: String,
    val sha: String,
    val size: Long,
)

data class GhpicUploadResult(
    val name: String,
    val path: String,
    val sha: String,
    val url: String,
    val size: Long,
    val existed: Boolean = false,
)

data class GhpicSyncResult(
    val total: Int,
    val added: Int,
)

data class GhpicPreparedImage(
    val fileName: String,
    val displayLabel: String,
    val bytes: ByteArray,
)

data class GhpicBatchSummary(
    val uploaded: Int,
    val existed: Int,
    val failed: Int,
    val urls: List<String> = emptyList(),
    val lastUrl: String? = urls.lastOrNull(),
    val lastError: String?,
)

data class GhpicBatchDeleteSummary(
    val deletedRemote: Int,
    val removedLocal: Int,
    val failed: Int,
    val lastError: String?,
)

data class GhpicUiState(
    val config: GhpicConfig = GhpicConfig(),
    val configError: String? = null,
    val items: List<GhpicHistoryItem> = emptyList(),
    val historyError: String? = null,
    val compress: Boolean = true,
    val copyFormat: GhpicCopyFormat = GhpicCopyFormat.URL,
    val uploadingLabel: String? = null,
    val batchDeletingLabel: String? = null,
    val deleting: Boolean = false,
    val syncing: Boolean = false,
)

class GhpicApiException(
    message: String,
    val status: Int = 0,
) : RuntimeException(message)

object GhpicUrls {
    private val EXT_REGEX = Regex("\\.([a-z0-9]{1,5})$", RegexOption.IGNORE_CASE)
    private val IMAGE_EXT_REGEX = Regex("\\.(png|jpe?g|webp|gif|svg|avif|bmp)$", RegexOption.IGNORE_CASE)
    private val SAME_YEAR_DATE_FMT = DateTimeFormatter.ofPattern("M月d日", Locale.ROOT)
    private val CROSS_YEAR_DATE_FMT = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.ROOT)

    fun normalizeDir(dir: String): String = dir.trim().trim('/')

    fun validateUrlTemplate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return "加速链接模板需以 http:// 或 https:// 开头"
        }
        if (!trimmed.contains("{path}")) {
            return "加速链接模板需包含 {path} 占位符"
        }
        return null
    }

    fun encodePathSegment(seg: String): String =
        URLEncoder.encode(seg, "UTF-8").replace("+", "%20")

    fun encodePath(path: String): String =
        path.split('/').filter { it.isNotEmpty() }.joinToString("/") { encodePathSegment(it) }

    fun buildUrl(
        tpl: String,
        owner: String,
        repo: String,
        branch: String,
        path: String,
    ): String {
        val template = tpl.trim().ifBlank { GhpicConfig.DEFAULT_URL_TEMPLATE }
        return template
            .replace("{owner}", encodePathSegment(owner))
            .replace("{repo}", encodePathSegment(repo))
            .replace("{branch}", encodePathSegment(branch))
            .replace("{path}", encodePath(path))
    }

    fun isImageFileName(name: String): Boolean = IMAGE_EXT_REGEX.containsMatchIn(name)

    fun hashedFileName(
        bytes: ByteArray,
        extOverride: String? = null,
        originalName: String? = null,
        mimeType: String? = null,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = buildString(10) {
            for (i in 0 until 5) {
                val b = digest[i].toInt() and 0xFF
                append(HEX_CHARS[b ushr 4])
                append(HEX_CHARS[b and 0x0F])
            }
        }
        val ext = resolveExtension(extOverride, originalName, mimeType)
        return "$hex.$ext"
    }

    private fun resolveExtension(
        extOverride: String?,
        originalName: String?,
        mimeType: String?,
    ): String {
        if (!extOverride.isNullOrBlank()) {
            return extOverride.trim().trimStart('.').lowercase(Locale.ROOT)
        }
        if (!originalName.isNullOrBlank()) {
            val match = EXT_REGEX.find(originalName.trim())
            if (match != null) {
                return match.groupValues[1].lowercase(Locale.ROOT)
            }
        }
        return when (mimeType?.trim()?.lowercase(Locale.ROOT)) {
            "image/webp" -> "webp"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/gif" -> "gif"
            "image/png" -> "png"
            "image/avif" -> "avif"
            "image/bmp" -> "bmp"
            "image/svg+xml" -> "svg"
            else -> "png"
        }
    }

    /**
     * Add-only reconciliation with remote repository listing:
     * preserves all local records (even if absent on remote), refreshes sha/size/url
     * on matching paths, appends remote-only images with uploadedAt = 0L, sorts newest
     * first (preserving relative order on ties), and caps at [GhpicConfig.MAX_HISTORY].
     */
    fun mergeHistory(
        local: List<GhpicHistoryItem>,
        remote: List<GhpicRemoteImage>,
        mkUrl: (String) -> String,
    ): Pair<List<GhpicHistoryItem>, Int> {
        val localPaths = local.mapTo(HashSet(local.size)) { it.path }
        val byPath = LinkedHashMap<String, GhpicHistoryItem>(local.size + remote.size)
        for (item in local) {
            byPath[item.path] = item
        }
        for (img in remote) {
            val existing = byPath[img.path]
            byPath[img.path] = if (existing != null) {
                existing.copy(
                    sha = img.sha,
                    size = img.size,
                    url = mkUrl(img.path),
                )
            } else {
                GhpicHistoryItem(
                    path = img.path,
                    name = img.name,
                    url = mkUrl(img.path),
                    sha = img.sha,
                    size = img.size,
                    uploadedAt = 0L,
                )
            }
        }

        val merged = byPath.values
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<GhpicHistoryItem>> { it.value.uploadedAt }
                    .thenBy { it.index },
            )
            .map { it.value }
            .take(GhpicConfig.MAX_HISTORY)

        val added = merged.count { it.path !in localPaths }
        return merged to added
    }

    fun extensionOf(name: String): String =
        EXT_REGEX.find(name.trim())?.groupValues?.get(1)?.uppercase(Locale.ROOT).orEmpty()

    fun isGif(name: String): Boolean = extensionOf(name) == "GIF"

    fun formatUploadDate(
        epochMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (epochMs <= 0L) return ""
        val created = Instant.ofEpochMilli(epochMs).atZone(zoneId)
        val now = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val fmt = if (created.year == now.year) SAME_YEAR_DATE_FMT else CROSS_YEAR_DATE_FMT
        return created.format(fmt)
    }

    fun formatLightboxMeta(
        item: GhpicHistoryItem,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val parts = listOf(
            formatUploadDate(item.uploadedAt, nowMs, zoneId),
            formatBytes(item.size),
            extensionOf(item.name),
        ).filter { it.isNotBlank() }
        return parts.joinToString(" · ").ifBlank { item.name }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
