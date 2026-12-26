package cn.coppea.mytool.feature.gist

import cn.coppea.mytool.feature.subconv.Sub2ClashEngine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

data class MihomoSectionJump(
    val key: String,
    val label: String,
    val lineIndex: Int,
)

data class MihomoProxyItem(
    val lineIndex: Int,
    val commentLineIndex: Int?,
    val comment: String,
    val enabled: Boolean,
    val indent: String,
    val name: String,
    val type: String,
    val server: String,
    val port: Int?,
    val isJsonStyle: Boolean,
    val rawLine: String,
)

data class MihomoAnchorItem(
    val lineIndex: Int,
    val enabled: Boolean,
    val key: String,
    val alias: String,
    val target: String,
    val quoteChar: Char,
    val rawLine: String,
)

data class MihomoGroupItem(
    val lineIndex: Int,
    val enabled: Boolean,
    val indent: String,
    val name: String,
    val modeBadge: String,
    val modeDetail: String,
    val members: List<String>?,
    val isRegional: Boolean,
    val rawLine: String,
)

data class MihomoDocument(
    val proxies: List<MihomoProxyItem>,
    val anchors: List<MihomoAnchorItem>,
    val groups: List<MihomoGroupItem>,
    val proxiesHeaderLine: Int?,
    val proxiesEndLine: Int?,
    val lastAnchorLine: Int?,
    val groupsHeaderLine: Int?,
)

data class MihomoPreflightIssue(
    val message: String,
)

/**
 * Lossless line-range parser and surgical patcher for Mihomo (Clash.Meta) YAML configs.
 *
 * Intentionally avoids full YAML deserialization/serialization so user comments, blank lines,
 * template anchors (`pp/pr/pg/pf`), `proxy-providers`, `rules`, `rule-providers`, `tun`, `dns`,
 * and `sniffer` sections remain byte-for-byte untouched.
 */
object MihomoConfigPatcher {
    private val PROXIES_HEADER_RE = Regex("^proxies:\\s*(?:#.*)?$")
    private val GROUPS_HEADER_RE = Regex("^proxy-groups:\\s*(?:#.*)?$")
    private val TOP_KEY_RE = Regex("^[A-Za-z0-9_-]+:.*$")
    private val FLOW_ITEM_RE = Regex("^(\\s*)(#\\s*)?-\\s*(\\{.*\\})\\s*(#.*)?$")
    private val INDENTED_COMMENT_RE = Regex("^\\s*#\\s*(.*)$")
    private val SCALAR_ANCHOR_RE = Regex(
        "^(#\\s*)?([A-Za-z0-9_-]+):\\s*&([A-Za-z0-9_-]+)\\s+(\"((?:\\\\.|[^\"\\\\])*)\"|'((?:''|[^'])*)'|([^\\s{\\[#]+))\\s*(#.*)?$",
    )
    private val ANCHOR_IDENT_RE = Regex("^[A-Za-z0-9_-]+$")
    private val SECTION_HEADERS: List<Pair<String, Regex>> = listOf(
        "proxies" to Regex("^proxies:\\s*(?:#.*)?$"),
        "groups" to Regex("^proxy-groups:\\s*(?:#.*)?$"),
        "providers" to Regex("^proxy-providers:\\s*(?:#.*)?$"),
        "rules" to Regex("^rules:\\s*(?:#.*)?$"),
        "rule-providers" to Regex("^rule-providers:\\s*(?:#.*)?$"),
        "tun" to Regex("^tun:\\s*(?:#.*)?$"),
        "dns" to Regex("^dns:\\s*(?:#.*)?$"),
        "sniffer" to Regex("^sniffer:\\s*(?:#.*)?$"),
    )
    private val SECTION_LABELS: Map<String, String> = mapOf(
        "proxies" to "proxies",
        "anchors" to "锚点",
        "groups" to "proxy-groups",
        "providers" to "providers",
        "rules" to "rules",
        "rule-providers" to "rule-providers",
        "tun" to "tun",
        "dns" to "dns",
        "sniffer" to "sniffer",
    )
    private val compactJson = Json { encodeDefaults = false }

