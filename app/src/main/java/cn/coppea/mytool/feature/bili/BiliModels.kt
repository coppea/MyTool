package cn.coppea.mytool.feature.bili

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.net.URLEncoder
import java.nio.CharBuffer
import kotlin.math.max
import kotlin.math.min

object BiliTaskState {
    const val PENDING = "pending"
    const val RUNNING = "running"
    const val SUMMARY_READY = "summary_ready"
    const val FAILED = "failed"
    const val MISSING = "missing"
}

data class BiliConfig(
    val base: String = "",
    val apiToken: String = "",
) {
    val normalizedBase: String get() = BaseUrl.normalize(base)
    val isReady: Boolean get() = normalizedBase.isNotEmpty() && apiToken.isNotBlank()
}

data class BiliRef(
    val bv: String = "",
    val p: Int = 1,
    val shortUrl: String = "",
) {
    val isShort: Boolean get() = shortUrl.isNotEmpty()
    val key: String get() = if (isShort) shortUrl else BiliRefs.labelOf(bv, p)
}

@Serializable
data class BiliTask(
    val bv: String,
    val p: Int = 1,
    val title: String = "",
    val uploader: String = "",
    val at: Long = 0L,
    val state: String = BiliTaskState.PENDING,
    val stage: String = "",
    val imaOk: Boolean? = null,
    val error: String = "",
    val duration: Int = 0,
) {
    val key: String get() = BiliRefs.taskKey(bv, p)
}

@Serializable
data class BiliSummaryResult(
    val bv: String,
    val p: Int = 1,
    val title: String = "",
    val summary: String = "",
    val warning: String = "",
    val chars: Int = 0,
    val summaryChars: Int = 0,
    val cached: Boolean = false,
    val subtitleStatus: String = "",
    val source: String = "",
    val subtitleAi: Boolean? = null,
    val parts: Int = 1,
    val imaOk: Boolean? = null,
    val imaMsg: String = "",
    val truncated: Boolean = false,
    val totalChars: Int = 0,
    val coveredChars: Int = 0,
    val coveredSec: Int = 0,
    val inputLimit: Int = 0,
    val stale: Boolean = false,
    val outputTruncated: Boolean = false,
    val uploader: String = "",
    val duration: Int = 0,
    val pubdate: Long = 0L,
    val model: String = "",
    val at: Long = 0L,
)

data class BiliSubmitOutcome(
    val accepted: Boolean,
    val running: Boolean,
    val duplicate: Boolean = false,
    val stage: String = "",
    val result: BiliSummaryResult? = null,
    val bv: String = "",
    val p: Int = 1,
)

data class BiliStatusItem(
    val bv: String,
    val p: Int = 1,
    val state: String,
    val stage: String = "",
    val title: String = "",
    val imaOk: Boolean? = null,
    val error: String = "",
)

data class BiliStatusResponse(
    val items: List<BiliStatusItem>,
    val sessdataConfigured: Boolean? = null,
    val sessdataExpired: Boolean = false,
)

data class BiliLoginCheck(
    val ok: Boolean,
    val configured: Boolean = true,
    val expired: Boolean = false,
    val name: String = "",
    val reason: String = "",
)

object BiliRefs {
    const val MISSING_GRACE_MS = 2 * 60 * 1000L
    const val FOREGROUND_SYNC_GAP_MS = 60 * 1000L
    const val MAX_TASKS = 100
    const val MAX_CACHED_RESULTS = 10
    private const val MAX_SCAN_CHARS = 65_536
    private const val MAX_TOKEN_TAIL_CHARS = 256
    private const val MAX_EXTRACTED_REFS = 100

    private const val SHORT_HOST_PATTERN = "(?:b23\\.tv|bili2233\\.cn)"
    private val BV_RE = Regex("(BV[0-9A-Za-z]{10})")
    private val P_QUERY_RE = Regex("[?&#]p=(\\d{1,9})")
    private val P_AT_RE = Regex("@(\\d{1,9})\\s*$")
    private val SHORT_RE = Regex("https?://$SHORT_HOST_PATTERN/[A-Za-z0-9]+", RegexOption.IGNORE_CASE)
    private val TOKEN_SCAN_RE = Regex(
        "BV[0-9A-Za-z]{10}|https?://$SHORT_HOST_PATTERN/[A-Za-z0-9]+",
        RegexOption.IGNORE_CASE,
    )
    private val TOKEN_DELIM_RE = Regex("[\\s,，、;；]+")
    private val STAGE_PART_RE = Regex("^(.*?)\\s*第\\s*(\\d+)\\s*/\\s*(\\d+)\\s*片$")
    private val TUPLE_JSON = Json { ignoreUnknownKeys = true; isLenient = true }

