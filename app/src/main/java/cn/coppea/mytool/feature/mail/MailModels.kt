package cn.coppea.mytool.feature.mail

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class MailConfig(
    val base: String = "",
    val apiToken: String = "",
) {
    val normalizedBase: String
        get() = BaseUrl.normalize(base)

    val isReady: Boolean
        get() = normalizedBase.isNotBlank() && apiToken.isNotBlank()
}

@Serializable
data class MailItem(
    val id: String = "",
    val to: String = "",
    val subject: String = "",
    val note: String = "",
    val createdAt: Long = 0L,
    val sameOffice: Boolean = false,
    val activeAt: Long = 0L,
    val status: String = "waiting",
    val opened: Boolean = false,
    val openCount: Int = 0,
    val firstOpenAt: Long = 0L,
    val lastOpenAt: Long = 0L,
    val firstGeo: String = "",
    val firstIsp: String = "",
    val firstIp: String = "",
    val firstUa: String = "",
    val firstSignalType: String = "",
    val firstSignalLabel: String = "",
    val selfCount: Int = 0,
    val botCount: Int = 0,
    val cooldownCount: Int = 0,
    val url: String = "",
    val html: String = "",
)

@Serializable
data class MailListResponse(
    val items: List<MailItem> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class MailCreateRequest(
    val to: String,
    val subject: String = "",
    val note: String = "",
    val sameOffice: Boolean = false,
)

@Serializable
data class MailCreateResponse(
    val id: String = "",
    val to: String = "",
    val subject: String = "",
    val note: String = "",
    val sameOffice: Boolean = false,
    val activeAt: Long = 0L,
    val cooldownSec: Int = 0,
    val url: String = "",
    val html: String = "",
    val createdIp: String = "",
)

@Serializable
data class MailDeleteRequest(
    val id: String,
)

@Serializable
data class MailDeleteResponse(
    val deleted: Int = 0,
)

@Serializable
data class MailErrorEnvelope(
    val error: String = "",
)

enum class MailDisplayState {
    OPENED,
    COOLDOWN,
    WAITING,
}

data class MailUiState(
    val config: MailConfig = MailConfig(),
    val configError: String? = null,
    val items: List<MailItem> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val creating: Boolean = false,
    val listError: String? = null,
    val createdArtifacts: Map<String, MailCreateResponse> = emptyMap(),
)

class MailApiException(
    message: String,
    val code: String = "",
    val status: Int = 0,
) : RuntimeException(message)

object MailValidator {
    private val RECIPIENT_SEP = Regex("[\\s,;，；、|]")
    private val RECIPIENT_SHAPE = Regex("^[^\\s@,;，；、|]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val SHORT_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.getDefault())
    private val FULL_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault())

    /**
     * Validates a single recipient email address (matching EO-MailTracker V2 rules).
     * Returns null when valid, otherwise a user-facing error message.
     */
    fun recipientError(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return "先填收件人邮箱"
        if (RECIPIENT_SEP.containsMatchIn(value)) return "一次只能填一个收件人邮箱"
        if (!RECIPIENT_SHAPE.matches(value)) return "收件人邮箱格式不对"
        return null
    }

    fun resolveState(item: MailItem): MailDisplayState = when {
        item.opened || item.status == "opened" -> MailDisplayState.OPENED
        item.status == "cooldown" -> MailDisplayState.COOLDOWN
        else -> MailDisplayState.WAITING
    }

    fun pillLabel(item: MailItem): String = when (resolveState(item)) {
        MailDisplayState.OPENED -> if (item.openCount > 1) "已打开 · ${item.openCount}次" else "已打开"
        MailDisplayState.COOLDOWN -> "冷静期"
        MailDisplayState.WAITING -> "等待中"
    }

    fun subtitleFor(item: MailItem): String {
        val parts = mutableListOf<String>()
        val label = when {
            item.subject.isNotBlank() -> item.subject.trim()
            item.note.isNotBlank() -> item.note.trim()
            else -> ""
        }
        if (label.isNotEmpty()) {
            parts.add(label)
        }
        when (resolveState(item)) {
            MailDisplayState.OPENED -> {
                val ts = if (item.firstOpenAt > 0L) item.firstOpenAt else item.lastOpenAt
                if (ts > 0L) parts.add(formatTime(ts))
            }
            MailDisplayState.COOLDOWN -> {
                if (item.activeAt > 0L) parts.add("生效 ${formatTime(item.activeAt)}")
            }
            MailDisplayState.WAITING -> {
                if (item.botCount > 0) parts.add("已过滤 ${item.botCount} 次扫描")
                else if (item.createdAt > 0L) parts.add(formatTime(item.createdAt))
            }
        }
        return parts.joinToString(" · ")
    }

    fun formatTime(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (epochMs <= 0L) return "—"
        val target = Instant.ofEpochMilli(epochMs).atZone(zoneId)
        val currentYear = ZonedDateTime.now(zoneId).year
        return if (target.year == currentYear) target.format(SHORT_FMT) else target.format(FULL_FMT)
    }
}