    private data class SplitText(
        val lines: MutableList<String>,
        val eol: String,
    ) {
        fun join(): String = lines.joinToString(eol)
    }

    private data class FlowFieldSpan(
        val key: String,
        val valueStart: Int,
        val valueEnd: Int,
        val rawValue: String,
        val unquotedValue: String,
        val quoteChar: Char,
    )

    fun isMihomoConfig(content: String): Boolean {
        val lines = splitLines(content).lines
        return lines.any { PROXIES_HEADER_RE.matches(it) || GROUPS_HEADER_RE.matches(it) }
    }

    fun findSectionLines(content: String): List<MihomoSectionJump> {
        val lines = splitLines(content).lines
        val doc = parse(content)
        val found = ArrayList<MihomoSectionJump>()
        val firstAnchorLine = doc.anchors.firstOrNull()?.lineIndex

        for ((idx, line) in lines.withIndex()) {
            if (firstAnchorLine != null && idx == firstAnchorLine) {
                found.add(MihomoSectionJump("anchors", SECTION_LABELS.getValue("anchors"), idx))
            }
            for ((key, regex) in SECTION_HEADERS) {
                if (regex.matches(line)) {
                    found.add(MihomoSectionJump(key, SECTION_LABELS.getValue(key), idx))
                    break
                }
            }
        }
        return found
    }