    fun refOf(input: String): BiliRef {
        val m = BV_RE.find(input) ?: return BiliRef()
        val pm = P_QUERY_RE.find(input) ?: P_AT_RE.find(input)
        val p = pm?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 1000) ?: 1
        return BiliRef(bv = m.groupValues[1], p = p)
    }

    fun labelOf(bv: String, p: Int = 1): String = if (p > 1) "$bv@$p" else bv

    fun taskKey(bv: String, p: Int = 1): String = "$bv@${max(1, p)}"

    fun refsOf(input: String): List<BiliRef> {
        val scanText = if (input.length > MAX_SCAN_CHARS) input.substring(0, MAX_SCAN_CHARS) else input
        val out = ArrayList<BiliRef>()
        val seen = HashSet<String>()
        var delimEnd = -1
        var chunkHasParam = false
        for (match in TOKEN_SCAN_RE.findAll(scanText)) {
            if (out.size >= MAX_EXTRACTED_REFS) break
            val token = match.value
            if (token.startsWith("http", ignoreCase = true)) {
                if (seen.add(token)) {
                    out.add(BiliRef(shortUrl = token))
                }
                continue
            }
            if (!token.startsWith("BV")) continue
            val afterBv = match.range.last + 1
            if (match.range.first >= delimEnd) {
                delimEnd = TOKEN_DELIM_RE.find(scanText, afterBv)?.range?.first ?: scanText.length
                chunkHasParam = false
                for (i in afterBv until delimEnd) {
                    val ch = scanText[i]
                    if (ch == '?' || ch == '&' || ch == '#' || ch == '@') {
                        chunkHasParam = true
                        break
                    }
                }
            }
            val p = if (chunkHasParam && afterBv < delimEnd) {
                val tailEnd = min(delimEnd, afterBv + MAX_TOKEN_TAIL_CHARS)
                val tail = CharBuffer.wrap(scanText, afterBv, tailEnd)
                val pm = P_QUERY_RE.find(tail) ?: if (tailEnd == delimEnd) P_AT_RE.find(tail) else null
                pm?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 1000) ?: 1
            } else {
                1
            }
            val ref = BiliRef(bv = token, p = p)
            val key = labelOf(ref.bv, ref.p)
            if (seen.add(key)) {
                out.add(ref)
            }
        }
        return out
    }

    fun looksBili(input: String): Boolean {
        val scanText: CharSequence = if (input.length > MAX_SCAN_CHARS) {
            CharBuffer.wrap(input, 0, MAX_SCAN_CHARS)
        } else {
            input
        }
        return BV_RE.containsMatchIn(scanText) || SHORT_RE.containsMatchIn(scanText)
    }

    fun extractFirstShortUrl(input: String): String? = SHORT_RE.find(input)?.value

    fun videoUrl(bv: String, p: Int = 1, timeSec: Int? = null): String {
        val encodedBv = URLEncoder.encode(bv, Charsets.UTF_8.name())
        val base = "https://www.bilibili.com/video/$encodedBv/"
        val params = ArrayList<String>(2)
        if (p > 1) params.add("p=$p")
        if (timeSec != null) params.add("t=${max(0, timeSec)}")
        return if (params.isEmpty()) base else "$base?${params.joinToString("&")}"
    }

    fun parseTimestampSec(label: String): Int {
        var acc = 0
        for (part in label.trim().split(':')) {
            acc = acc * 60 + (part.toIntOrNull() ?: 0)
        }
        return max(0, acc)
    }

    fun formatDuration(seconds: Int): String {
        val total = max(0, seconds)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) {
            "%d:%02d:%02d".format(h, m, s)
        } else {
            "%d:%02d".format(m, s)
        }
    }

    fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return ""
        val diffSec = max(0L, (nowMs - timestampMs) / 1000L)
        return when {
            diffSec < 120L -> "刚刚"
            diffSec < 3600L -> "${diffSec / 60L} 分钟前"
            diffSec < 86400L -> "${diffSec / 3600L} 小时前"
            else -> "${diffSec / 86400L} 天前"
        }
    }

    fun taskSubtitle(task: BiliTask, nowMs: Long = System.currentTimeMillis()): String {
        val parts = ArrayList<String>(4)
        val uploader = task.uploader.trim()
        if (uploader.isNotEmpty()) parts.add(uploader)
        if (task.p > 1) parts.add("P${task.p}")
        if (task.duration > 0) parts.add(formatDuration(task.duration))
        val rel = formatRelativeTime(task.at, nowMs)
        if (rel.isNotEmpty()) parts.add(rel)
        return parts.joinToString("\u00a0· ")
    }

    fun shortStage(stage: String): String {
        val cleaned = stage.split(" · ").first().replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return ""
        val partMatch = STAGE_PART_RE.matchEntire(cleaned)
        if (partMatch != null) {
            val prefix = partMatch.groupValues[1].trim()
            val cur = partMatch.groupValues[2]
            val total = partMatch.groupValues[3]
            return if (prefix.isNotEmpty()) "$prefix $cur/$total" else "$cur/$total"
        }
        return if (cleaned.length > 7) "${cleaned.take(7)}…" else cleaned
    }

    fun stateLabel(task: BiliTask): String = when (task.state) {
        BiliTaskState.RUNNING -> {
            val st = shortStage(task.stage)
            if (st.isNotEmpty()) st else "处理中"
        }
        BiliTaskState.SUMMARY_READY -> when (task.imaOk) {
            true -> "已归档"
            false -> "归档失败"
            null -> "已完成"
        }
        BiliTaskState.PENDING -> "等待中"
        BiliTaskState.FAILED -> "失败"
        else -> "未确认"
    }

    fun sourceLabel(result: BiliSummaryResult): String = when (result.source) {
        "subtitle" -> when (result.subtitleAi) {
            true -> "B 站 AI 字幕"
            false -> "UP 主字幕"
            null -> "B 站字幕"
        }
        "asr" -> if (result.parts > 1) "语音识别 ${result.parts} 片" else "语音识别"
        else -> when (result.subtitleStatus) {
            "hit" -> "B 站字幕"
            "miss" -> "语音识别"
            else -> ""
        }
    }

    fun metaLine(result: BiliSummaryResult): String {
        val parts = ArrayList<String>(4)
        if (result.uploader.isNotBlank()) parts.add(result.uploader.trim())
        if (result.duration > 0) parts.add(formatDuration(result.duration))
        val src = sourceLabel(result)
        if (src.isNotEmpty()) parts.add(src)
        if (result.imaOk == true) parts.add("已归档 ima")
        return parts.joinToString("\u00a0· ")
    }

    /**
     * EdgeOne sometimes serializes Python `return body, 401` as HTTP 200 `[{"error": "..."}, 401]`.
     */
    fun tupleError(rawBody: String): String? {
        val trimmed = rawBody.trim()
        if (!trimmed.startsWith('[')) return null
        val element = runCatching { TUPLE_JSON.parseToJsonElement(trimmed) }.getOrNull() ?: return null
        val arr = element as? JsonArray ?: return null
        if (arr.size != 2) return null
        val code = (arr[1] as? JsonPrimitive)?.doubleOrNull ?: return null
        if (code < 400.0) return null
        val bodyObj = arr[0] as? JsonObject
        val msg = (bodyObj?.get("error") as? JsonPrimitive)?.takeIf { it.isString }?.content
        return msg?.takeIf { it.isNotBlank() } ?: "请求失败（HTTP ${code.toInt()}）"
    }
}

