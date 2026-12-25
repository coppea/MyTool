package cn.coppea.mytool.feature.subs

import ui.feice.mochi.picker.MochiDate
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

enum class SubsStatusTone {
    ERROR,
    WARN,
    NORMAL,
}

data class SubsStatus(
    val text: String,
    val tone: SubsStatusTone,
)

data class SubsNoteUrlMatch(
    val url: String,
    val start: Int,
    val endExclusive: Int,
)

data class SubsNoteContact(
    val label: String,
    val value: String,
)

data class SubsSummary(
    val monthlyExpense: Double,
    val monthlyIncome: Double,
    val monthlyNet: Double,
    val yearlyExpense: Double,
    val yearlyIncome: Double,
    val yearlyNet: Double,
    val thisMonthExpense: Double,
    val thisMonthIncome: Double,
)

object SubsCalculator {
    const val DEFAULT_LEAD_DAYS = 7

    val PALETTE: List<String> = listOf(
        "#e67700",
        "#248a3d",
        "#007aff",
        "#af52de",
        "#0d9488",
        "#d6336c",
        "#5856d6",
        "#636366",
    )

    private val DAY_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private val COLOR_RE = Regex("^#[0-9a-f]{6}$", RegexOption.IGNORE_CASE)
    private val CTRL_RE = Regex("[\\x00-\\x1f\\x7f]")
    private val NOTE_CTRL_RE = Regex("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f]")
    private val URL_RE = Regex("https?://[^\\s\\u3000<>\"'\\])]+", RegexOption.IGNORE_CASE)
    private val WECHAT_RE = Regex("(?:微信号|微信|vx|wechat)\\s*[:：\\s]\\s*([^\\s]+)", RegexOption.IGNORE_CASE)
    private val XIANYU_RE = Regex("闲鱼\\s*[:：\\s]\\s*([^\\r\\n]+)")
    private val TG_HANDLE_RE = Regex("(?:^|[\\s:：])(@[A-Za-z0-9_]{3,})")
    private val QQ_RE = Regex("(?:QQ号|QQ)\\s*[:：\\s]\\s*([0-9]{5,12})", RegexOption.IGNORE_CASE)
    private val TRAILING_URL_PUNCT = setOf(',', '.', ';', '，', '。', '；')
    private val YMD_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun parseYmd(raw: String?): LocalDate? {
        val s = raw?.trim().orEmpty()
        val match = DAY_RE.matchEntire(s) ?: return null
        val y = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        val d = match.groupValues[3].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, m, d) }.getOrNull()
    }

    fun formatYmd(date: LocalDate): String = date.format(YMD_FORMATTER)

    fun toMochiDate(date: LocalDate): MochiDate = MochiDate(date.year, date.monthValue, date.dayOfMonth)

    fun fromMochiDate(date: MochiDate): LocalDate = LocalDate.of(date.year, date.month, date.day)

    fun dateHint(ymd: String, today: LocalDate = LocalDate.now()): String {
        val target = parseYmd(ymd) ?: return ""
        val diff = ChronoUnit.DAYS.between(today, target)
        return when {
            diff == 0L -> "今天"
            diff > 0L -> "还有 $diff 天"
            else -> "已过 ${-diff} 天"
        }
    }

    fun addPeriods(anchor: LocalDate, k: Int, every: Int, unit: String): LocalDate {
        val step = every.coerceAtLeast(1).toLong()
        val count = k.coerceAtLeast(0).toLong()
        val total = step * count
        return when (SubsUnit.fromWire(unit)) {
            SubsUnit.DAY -> anchor.plusDays(total)
            SubsUnit.WEEK -> anchor.plusWeeks(total)
            SubsUnit.MONTH -> anchor.plusMonths(total)
            SubsUnit.YEAR -> anchor.plusYears(total)
        }
    }

    fun periodDays(item: SubsItem): Double {
        val step = item.every.coerceAtLeast(1)
        return step * SubsUnit.fromWire(item.unit).approxDays
    }

    fun amortDays(item: SubsItem): Long? {
        if (!item.once) return null
        val start = parseYmd(item.startAt) ?: return null
        val end = parseYmd(item.nextAt) ?: return null
        val diff = ChronoUnit.DAYS.between(start, end)
        return if (diff > 0L) diff else null
    }

    fun occurrencesIn(item: SubsItem, from: LocalDate, to: LocalDate): Int {
        if (to.isBefore(from)) return 0
        val anchor = parseYmd(item.nextAt) ?: return 0
        if (item.once) {
            return if (!anchor.isBefore(from) && !anchor.isAfter(to)) 1 else 0
        }
        val every = item.every.coerceAtLeast(1)
        val unit = item.unit
        var k0 = 0
        if (anchor.isBefore(from)) {
            val approx = periodDays(item)
            if (approx > 0.0) {
                val daysBehind = ChronoUnit.DAYS.between(anchor, from).toDouble()
                k0 = (floor(daysBehind / approx).toInt() - 3).coerceAtLeast(0)
            }
        }
        var count = 0
        for (k in k0 until k0 + 400) {
            val day = addPeriods(anchor, k, every, unit)
            if (day.isAfter(to)) break
            if (!day.isBefore(from)) count += 1
        }
        return count
    }

    fun autoAdvanceTo(item: SubsItem, today: LocalDate = LocalDate.now()): LocalDate? {
        if (!item.autoRenew || item.once) return null
        val anchor = parseYmd(item.nextAt) ?: return null
        if (!anchor.isBefore(today)) return null
        val every = item.every.coerceAtLeast(1)
        for (k in 1..500) {
            val next = addPeriods(anchor, k, every, item.unit)
            if (!next.isBefore(today)) return next
        }
        return null
    }

    fun nextEventDate(item: SubsItem, today: LocalDate = LocalDate.now()): LocalDate? {
        if (item.once) {
            val start = parseYmd(item.startAt)
            if (start != null && !start.isBefore(today)) return start
        }
        return parseYmd(item.nextAt)
    }

    fun monthlyAmount(item: SubsItem): Double {
        if (item.price < 0.0 || !item.price.isFinite()) return 0.0
        val daily = if (item.once) {
            val days = amortDays(item) ?: return 0.0
            item.price / days.toDouble()
        } else {
            val days = periodDays(item)
            if (days <= 0.0) return 0.0
            item.price / days
        }
        return round2(daily * 30.4375)
    }

    fun summarize(items: List<SubsItem>, today: LocalDate = LocalDate.now()): SubsSummary {
        var mExp = 0.0
        var mInc = 0.0
        var tmExp = 0.0
        var tmInc = 0.0
        val monthStart = today.withDayOfMonth(1)
        val monthEnd = today.withDayOfMonth(today.lengthOfMonth())

        for (item in items) {
            val m = monthlyAmount(item)
            val occ = occurrencesIn(item, monthStart, monthEnd)
            val cash = round2(item.price * occ)
            if (SubsDirection.fromWire(item.direction) == SubsDirection.INCOME) {
                mInc += m
                tmInc += cash
            } else {
                mExp += m
                tmExp += cash
            }
        }

        val monthlyExpense = round2(mExp)
        val monthlyIncome = round2(mInc)
        val monthlyNet = round2(monthlyExpense - monthlyIncome)
        val yearlyExpense = round2(monthlyExpense * 12.0)
        val yearlyIncome = round2(monthlyIncome * 12.0)
        val yearlyNet = round2(yearlyExpense - yearlyIncome)

        return SubsSummary(
            monthlyExpense = monthlyExpense,
            monthlyIncome = monthlyIncome,
            monthlyNet = monthlyNet,
            yearlyExpense = yearlyExpense,
            yearlyIncome = yearlyIncome,
            yearlyNet = yearlyNet,
            thisMonthExpense = round2(tmExp),
            thisMonthIncome = round2(tmInc),
        )
    }

    fun statusOf(
        item: SubsItem,
        today: LocalDate = LocalDate.now(),
        leadDays: Int = DEFAULT_LEAD_DAYS,
    ): SubsStatus {
        val next = parseYmd(item.nextAt) ?: return SubsStatus("日期无效", SubsStatusTone.ERROR)
        val d = ChronoUnit.DAYS.between(today, next)
        val baseTone = when {
            d < 0L -> SubsStatusTone.ERROR
            d <= leadDays -> SubsStatusTone.WARN
            else -> SubsStatusTone.NORMAL
        }

        if (item.once) {
            val start = parseYmd(item.startAt)
            if (start != null && start.isAfter(today)) {
                val ds = ChronoUnit.DAYS.between(today, start)
                val tone = if (ds <= leadDays) SubsStatusTone.WARN else SubsStatusTone.NORMAL
                return SubsStatus("$ds 天后开始", tone)
            }
            if (start != null && start.isEqual(today)) {
                return SubsStatus("今天开始", SubsStatusTone.WARN)
            }
            return when {
                d < 0L && -d > leadDays -> SubsStatus("已结束 ${-d} 天", SubsStatusTone.NORMAL)
                d < 0L -> SubsStatus("已到期 ${-d} 天", baseTone)
                d == 0L -> SubsStatus("今天到期", baseTone)
                else -> SubsStatus("$d 天后到期", baseTone)
            }
        }

        val verb = if (SubsDirection.fromWire(item.direction) == SubsDirection.INCOME) "收款" else "扣费"
        return when {
            d < 0L -> SubsStatus("已过期 ${-d} 天", baseTone)
            d == 0L -> SubsStatus("今天$verb", baseTone)
            else -> SubsStatus("$d 天后$verb", baseTone)
        }
    }

    fun sortForDisplay(items: List<SubsItem>, today: LocalDate = LocalDate.now()): List<SubsItem> =
        items.sortedWith(
            compareBy<SubsItem> { nextEventDate(it, today) == null }
                .thenBy { nextEventDate(it, today) ?: LocalDate.MAX }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )

    fun periodLabel(item: SubsItem): String {
        if (item.once) return "单次"
        val every = item.every.coerceAtLeast(1)
        val unit = SubsUnit.fromWire(item.unit)
        if (every == 1) {
            return when (unit) {
                SubsUnit.DAY -> "每天"
                SubsUnit.WEEK -> "每周"
                SubsUnit.MONTH -> "每月"
                SubsUnit.YEAR -> "每年"
            }
        }
        return "每 $every ${unit.label}"
    }

    fun fmtMoney(amount: Double): String {
        val safe = if (amount.isFinite()) amount else 0.0
        return String.format(Locale.US, "¥%.2f", safe)
    }

    fun amountText(item: SubsItem): String {
        if (item.price == 0.0) return "免费"
        val sign = if (SubsDirection.fromWire(item.direction) == SubsDirection.INCOME) "+" else "-"
        return "$sign${fmtMoney(item.price)}"
    }

    fun unitIndexForEditor(existingUnit: String?): Int {
        if (existingUnit == null) {
            return SubsUnit.entries.indexOf(SubsUnit.YEAR)
        }
        return SubsUnit.entries.indexOf(SubsUnit.fromWire(existingUnit)).coerceAtLeast(0)
    }

    fun findUrlMatches(note: String): List<SubsNoteUrlMatch> {
        val out = mutableListOf<SubsNoteUrlMatch>()
        for (match in URL_RE.findAll(note)) {
            val start = match.range.first
            var endExclusive = match.range.last + 1
            while (endExclusive > start && note[endExclusive - 1] in TRAILING_URL_PUNCT) {
                endExclusive -= 1
            }
            if (endExclusive > start) {
                val url = note.substring(start, endExclusive)
                if (url.isNotBlank()) {
                    out.add(SubsNoteUrlMatch(url = url, start = start, endExclusive = endExclusive))
                }
            }
        }
        return out
    }

    fun extractUrls(note: String): List<String> =
        findUrlMatches(note).map { it.url }.distinct()

    fun extractContacts(note: String): List<SubsNoteContact> {
        val out = mutableListOf<SubsNoteContact>()
        val patterns = listOf(
            "微信" to WECHAT_RE,
            "闲鱼" to XIANYU_RE,
            "TG" to TG_HANDLE_RE,
            "QQ" to QQ_RE,
        )
        for (line in note.lineSequence()) {
            val trimmedLine = line.trim()
            if (trimmedLine.isEmpty()) continue
            for ((label, regex) in patterns) {
                for (match in regex.findAll(trimmedLine)) {
                    val value = match.groupValues[1].trim()
                    if (
                        value.isNotEmpty() &&
                        !value.startsWith("http://", ignoreCase = true) &&
                        !value.startsWith("https://", ignoreCase = true)
                    ) {
                        out.add(SubsNoteContact(label = label, value = value))
                    }
                }
            }
        }
        return out.distinctBy { it.value }
    }

    fun resolveColorHex(item: SubsItem): String {
        val custom = item.color.trim().lowercase(Locale.ROOT)
        if (COLOR_RE.matches(custom)) return custom
        val idx = abs(item.id.hashCode()) % PALETTE.size
        return PALETTE[idx]
    }

    fun normalizeForSave(item: SubsItem): Result<SubsItem> {
        val id = item.id.trim()
        if (id.isEmpty() || id.length > 64) {
            return Result.failure(IllegalArgumentException("条目标识不合法"))
        }
        val name = item.name.trim()
        if (name.isEmpty() || name.length > 40) {
            return Result.failure(IllegalArgumentException("名称需为 1–40 个字符"))
        }
        if (!item.price.isFinite() || item.price < 0.0 || item.price > 1e7) {
            return Result.failure(IllegalArgumentException("金额需在 0–10000000 之间"))
        }
        val nextAt = parseYmd(item.nextAt)
            ?: return Result.failure(IllegalArgumentException("请选择有效的下次日期"))

        val every = if (item.once) 1 else item.every
        if (!item.once && every !in 1..3650) {
            return Result.failure(IllegalArgumentException("周期数量需为 1–3650 的整数"))
        }

        val startAt: String
        val rateFrom: String
        val rateUntil: String
        val nextPrice: Double?
        val autoRenew: Boolean

        if (item.once) {
            val rawStart = item.startAt.trim()
            if (rawStart.isNotEmpty()) {
                val parsedStart = parseYmd(rawStart)
                    ?: return Result.failure(IllegalArgumentException("开始日期格式不正确"))
                if (!parsedStart.isBefore(nextAt)) {
                    return Result.failure(IllegalArgumentException("开始日期必须早于到期日期"))
                }
                startAt = formatYmd(parsedStart)
            } else {
                startAt = ""
            }
            rateFrom = ""
            rateUntil = ""
            nextPrice = null
            autoRenew = false
        } else {
            startAt = ""
            val rfRaw = item.rateFrom.trim()
            val ruRaw = item.rateUntil.trim()
            val rfDate = if (rfRaw.isNotEmpty()) {
                parseYmd(rfRaw) ?: return Result.failure(IllegalArgumentException("费率起算日格式不正确"))
            } else {
                null
            }
            val ruDate = if (ruRaw.isNotEmpty()) {
                parseYmd(ruRaw) ?: return Result.failure(IllegalArgumentException("费率到期日格式不正确"))
            } else {
                null
            }
            if (rfDate != null && ruDate != null && rfDate.isAfter(ruDate)) {
                return Result.failure(IllegalArgumentException("费率起算日不能晚于到期日"))
            }
            rateFrom = rfDate?.let(::formatYmd).orEmpty()
            rateUntil = ruDate?.let(::formatYmd).orEmpty()
            nextPrice = if (item.nextPrice != null) {
                if (rateUntil.isEmpty()) {
                    return Result.failure(IllegalArgumentException("填写下期金额前需先选择调价日期"))
                }
                if (!item.nextPrice.isFinite() || item.nextPrice <= 0.0 || item.nextPrice > 1e7) {
                    return Result.failure(IllegalArgumentException("下期金额需大于 0"))
                }
                round2(item.nextPrice)
            } else {
                null
            }
            autoRenew = item.autoRenew
        }

        val note = item.note.trim()
        if (note.length > 200 || NOTE_CTRL_RE.containsMatchIn(note)) {
            return Result.failure(IllegalArgumentException("备注最多 200 字且不能含控制字符"))
        }

        val avatar = item.avatar.replace(Regex("[\\r\\n\\t]"), " ").trim()
        if (CTRL_RE.containsMatchIn(avatar)) {
            return Result.failure(IllegalArgumentException("图标文字不能包含控制字符"))
        }
        if (avatar.isNotEmpty()) {
            val lines = avatar.split('/')
            if (lines.size > 2 || lines.any { it.length > 6 } || lines.all { it.isBlank() }) {
                return Result.failure(IllegalArgumentException("图标文字最多 2 行、每行最多 6 字（用 / 分行）"))
            }
        }

        val color = item.color.trim().lowercase(Locale.ROOT)
        if (color.isNotEmpty() && !COLOR_RE.matches(color)) {
            return Result.failure(IllegalArgumentException("主题色格式须为 #rrggbb"))
        }

        val icon = item.icon.trim().lowercase(Locale.ROOT)
        if (icon.isNotEmpty() && !SubsIcons.ICON_RE.matches(icon)) {
            return Result.failure(IllegalArgumentException("图标标识格式不合法"))
        }
        return Result.success(
            item.copy(
                id = id,
                name = name,
                kind = SubsKind.fromWire(item.kind).wire,
                direction = SubsDirection.fromWire(item.direction).wire,
                price = round2(item.price),
                every = every,
                unit = SubsUnit.fromWire(item.unit).wire,
                once = item.once,
                startAt = startAt,
                nextAt = formatYmd(nextAt),
                note = note,
                avatar = avatar,
                color = color,
                rateFrom = rateFrom,
                rateUntil = rateUntil,
                nextPrice = nextPrice,
                autoRenew = autoRenew,
                icon = icon,
            ),
        )
    }

    fun round2(value: Double): Double = (value * 100.0).roundToLong() / 100.0
}