    fun parse(content: String): MihomoDocument {
        val lines = splitLines(content).lines
        var proxiesHeaderLine: Int? = null
        var proxiesEndLine: Int? = null
        var groupsHeaderLine: Int? = null
        val proxies = ArrayList<MihomoProxyItem>()
        val anchors = ArrayList<MihomoAnchorItem>()
        val groups = ArrayList<MihomoGroupItem>()

        var section = ""
        var pendingComment: String = ""
        var pendingCommentLine: Int? = null
        var inRegionalGroups = false

        for ((idx, line) in lines.withIndex()) {
            val trimmed = line.trim()

            // Top-level scalar anchors can live outside proxies:/proxy-groups: blocks.
            val isTopLevel = line.isNotEmpty() && !line[0].isWhitespace()
            if (isTopLevel) {
                if (PROXIES_HEADER_RE.matches(line)) {
                    if (section == "proxies" && proxiesEndLine == null) proxiesEndLine = idx
                    section = "proxies"
                    proxiesHeaderLine = idx
                    pendingComment = ""
                    pendingCommentLine = null
                    continue
                }
                if (GROUPS_HEADER_RE.matches(line)) {
                    if (section == "proxies" && proxiesEndLine == null) proxiesEndLine = idx
                    section = "groups"
                    groupsHeaderLine = idx
                    inRegionalGroups = false
                    pendingComment = ""
                    pendingCommentLine = null
                    continue
                }
                val anchorMatch = SCALAR_ANCHOR_RE.matchEntire(line)
                if (anchorMatch != null) {
                    if (section == "proxies" && proxiesEndLine == null) proxiesEndLine = idx
                    section = ""
                    val commentPrefix = anchorMatch.groupValues[1]
                    val key = anchorMatch.groupValues[2]
                    val alias = anchorMatch.groupValues[3]
                    val rawQuoted = anchorMatch.groupValues[4]
                    val quoteChar = when {
                        rawQuoted.startsWith('"') -> '"'
                        rawQuoted.startsWith('\'') -> '\''
                        else -> '\u0000'
                    }
                    val target = when (quoteChar) {
                        '"' -> unescapeYamlDoubleQuoted(anchorMatch.groupValues[5])
                        '\'' -> anchorMatch.groupValues[6].replace("''", "'")
                        else -> anchorMatch.groupValues[7]
                    }
                    anchors.add(
                        MihomoAnchorItem(
                            lineIndex = idx,
                            enabled = commentPrefix.isEmpty(),
                            key = key,
                            alias = alias,
                            target = target,
                            quoteChar = quoteChar,
                            rawLine = line,
                        ),
                    )
                    continue
                }
                if (TOP_KEY_RE.matches(line)) {
                    if (section == "proxies" && proxiesEndLine == null) proxiesEndLine = idx
                    section = ""
                    pendingComment = ""
                    pendingCommentLine = null
                    continue
                }
                if (trimmed.startsWith("#")) {
                    if (section == "proxies" && proxiesEndLine == null) proxiesEndLine = idx
                    if (section == "groups") {
                        if (trimmed.contains("分隔") || trimmed.contains("地区")) {
                            inRegionalGroups = true
                        }
                    } else {
                        section = ""
                    }
                    continue
                }
            }

            if (section == "proxies") {
                if (trimmed.isEmpty()) {
                    pendingComment = ""
                    pendingCommentLine = null
                    continue
                }
                val itemMatch = FLOW_ITEM_RE.matchEntire(line)
                if (itemMatch != null) {
                    val indent = itemMatch.groupValues[1]
                    val commentPrefix = itemMatch.groupValues[2]
                    val flowObj = itemMatch.groupValues[3]
                    val fields = scanFlowMap(flowObj)
                    val byKey = fields.associateBy { it.key }
                    val name = byKey["name"]?.unquotedValue.orEmpty()
                    val type = byKey["type"]?.unquotedValue.orEmpty().lowercase(Locale.ROOT)
                    val server = byKey["server"]?.unquotedValue.orEmpty()
                    val port = byKey["port"]?.unquotedValue?.toIntOrNull()
                    val isJsonStyle = byKey["name"]?.quoteChar == '"' &&
                        byKey["type"]?.quoteChar == '"' &&
                        flowObj.contains("\"type\"")
                    proxies.add(
                        MihomoProxyItem(
                            lineIndex = idx,
                            commentLineIndex = pendingCommentLine,
                            comment = pendingComment,
                            enabled = commentPrefix.isEmpty(),
                            indent = indent,
                            name = name,
                            type = type,
                            server = server,
                            port = port,
                            isJsonStyle = isJsonStyle,
                            rawLine = line,
                        ),
                    )
                    continue
                }
                val commentMatch = INDENTED_COMMENT_RE.matchEntire(line)
                if (commentMatch != null) {
                    pendingComment = commentMatch.groupValues[1].trim()
                    pendingCommentLine = idx
                }
            } else if (section == "groups") {
                if (trimmed.isEmpty()) continue
                val itemMatch = FLOW_ITEM_RE.matchEntire(line)
                if (itemMatch != null) {
                    val indent = itemMatch.groupValues[1]
                    val commentPrefix = itemMatch.groupValues[2]
                    val flowObj = itemMatch.groupValues[3]
                    val fields = scanFlowMap(flowObj)
                    val byKey = fields.associateBy { it.key }
                    val name = byKey["name"]?.unquotedValue.orEmpty()
                    val typeVal = byKey["type"]?.unquotedValue.orEmpty()
                    val mergeVal = byKey["<<"]?.unquotedValue.orEmpty()
                    val modeBadge = formatGroupBadge(typeVal, mergeVal)
                    val modeDetail = when {
                        mergeVal.isNotEmpty() -> "<<: $mergeVal"
                        typeVal.isNotEmpty() -> "type: $typeVal"
                        else -> ""
                    }
                    val membersRaw = byKey["proxies"]?.rawValue
                    val members = membersRaw?.let(::parseFlowList)
                    val enabled = commentPrefix.isEmpty()
                    groups.add(
                        MihomoGroupItem(
                            lineIndex = idx,
                            enabled = enabled,
                            indent = indent,
                            name = name,
                            modeBadge = modeBadge,
                            modeDetail = modeDetail,
                            members = members,
                            isRegional = inRegionalGroups || !enabled,
                            rawLine = line,
                        ),
                    )
                    continue
                }
                if (trimmed.startsWith("#") && (trimmed.contains("分隔") || trimmed.contains("地区"))) {
                    inRegionalGroups = true
                }
            }
        }

        if (section == "proxies" && proxiesEndLine == null) {
            proxiesEndLine = lines.size
        }

        return MihomoDocument(
            proxies = proxies,
            anchors = anchors,
            groups = groups,
            proxiesHeaderLine = proxiesHeaderLine,
            proxiesEndLine = proxiesEndLine,
            lastAnchorLine = anchors.lastOrNull()?.lineIndex,
            groupsHeaderLine = groupsHeaderLine,
        )
    }