sealed interface BiliInlineSpan {
    data class Plain(val text: String) : BiliInlineSpan
    data class Bold(val text: String) : BiliInlineSpan
    data class Code(val text: String) : BiliInlineSpan
    data class Timestamp(val label: String, val seconds: Int) : BiliInlineSpan
}

sealed interface BiliMdBlock {
    data class Heading(
        val level: Int,
        val spans: List<BiliInlineSpan>,
        val trailingTimestamp: BiliInlineSpan.Timestamp? = null,
    ) : BiliMdBlock

    data class BulletItem(val spans: List<BiliInlineSpan>) : BiliMdBlock
    data class Blockquote(val spans: List<BiliInlineSpan>) : BiliMdBlock
    data class CodeBlock(val code: String, val language: String = "") : BiliMdBlock
    data object Divider : BiliMdBlock
    data class Paragraph(val spans: List<BiliInlineSpan>) : BiliMdBlock
}

object BiliMarkdown {
    private val SECTION_H1_RE = Regex("^(概览|内容概览|主要内容|关键判断|核心结论|细节|小结)")
    private val H1_LINE_RE = Regex("^#\\s+(.*)$")
    private val HEADING_RE = Regex("^(#{1,4})\\s+(.*)$")
    private val FENCE_RE = Regex("^```\\s*([A-Za-z0-9_+.-]*)\\s*$")
    private val DIVIDER_RE = Regex("^(?:---+|\\*\\*\\*+|___+)$")
    private val BLOCKQUOTE_RE = Regex("^>\\s*(.*)$")
    private val LIST_ITEM_RE = Regex("^(?:[-*]|\\d+[.、])\\s+(.*)$")
    private val TRAILING_TS_RE = Regex("^(.*?)\\s*\\[(\\d{1,2}:\\d{2}(?::\\d{2})?)\\]\\s*$")
    private val INLINE_TOKEN_RE = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\[(\\d{1,2}:\\d{2}(?::\\d{2})?)\\]")