    fun toggleProxyEnabled(content: String, item: MihomoProxyItem, enabled: Boolean): String {
        val split = splitLines(content)
        val line = split.lines.getOrNull(item.lineIndex) ?: return content
        split.lines[item.lineIndex] = setFlowItemEnabled(line, enabled)
        return split.join()
    }

    fun updateProxy(
        content: String,
        item: MihomoProxyItem,
        newName: String,
        newServer: String,
        newPort: Int?,
        newComment: String,
        syncAnchors: Boolean,
    ): String {
        val split = splitLines(content)
        val currentLine = split.lines.getOrNull(item.lineIndex) ?: return content
        val cleanName = newName.trim().ifEmpty { item.name }
        val cleanServer = newServer.trim().ifEmpty { item.server }
        val cleanComment = newComment.trim()

        var updatedLine = currentLine
        if (cleanName != item.name) {
            updatedLine = replaceFlowField(updatedLine, "name", cleanName, quoteString = item.isJsonStyle || needsYamlQuote(cleanName))
        }
        if (cleanServer != item.server) {
            updatedLine = replaceFlowField(updatedLine, "server", cleanServer, quoteString = item.isJsonStyle || needsYamlQuote(cleanServer))
        }
        if (newPort != null && newPort != item.port && newPort in 1..65535) {
            updatedLine = replaceFlowField(updatedLine, "port", newPort.toString(), quoteString = false)
        }
        split.lines[item.lineIndex] = updatedLine

        if (syncAnchors && cleanName != item.name) {
            val doc = parse(split.join())
            for (anchor in doc.anchors) {
                if (anchor.target == item.name) {
                    split.lines[anchor.lineIndex] = replaceAnchorTargetLine(anchor, cleanName)
                }
            }
        }

        if (cleanComment != item.comment) {
            val commentIdx = item.commentLineIndex
            if (cleanComment.isEmpty()) {
                // Only remove the comment line if this proxy is the sole proxy directly under it.
                if (commentIdx != null && commentIdx in split.lines.indices) {
                    val isShared = isCommentSharedWithAnotherProxy(split.lines, commentIdx, item.lineIndex)
                    if (!isShared) {
                        split.lines.removeAt(commentIdx)
                    }
                }
            } else {
                val formatted = "${item.indent}# $cleanComment"
                val isShared = commentIdx != null && isCommentSharedWithAnotherProxy(split.lines, commentIdx, item.lineIndex)
                if (commentIdx != null && commentIdx in split.lines.indices && !isShared) {
                    split.lines[commentIdx] = formatted
                } else {
                    split.lines.add(item.lineIndex, formatted)
                }
            }
        }

        return split.join()
    }

    fun replaceProxyFromShareLink(
        content: String,
        item: MihomoProxyItem,
        shareLinkText: String,
    ): Result<Pair<String, String>> {
        val parsed = Sub2ClashEngine.parseSubscription(shareLinkText)
        val firstProxy = parsed.proxies.firstOrNull()
            ?: return Result.failure(
                IllegalArgumentException(parsed.errors.firstOrNull()?.reason ?: "未识别到可用的 vless:// 或 ss:// 链接"),
            )

        val rebuilt = LinkedHashMap<String, JsonElement>(firstProxy)
        rebuilt["name"] = JsonPrimitive(item.name)
        val jsonLine = compactJson.encodeToString(JsonObject(rebuilt))
        val prefix = if (item.enabled) "${item.indent}- " else "${item.indent}# - "

        val split = splitLines(content)
        if (item.lineIndex !in split.lines.indices) {
            return Result.failure(IllegalArgumentException("未找到原节点所在行"))
        }
        split.lines[item.lineIndex] = prefix + jsonLine
        return Result.success(split.join() to item.name)
    }

    fun insertProxiesFromShareLinks(
        content: String,
        shareLinkText: String,
        comment: String = "",
    ): Result<Pair<String, Int>> {
        val parsed = Sub2ClashEngine.parseSubscription(shareLinkText)
        if (parsed.proxies.isEmpty()) {
            return Result.failure(
                IllegalArgumentException(parsed.errors.firstOrNull()?.reason ?: "未识别到可用的 vless:// 或 ss:// 链接"),
            )
        }

        val doc = parse(content)
        val existingLower = doc.proxies.map { it.name.lowercase(Locale.ROOT) }.toMutableSet()
        val split = splitLines(content)
        val indent = doc.proxies.firstOrNull()?.indent ?: "  "

        val newLines = ArrayList<String>()
        val cleanComment = comment.trim()
        if (cleanComment.isNotEmpty()) {
            newLines.add("$indent# $cleanComment")
        }
        for (proxy in parsed.proxies) {
            val baseName = (proxy["name"] as? JsonPrimitive)?.content.orEmpty().ifBlank { "node" }
            var candidate = baseName
            var n = 2
            while (!existingLower.add(candidate.lowercase(Locale.ROOT))) {
                candidate = "$baseName-$n"
                n += 1
            }
            val rebuilt = LinkedHashMap<String, JsonElement>(proxy)
            rebuilt["name"] = JsonPrimitive(candidate)
            newLines.add("$indent- ${compactJson.encodeToString(JsonObject(rebuilt))}")
        }

        val lastProxyLine = doc.proxies.lastOrNull()?.lineIndex
        if (lastProxyLine != null) {
            split.lines.addAll(lastProxyLine + 1, newLines)
        } else if (doc.proxiesHeaderLine != null) {
            split.lines.addAll(doc.proxiesHeaderLine + 1, newLines)
        } else {
            val block = mutableListOf("proxies:") + newLines + listOf("")
            split.lines.addAll(0, block)
        }

        return Result.success(split.join() to parsed.proxies.size)
    }

    fun deleteProxy(content: String, item: MihomoProxyItem): String {
        val split = splitLines(content)
        if (item.lineIndex !in split.lines.indices) return content
        val commentIdx = item.commentLineIndex
        val removeComment = commentIdx != null &&
            commentIdx in split.lines.indices &&
            !isCommentSharedWithAnotherProxy(split.lines, commentIdx, item.lineIndex)
        split.lines.removeAt(item.lineIndex)
        if (removeComment && commentIdx < item.lineIndex) {
            split.lines.removeAt(commentIdx)
        }
        return split.join()
    }

    fun toggleAnchorEnabled(content: String, item: MihomoAnchorItem, enabled: Boolean): String {
        val split = splitLines(content)
        val line = split.lines.getOrNull(item.lineIndex) ?: return content
        val stripped = if (line.startsWith("#")) line.removePrefix("#").trimStart() else line
        split.lines[item.lineIndex] = if (enabled) stripped else "#$stripped"
        return split.join()
    }

    fun updateAnchorTarget(content: String, item: MihomoAnchorItem, newTarget: String): String {
        val split = splitLines(content)
        if (item.lineIndex !in split.lines.indices) return content
        split.lines[item.lineIndex] = replaceAnchorTargetLine(item, newTarget.trim())
        return split.join()
    }

    fun addAnchor(content: String, key: String, alias: String, target: String): String {
        val cleanKey = key.trim().ifEmpty { return content }
        val cleanAlias = alias.trim().removePrefix("&").ifEmpty { return content }
        if (!ANCHOR_IDENT_RE.matches(cleanKey) || !ANCHOR_IDENT_RE.matches(cleanAlias)) {
            return content
        }
        val cleanTarget = target.trim().ifEmpty { return content }
        val split = splitLines(content)
        val doc = parse(content)
        val newLine = "$cleanKey: &$cleanAlias \"${escapeYamlDoubleQuoted(cleanTarget)}\""

        val insertAt = when {
            doc.lastAnchorLine != null -> doc.lastAnchorLine + 1
            doc.proxiesEndLine != null -> doc.proxiesEndLine
            else -> split.lines.size
        }
        split.lines.add(insertAt.coerceIn(0, split.lines.size), newLine)
        return split.join()
    }

    fun toggleGroupEnabled(content: String, item: MihomoGroupItem, enabled: Boolean): String {
        val split = splitLines(content)
        val line = split.lines.getOrNull(item.lineIndex) ?: return content
        split.lines[item.lineIndex] = setFlowItemEnabled(line, enabled, compactCommentHash = true)
        return split.join()
    }