    fun stripTitleEcho(markdown: String, title: String): Pair<String, Int> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return markdown to 1
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n').toMutableList()
        val firstIdx = lines.indexOfFirst { it.isNotBlank() }
        if (firstIdx < 0) return markdown to 1
        val h1Match = H1_LINE_RE.matchEntire(lines[firstIdx].trim()) ?: return markdown to 1
        val h1Text = h1Match.groupValues[1].trim()
        if (h1Text != cleanTitle && SECTION_H1_RE.containsMatchIn(h1Text)) {
            return markdown to 1
        }
        lines.removeAt(firstIdx)
        return lines.joinToString("\n") to 0
    }

    fun parse(markdown: String, title: String): List<BiliMdBlock> {
        val (src, baseOffset) = stripTitleEcho(markdown, title)
        val blocks = ArrayList<BiliMdBlock>()
        val quoteLines = ArrayList<List<BiliInlineSpan>>()
        val codeLines = ArrayList<String>()
        var inCodeFence = false
        var codeLang = ""

        fun flushQuote() {
            if (quoteLines.isEmpty()) return
            val merged = ArrayList<BiliInlineSpan>()
            quoteLines.forEachIndexed { idx, spans ->
                if (idx > 0) merged.add(BiliInlineSpan.Plain("\n"))
                merged.addAll(spans)
            }
            blocks.add(BiliMdBlock.Blockquote(merged))
            quoteLines.clear()
        }

        fun flushCode() {
            if (codeLines.isEmpty()) {
                codeLang = ""
                return
            }
            blocks.add(BiliMdBlock.CodeBlock(code = codeLines.joinToString("\n"), language = codeLang))
            codeLines.clear()
            codeLang = ""
        }

        for (rawLine in src.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if (inCodeFence) {
                if (FENCE_RE.matches(rawLine.trim())) {
                    inCodeFence = false
                    flushCode()
                } else {
                    codeLines.add(rawLine.trimEnd())
                }
                continue
            }

            val line = rawLine.trim()
            if (line.isEmpty()) {
                flushQuote()
                continue
            }

            val fenceMatch = FENCE_RE.matchEntire(line)
            if (fenceMatch != null) {
                flushQuote()
                inCodeFence = true
                codeLang = fenceMatch.groupValues[1]
                continue
            }

            val quoteMatch = BLOCKQUOTE_RE.matchEntire(line)
            if (quoteMatch != null) {
                val quoteBody = quoteMatch.groupValues[1].trim()
                if (quoteBody.isNotEmpty()) {
                    quoteLines.add(parseInline(quoteBody))
                } else {
                    flushQuote()
                }
                continue
            }

            flushQuote()

            val headingMatch = HEADING_RE.matchEntire(line)
            if (headingMatch != null) {
                val level = min(max(headingMatch.groupValues[1].length + baseOffset, 2), 5)
                val body = headingMatch.groupValues[2].trim()
                val trailingMatch = TRAILING_TS_RE.matchEntire(body)
                if (trailingMatch != null && trailingMatch.groupValues[1].isNotBlank()) {
                    val tsLabel = trailingMatch.groupValues[2]
                    val ts = BiliInlineSpan.Timestamp(tsLabel, BiliRefs.parseTimestampSec(tsLabel))
                    blocks.add(
                        BiliMdBlock.Heading(
                            level = level,
                            spans = parseInline(trailingMatch.groupValues[1].trim()),
                            trailingTimestamp = ts,
                        ),
                    )
                } else {
                    blocks.add(BiliMdBlock.Heading(level = level, spans = parseInline(body)))
                }
                continue
            }
            if (DIVIDER_RE.matches(line)) {
                blocks.add(BiliMdBlock.Divider)
                continue
            }
            val listMatch = LIST_ITEM_RE.matchEntire(line)
            if (listMatch != null) {
                blocks.add(BiliMdBlock.BulletItem(parseInline(listMatch.groupValues[1].trim())))
                continue
            }
            blocks.add(BiliMdBlock.Paragraph(parseInline(line)))
        }
        flushQuote()
        if (inCodeFence) {
            flushCode()
        }
        return blocks
    }

    fun parseInline(text: String): List<BiliInlineSpan> {
        val out = ArrayList<BiliInlineSpan>()
        var cursor = 0
        for (match in INLINE_TOKEN_RE.findAll(text)) {
            if (match.range.first > cursor) {
                out.add(BiliInlineSpan.Plain(text.substring(cursor, match.range.first)))
            }
            val boldText = match.groups[1]?.value
            val codeText = match.groups[2]?.value
            val tsText = match.groups[3]?.value
            when {
                boldText != null -> out.add(BiliInlineSpan.Bold(boldText))
                codeText != null -> out.add(BiliInlineSpan.Code(codeText))
                tsText != null -> out.add(
                    BiliInlineSpan.Timestamp(tsText, BiliRefs.parseTimestampSec(tsText)),
                )
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            out.add(BiliInlineSpan.Plain(text.substring(cursor)))
        }
        return out
    }
}