    fun updateGroupMembers(
        content: String,
        item: MihomoGroupItem,
        newMembers: List<String>,
    ): String {
        val split = splitLines(content)
        val line = split.lines.getOrNull(item.lineIndex) ?: return content
        val match = FLOW_ITEM_RE.matchEntire(line) ?: return content
        val flowStart = match.groups[3]!!.range.first
        val flowObj = match.groupValues[3]
        val proxiesField = scanFlowMap(flowObj).firstOrNull { it.key == "proxies" } ?: return content
        val formattedList = "[${newMembers.joinToString(",")}]"
        val absoluteStart = flowStart + proxiesField.valueStart
        val absoluteEnd = flowStart + proxiesField.valueEnd
        split.lines[item.lineIndex] = line.substring(0, absoluteStart) + formattedList + line.substring(absoluteEnd)
        return split.join()
    }

    fun validate(content: String): List<MihomoPreflightIssue> {
        val doc = parse(content)
        val issues = ArrayList<MihomoPreflightIssue>()

        val seenEnabledNames = HashSet<String>()
        for (proxy in doc.proxies) {
            if (!proxy.enabled) continue
            if (!hasBalancedDelimiters(proxy.rawLine)) {
                issues.add(MihomoPreflightIssue("节点「${proxy.name.ifBlank { "第${proxy.lineIndex + 1}行" }}」括号不匹配"))
            }
            val key = proxy.name.lowercase(Locale.ROOT)
            if (key.isNotEmpty() && !seenEnabledNames.add(key)) {
                issues.add(MihomoPreflightIssue("存在重名启用节点：${proxy.name}"))
            }
        }

        val proxyByName = doc.proxies.associateBy { it.name }
        val anchorByAlias = doc.anchors.associateBy { it.alias }

        for (anchor in doc.anchors) {
            if (!anchor.enabled) continue
            val target = proxyByName[anchor.target]
            when {
                target == null -> issues.add(MihomoPreflightIssue("锚点 *${anchor.alias} → ${anchor.target}（未找到对应节点）"))
                !target.enabled -> issues.add(MihomoPreflightIssue("锚点 *${anchor.alias} → ${anchor.target}（目标节点已注释）"))
            }
        }

        for (group in doc.groups) {
            if (!group.enabled) continue
            if (!hasBalancedDelimiters(group.rawLine)) {
                issues.add(MihomoPreflightIssue("策略组「${group.name.ifBlank { "第${group.lineIndex + 1}行" }}」括号不匹配"))
            }
            val members = group.members ?: continue
            for (member in members) {
                if (!member.startsWith('*')) continue
                val alias = member.removePrefix("*")
                val anchor = anchorByAlias[alias]
                when {
                    anchor == null -> issues.add(MihomoPreflightIssue("策略组「${group.name}」引用了不存在的锚点 *$alias"))
                    !anchor.enabled -> issues.add(MihomoPreflightIssue("策略组「${group.name}」引用了已注释的锚点 *$alias"))
                    else -> {
                        val target = proxyByName[anchor.target]
                        if (target == null || !target.enabled) {
                            issues.add(MihomoPreflightIssue("策略组「${group.name}」通过 *$alias 指向了未启用/缺失节点 ${anchor.target}"))
                        }
                    }
                }
            }
        }

        return issues
    }

    private fun splitLines(content: String): SplitText {
        val eol = if (content.contains("\r\n")) "\r\n" else "\n"
        val normalized = content.replace("\r\n", "\n")
        return SplitText(normalized.split('\n').toMutableList(), eol)
    }

    private fun setFlowItemEnabled(
        line: String,
        enabled: Boolean,
        compactCommentHash: Boolean = false,
    ): String {
        val match = FLOW_ITEM_RE.matchEntire(line) ?: return line
        val indent = match.groupValues[1]
        val dashIndex = line.indexOf('-', startIndex = indent.length)
        if (dashIndex < 0) return line
        val tail = line.substring(dashIndex)
        return if (enabled) {
            indent + tail
        } else {
            val hashPrefix = if (compactCommentHash) "#-" else "# -"
            indent + hashPrefix + tail.removePrefix("-")
        }
    }

    private fun replaceAnchorTargetLine(item: MihomoAnchorItem, newTarget: String): String {
        val useSingleQuote = item.quoteChar == '\'' && !newTarget.any { it == '\n' || it == '\r' || it == '\t' }
        val formattedTarget = if (useSingleQuote) {
            "'${newTarget.replace("'", "''")}'"
        } else {
            "\"${escapeYamlDoubleQuoted(newTarget)}\""
        }
        val prefix = if (item.enabled) "" else "#"
        val commentSuffix = SCALAR_ANCHOR_RE.matchEntire(item.rawLine)
            ?.groups
            ?.get(4)
            ?.let { item.rawLine.substring(it.range.last + 1) }
            .orEmpty()
        return "$prefix${item.key}: &${item.alias} $formattedTarget$commentSuffix"
    }

    private fun escapeYamlDoubleQuoted(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun unescapeYamlDoubleQuoted(raw: String): String = buildString(raw.length) {
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '\\' -> append('\\')
                    '"' -> append('"')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> append(next)
                }
                i += 2
            } else {
                append(ch)
                i += 1
            }
        }
    }

    private fun replaceFlowField(
        line: String,
        key: String,
        newValue: String,
        quoteString: Boolean,
    ): String {
        val match = FLOW_ITEM_RE.matchEntire(line) ?: return line
        val flowStart = match.groups[3]!!.range.first
        val flowObj = match.groupValues[3]
        val field = scanFlowMap(flowObj).firstOrNull { it.key == key } ?: return line
        val encoded = if (quoteString) {
            if (field.quoteChar == '\'') "'$newValue'"
            else "\"${newValue.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        } else {
            newValue
        }
        val absStart = flowStart + field.valueStart
        val absEnd = flowStart + field.valueEnd
        return line.substring(0, absStart) + encoded + line.substring(absEnd)
    }

    private fun isCommentSharedWithAnotherProxy(
        lines: List<String>,
        commentLineIndex: Int,
        targetProxyLineIndex: Int,
    ): Boolean {
        for (i in (commentLineIndex + 1) until lines.size) {
            if (i == targetProxyLineIndex) continue
            val t = lines[i].trim()
            if (t.isEmpty()) break
            if (FLOW_ITEM_RE.matches(lines[i])) return true
            if (t.startsWith("#") || TOP_KEY_RE.matches(lines[i])) break
        }
        return false
    }

    private fun formatGroupBadge(typeVal: String, mergeVal: String): String {
        return when {
            mergeVal == "*pf" -> "*pf 故障转移"
            mergeVal == "*pg" -> "*pg 测速"
            mergeVal == "*pr" -> "*pr 模板"
            mergeVal.isNotEmpty() -> mergeVal
            typeVal.isNotEmpty() -> typeVal
            else -> "group"
        }
    }

    private fun parseFlowList(rawList: String): List<String> {
        val inner = rawList.trim().removePrefix("[").removeSuffix("]")
        if (inner.isBlank()) return emptyList()
        val items = ArrayList<String>()
        val buf = StringBuilder()
        var inQuote: Char? = null
        var escaped = false
        for (ch in inner) {
            if (inQuote != null) {
                if (escaped) {
                    buf.append(ch)
                    escaped = false
                } else if (ch == '\\' && inQuote == '"') {
                    escaped = true
                } else if (ch == inQuote) {
                    inQuote = null
                } else {
                    buf.append(ch)
                }
            } else {
                when (ch) {
                    '"', '\'' -> inQuote = ch
                    ',' -> {
                        val token = buf.toString().trim()
                        if (token.isNotEmpty()) items.add(token)
                        buf.setLength(0)
                    }
                    else -> buf.append(ch)
                }
            }
        }
        val last = buf.toString().trim()
        if (last.isNotEmpty()) items.add(last)
        return items
    }

    private fun scanFlowMap(flowObj: String): List<FlowFieldSpan> {
        val result = ArrayList<FlowFieldSpan>()
        if (!flowObj.startsWith('{') || !flowObj.endsWith('}')) return result
        var i = 1
        val end = flowObj.length - 1
        while (i < end) {
            while (i < end && (flowObj[i].isWhitespace() || flowObj[i] == ',')) i++
            if (i >= end) break

            val keyStart = i
            val key: String
            if (flowObj[i] == '"' || flowObj[i] == '\'') {
                val q = flowObj[i]
                i++
                val sb = StringBuilder()
                while (i < end) {
                    val c = flowObj[i]
                    if (c == '\\' && q == '"' && i + 1 < end) {
                        sb.append(flowObj[i + 1])
                        i += 2
                        continue
                    }
                    if (c == q) {
                        i++
                        break
                    }
                    sb.append(c)
                    i++
                }
                key = sb.toString()
            } else {
                while (i < end && flowObj[i] != ':' && flowObj[i] != ',') i++
                key = flowObj.substring(keyStart, i).trim()
            }

            while (i < end && flowObj[i].isWhitespace()) i++
            if (i >= end || flowObj[i] != ':') {
                while (i < end && flowObj[i] != ',') i++
                continue
            }
            i++ // skip ':'
            while (i < end && flowObj[i].isWhitespace()) i++

            val valStart = i
            var quoteChar = '\u0000'
            var depthBrace = 0
            var depthBracket = 0
            var inQuote: Char? = null
            var escaped = false

            if (i < end && (flowObj[i] == '"' || flowObj[i] == '\'')) {
                quoteChar = flowObj[i]
                inQuote = quoteChar
                i++
                while (i < end) {
                    val c = flowObj[i]
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\' && inQuote == '"') {
                        escaped = true
                    } else if (c == inQuote) {
                        i++
                        break
                    }
                    i++
                }
            } else {
                while (i < end) {
                    val c = flowObj[i]
                    if (inQuote != null) {
                        if (escaped) escaped = false
                        else if (c == '\\' && inQuote == '"') escaped = true
                        else if (c == inQuote) inQuote = null
                    } else {
                        when (c) {
                            '"', '\'' -> inQuote = c
                            '{' -> depthBrace++
                            '}' -> if (depthBrace > 0) depthBrace-- else break
                            '[' -> depthBracket++
                            ']' -> if (depthBracket > 0) depthBracket--
                            ',' -> if (depthBrace == 0 && depthBracket == 0) break
                        }
                    }
                    i++
                }
            }

            var valEnd = i
            while (valEnd > valStart && flowObj[valEnd - 1].isWhitespace()) valEnd--
            val rawValue = flowObj.substring(valStart, valEnd)
            val unquoted = if (quoteChar != '\u0000' && rawValue.length >= 2) {
                val inner = rawValue.substring(1, rawValue.length - 1)
                if (quoteChar == '"') {
                    unescapeYamlDoubleQuoted(inner)
                } else {
                    inner.replace("''", "'")
                }
            } else {
                rawValue
            }
            result.add(FlowFieldSpan(key, valStart, valEnd, rawValue, unquoted, quoteChar))
            while (i < end && flowObj[i] != ',') i++
        }
        return result
    }

    private fun needsYamlQuote(value: String): Boolean {
        return value.any { it.isWhitespace() || it in ":#{}[],&*!|>'\"%@`" }
    }

    private fun hasBalancedDelimiters(line: String): Boolean {
        val match = FLOW_ITEM_RE.matchEntire(line) ?: return true
        val flow = match.groupValues[3]
        var brace = 0
        var bracket = 0
        var inQuote: Char? = null
        var escaped = false
        for (c in flow) {
            if (inQuote != null) {
                if (escaped) escaped = false
                else if (c == '\\' && inQuote == '"') escaped = true
                else if (c == inQuote) inQuote = null
            } else {
                when (c) {
                    '"', '\'' -> inQuote = c
                    '{' -> brace++
                    '}' -> {
                        brace--
                        if (brace < 0) return false
                    }
                    '[' -> bracket++
                    ']' -> {
                        bracket--
                        if (bracket < 0) return false
                    }
                }
            }
        }
        return inQuote == null && brace == 0 && bracket == 0
    }
}
