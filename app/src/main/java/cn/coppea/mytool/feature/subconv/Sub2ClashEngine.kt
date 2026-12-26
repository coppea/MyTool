package cn.coppea.mytool.feature.subconv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Pure offline share-link / Base64 subscription parser for mihomo (Clash.Meta).
 *
 * Strictly zero network dependencies: nodes never leave this device.
 * Supports `vless` and `ss` and outputs single-line `- {...}` YAML entries (no `proxies:` header).
 */
object Sub2ClashEngine {
    const val RULES_VERSION = "mihomo-2026-12"
    val SUPPORTED: List<String> = listOf("vless", "ss")
    const val MAX_INPUT_CHARS: Int = 512 * 1024
    const val SUB_URL_HINT =
        "这是订阅链接（URL），不是订阅内容；本页离线不拉取链接，请先在浏览器打开后复制返回的文本再粘贴"

    private val SCHEME_RE = Regex("^([a-z0-9+.-]+)://([\\s\\S]*)$", RegexOption.IGNORE_CASE)
    private val SUB_URL_RE = Regex("^[\\w-]+(?:\\.[\\w-]+)+(?::\\d+)?/[^\\s]*$", RegexOption.IGNORE_CASE)
    private val BASE64_CHARS_RE = Regex("^[A-Za-z0-9+/_=-]+$")
    private val UUID_RE = Regex(
        "^(?:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|[0-9a-f]{32})$",
        RegexOption.IGNORE_CASE,
    )
    private val REALITY_KEY_RE = Regex("^[A-Za-z0-9_+/-]{43}$")
    private val HEX_RE = Regex("^[0-9a-f]+$", RegexOption.IGNORE_CASE)
    private val DOMAIN_RE = Regex(
        "^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$",
        RegexOption.IGNORE_CASE,
    )
    private val BOOL_TRUE_RE = Regex("^(true|1|yes|on)$", RegexOption.IGNORE_CASE)
    private val BOOL_FALSE_RE = Regex("^(0|false|no|off)$", RegexOption.IGNORE_CASE)
    private val YAML_HEADER_RE = Regex("^proxies:\\s*$")

    private val UPSTREAM_UNSUPPORTED: Map<String, String> = mapOf(
        "pqv" to "ML-DSA-65 后量子证书验证公钥（Xray PR #4915），mihomo 无对应字段",
        "mode=multi" to "mihomo gRPC 仅使用 gun 模式，已自动按 gun 兼容",
    )

    private val KNOWN_TRANSPORT: Set<String> = setOf(
        "type", "headerType", "host", "path", "serviceName", "authority", "mode", "ed", "eh", "quicSecurity", "extra",
    )

    private val KNOWN_VLESS: Set<String> = KNOWN_TRANSPORT + setOf(
        "encryption", "flow", "security", "sni", "peer", "fp", "alpn",
        "allowInsecure", "insecure", "pbk", "sid", "spx",
        "support-x25519mlkem768", "packetEncoding", "ech",
    )

    private val KNOWN_SS: Set<String> = setOf("plugin", "uot", "udp", "type", "security")
    private val VLESS_SECURITIES: Set<String> = setOf("none", "tls", "reality")
    private val RESERVED_NAMES: Set<String> = setOf(
        "DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE", "GLOBAL", "PROXY",
    )

    private val compactJson = Json { encodeDefaults = false }

    data class ParseError(
        val line: Int,
        val reason: String,
    )

    data class UnknownParamInfo(
        val name: String,
        val params: List<String>,
        val upstream: List<String>,
        val mlkemOn: Boolean,
    )

    data class ConversionStats(
        val total: Int,
        val byType: Map<String, Int>,
        val skipped: Int,
        val duplicated: Int,
    )

    data class DedupeResult(
        val proxies: List<JsonObject>,
        val duplicated: Int,
    )

    data class ConversionResult(
        val proxies: List<JsonObject>,
        val yamlLines: List<String>,
        val yamlText: String,
        val errors: List<ParseError>,
        val unknown: List<UnknownParamInfo>,
        val stats: ConversionStats,
    )

    private class ParseContext {
        val unknown = mutableListOf<UnknownParamInfo>()
    }

    private data class HostPort(
        val host: String,
        val port: Int?,
        val hasPort: Boolean,
    )

    private data class Authority(
        val userinfo: String,
        val host: String,
        val port: Int?,
        val hasPort: Boolean,
    )

    fun b64decodeUtf8(input: String): String {
        val stripped = input.replace(Regex("\\s+"), "")
        if (stripped.isEmpty()) return ""
        var normalized = stripped.replace('-', '+').replace('_', '/')
        val pad = normalized.length % 4
        if (pad == 1) return ""
        if (pad != 0) normalized += "=".repeat(4 - pad)
        return try {
            val bytes = Base64.getDecoder().decode(normalized)
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun parseSubscription(text: String?): ConversionResult {
        val emptyStats = ConversionStats(0, emptyMap(), 0, 0)
        val raw = text.orEmpty().replace("\r\n", "\n").replace('\r', '\n')
        if (raw.isBlank()) {
            return ConversionResult(emptyList(), emptyList(), "", emptyList(), emptyList(), emptyStats)
        }
        if (raw.length > MAX_INPUT_CHARS) {
            val limitK = MAX_INPUT_CHARS / 1024
            return ConversionResult(
                emptyList(),
                emptyList(),
                "",
                listOf(ParseError(0, "内容超过 ${limitK}K 字符上限，请分批转换")),
                emptyList(),
                emptyStats,
            )
        }

        val lines = expandSubscription(raw)
        val ctx = ParseContext()
        val parsed = mutableListOf<JsonObject>()
        val perProxyUnknown = ArrayList<List<UnknownParamInfo>>()
        val errors = mutableListOf<ParseError>()
        var skipped = 0

        for ((idx, line) in lines.withIndex()) {
            if (YAML_HEADER_RE.matches(line) || line.startsWith("- ") || line.startsWith("-{")) {
                skipped += 1
                continue
            }
            val match = SCHEME_RE.matchEntire(line)
            if (match == null) {
                val reason = if (SUB_URL_RE.matches(line)) SUB_URL_HINT else "不是可识别的分享链接"
                errors.add(ParseError(idx + 1, reason))
                continue
            }
            val scheme = match.groupValues[1].lowercase()
            val rest = match.groupValues[2]

            if (scheme == "http" || scheme == "https") {
                errors.add(ParseError(idx + 1, SUB_URL_HINT))
                continue
            }
            if (scheme !in SUPPORTED) {
                errors.add(ParseError(idx + 1, "暂不支持的协议 $scheme"))
                continue
            }

            val before = ctx.unknown.size
            try {
                val proxy = when (scheme) {
                    "vless" -> parseVless(rest, ctx)
                    "ss" -> parseSs(rest, ctx)
                    else -> throw IllegalArgumentException("暂不支持的协议 $scheme")
                }
                val proxyName = proxy["name"]?.jsonPrimitive?.content.orEmpty()
                val mlkemOn = (proxy["reality-opts"] as? JsonObject)
                    ?.get("support-x25519mlkem768")
                    ?.jsonPrimitive
                    ?.content == "true"

                val entryUnknown = ArrayList<UnknownParamInfo>(ctx.unknown.size - before)
                for (k in before until ctx.unknown.size) {
                    val updated = ctx.unknown[k].copy(name = proxyName, mlkemOn = mlkemOn)
                    ctx.unknown[k] = updated
                    entryUnknown.add(updated)
                }
                parsed.add(proxy)
                perProxyUnknown.add(entryUnknown)
            } catch (e: Exception) {
                while (ctx.unknown.size > before) {
                    ctx.unknown.removeAt(ctx.unknown.lastIndex)
                }
                errors.add(ParseError(idx + 1, e.message ?: e.toString()))
            }
        }

        val (renamedProxies, duplicated, keptIndices) = dedupeRenameTracked(parsed)
        val finalUnknown = ArrayList<UnknownParamInfo>()
        for ((finalIdx, origIdx) in keptIndices.withIndex()) {
            val finalName = renamedProxies[finalIdx].stringOrEmpty("name")
            for (info in perProxyUnknown[origIdx]) {
                finalUnknown.add(info.copy(name = finalName))
            }
        }
        val byType = LinkedHashMap<String, Int>()
        for (p in renamedProxies) {
            val type = p["type"]?.jsonPrimitive?.content.orEmpty()
            byType[type] = (byType[type] ?: 0) + 1
        }
        val yamlLines = toYamlLines(renamedProxies)
        val yamlText = if (yamlLines.isEmpty()) "" else yamlLines.joinToString("\n") + "\n"

        return ConversionResult(
            proxies = renamedProxies,
            yamlLines = yamlLines,
            yamlText = yamlText,
            errors = errors,
            unknown = finalUnknown,
            stats = ConversionStats(
                total = renamedProxies.size,
                byType = byType,
                skipped = skipped,
                duplicated = duplicated,
            ),
        )
    }

    fun toYamlLines(proxies: List<JsonObject>): List<String> =
        proxies.map { "- ${compactJson.encodeToString(JsonObject.serializer(), it)}" }

    fun toYaml(proxies: List<JsonObject>): String {
        if (proxies.isEmpty()) return ""
        return toYamlLines(proxies).joinToString("\n") + "\n"
    }

    fun dedupeRename(proxies: List<JsonObject>): DedupeResult {
        val (renamed, duplicated, _) = dedupeRenameTracked(proxies)
        return DedupeResult(renamed, duplicated)
    }

    private fun dedupeRenameTracked(proxies: List<JsonObject>): Triple<List<JsonObject>, Int, List<Int>> {
        val seen = HashSet<String>()
        val kept = ArrayList<JsonObject>(proxies.size)
        val keptIndices = ArrayList<Int>(proxies.size)
        var duplicated = 0

        for ((idx, p) in proxies.withIndex()) {
            val withoutName = JsonObject(p.filterKeys { it != "name" })
            val key = compactJson.encodeToString(JsonElement.serializer(), canonicalize(withoutName))
            if (!seen.add(key)) {
                duplicated += 1
                continue
            }
            kept.add(p)
            keptIndices.add(idx)
        }

        val usedLower = HashSet<String>()
        val renamed = ArrayList<JsonObject>(kept.size)
        for (p in kept) {
            var base = p.stringOrEmpty("name")
            if (base.trim().uppercase() in RESERVED_NAMES) {
                base = "Node - $base"
            }
            var candidate = base
            var n = 2
            while (candidate.lowercase() in usedLower) {
                candidate = "$base-$n"
                n += 1
            }
            usedLower.add(candidate.lowercase())
            val rebuilt = LinkedHashMap<String, JsonElement>(p)
            rebuilt["name"] = JsonPrimitive(candidate)
            renamed.add(JsonObject(rebuilt))
        }

        return Triple(renamed, duplicated, keptIndices)
    }

    private fun expandSubscription(text: String): List<String> {
        val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.any { it.contains("://") }) return lines
        val joined = lines.joinToString("")
        if (!looksBase64(joined)) return lines
        val decoded = b64decodeUtf8(joined)
        if (decoded.isEmpty() || !decoded.contains("://")) return lines
        return decoded
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun looksBase64(s: String): Boolean {
        if (s.length < 8) return false
        if (!BASE64_CHARS_RE.matches(s)) return false
        return s.trimEnd('=').length % 4 != 1
    }

    private fun parseVless(rest: String, ctx: ParseContext): JsonObject {
        val (body, name) = splitFragment(rest)
        val (head, query) = splitQuery(body)
        val auth = splitAuthority(head)
        val (host, port) = requireServer(auth, fallbackPort = 443)
        val uuid = requireUuid(auth.userinfo)
        trackUnknown(ctx, query, KNOWN_VLESS)

        val security = (query["security"] ?: "none").lowercase()
        if (security !in VLESS_SECURITIES) {
            throw IllegalArgumentException("security=$security 不支持（mihomo 只认 none / tls / reality）")
        }
        if (security == "none") {
            val bad = listOf("sni", "peer").filter { hasValue(query[it]) }
            if (bad.isNotEmpty()) {
                throw IllegalArgumentException(
                    "security=none 却带了 ${bad.joinToString(" / ")}：TLS 参数不会生效，节点连不上（链接可能漏了 security=tls）",
                )
            }
        }
        if (security != "reality" && (hasValue(query["pbk"]) || hasValue(query["sid"]))) {
            throw IllegalArgumentException("带了 pbk / sid 但 security=$security：REALITY 参数不会生效")
        }

        var flow = query["flow"].orEmpty().trim()
        if (flow == "xtls-rprx-vision-udp443") flow = "xtls-rprx-vision"
        if (flow.isNotEmpty()) {
            if (flow != "xtls-rprx-vision") {
                throw IllegalArgumentException("flow=$flow 不支持（mihomo 只认 xtls-rprx-vision）")
            }
            if (security == "none") {
                throw IllegalArgumentException("flow 需要 TLS / REALITY（security=none 时 XTLS 流控不生效）")
            }
            val net = (query["type"] ?: "tcp").trim().lowercase()
            if (net.isNotEmpty() && net != "tcp" && net != "raw" && net != "none") {
                throw IllegalArgumentException("flow 只能配 tcp 传输（当前 type=$net）")
            }
            val headerType = query["headerType"].orEmpty().trim().lowercase()
            if (headerType.isNotEmpty() && headerType != "none") {
                throw IllegalArgumentException("flow 不能与 headerType=$headerType 同用（XTLS 流控仅支持纯 TCP）")
            }
        }

        val map = LinkedHashMap<String, JsonElement>()
        map["type"] = JsonPrimitive("vless")
        map["name"] = JsonPrimitive(name.ifBlank { "VLESS $host:$port" })
        map["server"] = JsonPrimitive(host)
        map["port"] = JsonPrimitive(port)
        map.putString("uuid", uuid)
        map["udp"] = JsonPrimitive(true)
        if (security != "none") map["tls"] = JsonPrimitive(true)
        map.putString("flow", flow)

        val enc = query["encryption"].orEmpty().trim()
        if (enc.isNotEmpty() && enc.lowercase() != "none") {
            map["encryption"] = JsonPrimitive(enc)
        }

        applyTransport(map, query, ctx)

        val sni = query["sni"].orEmpty().trim().ifBlank { query["peer"].orEmpty().trim() }
        val network = (map["network"] as? JsonPrimitive)?.content.orEmpty()
        if (sni.isNotBlank()) {
            map["servername"] = JsonPrimitive(sni)
        } else if (security != "none") {
            val fallbackHost = when (network) {
                "grpc" -> query["authority"].orEmpty().trim().ifBlank { query["host"].orEmpty().trim() }
                "ws", "h2", "http", "xhttp" -> query["host"].orEmpty().split(',').firstOrNull()?.trim().orEmpty()
                else -> ""
            }
            if (fallbackHost.isNotBlank()) {
                map["servername"] = JsonPrimitive(fallbackHost)
            }
        }

        map.putString("client-fingerprint", query["fp"])
        alpnList(query["alpn"])?.let { list ->
            map["alpn"] = JsonArray(list.map { JsonPrimitive(it) })
        }
        if (query.containsKey("allowInsecure") || query.containsKey("insecure")) {
            val rawInsecure = query["allowInsecure"] ?: query["insecure"]
            map["skip-cert-verify"] = JsonPrimitive(parseBool(rawInsecure))
        }
        map.putString("packet-encoding", mapPacketEncoding(query["packetEncoding"]))
        applyEch(map, query["ech"], security)
        applyReality(map, query, security)
        return JsonObject(map)
    }

    private fun applyTransport(
        p: MutableMap<String, JsonElement>,
        query: Map<String, String>,
        ctx: ParseContext,
    ) {
        var raw = (query["type"] ?: "tcp").trim().lowercase()
        if (raw.isEmpty() || raw == "none" || raw == "raw") raw = "tcp"
        var httpUpgrade = false
        if (raw == "httpupgrade") {
            raw = "ws"
            httpUpgrade = true
        }

        when (raw) {
            "tcp" -> {
                val headerType = query["headerType"].orEmpty().trim().lowercase()
                if (headerType.isNotEmpty() && headerType != "none" && headerType != "http") {
                    throw IllegalArgumentException("headerType=$headerType 不支持（mihomo 只有 none / http）")
                }
                if (headerType == "http") {
                    val o = LinkedHashMap<String, JsonElement>()
                    o["path"] = JsonArray(listOf(JsonPrimitive(query["path"].orEmpty().ifEmpty { "/" })))
                    val hostHeader = query["host"].orEmpty()
                    if (hostHeader.isNotEmpty()) {
                        val hosts = hostHeader.split(',').map { JsonPrimitive(it.trim()) }
                        o["headers"] = JsonObject(mapOf("Host" to JsonArray(hosts)))
                    }
                    p["network"] = JsonPrimitive("http")
                    p["http-opts"] = JsonObject(o)
                }
            }

            "ws" -> {
                val o = LinkedHashMap<String, JsonElement>()
                var wsPath = query["path"].orEmpty().ifEmpty { "/" }
                var edRaw = query["ed"]
                var ehRaw = query["eh"]
                if (wsPath.contains('?')) {
                    val basePath = wsPath.substringBefore('?').ifEmpty { "/" }
                    val pathQuery = wsPath.substringAfter('?')
                    val remaining = mutableListOf<String>()
                    for (part in pathQuery.split('&')) {
                        if (part.isEmpty()) continue
                        val eq = part.indexOf('=')
                        val key = if (eq < 0) part else part.substring(0, eq)
                        val value = if (eq < 0) "" else part.substring(eq + 1)
                        when {
                            key.equals("ed", ignoreCase = true) -> {
                                if (edRaw.isNullOrBlank()) {
                                    edRaw = value
                                } else if ((parseInt(value) ?: 0) <= 0) {
                                    remaining.add(part)
                                }
                            }

                            key.equals("eh", ignoreCase = true) -> {
                                if (ehRaw.isNullOrBlank()) {
                                    ehRaw = value
                                } else {
                                    remaining.add(part)
                                }
                            }

                            else -> remaining.add(part)
                        }
                    }
                    wsPath = if (remaining.isEmpty()) basePath else "$basePath?${remaining.joinToString("&")}"
                }
                o["path"] = JsonPrimitive(wsPath)
                val hostHeader = query["host"].orEmpty()
                if (hostHeader.isNotEmpty()) {
                    o["headers"] = JsonObject(mapOf("Host" to JsonPrimitive(hostHeader)))
                }
                if (httpUpgrade) {
                    o["v2ray-http-upgrade"] = JsonPrimitive(true)
                }
                val ed = parseInt(edRaw)
                if (ed != null && ed > 0) {
                    o["max-early-data"] = JsonPrimitive(ed)
                    o["early-data-header-name"] = JsonPrimitive(
                        ehRaw.orEmpty().ifEmpty { "Sec-WebSocket-Protocol" },
                    )
                }
                p["network"] = JsonPrimitive("ws")
                p["ws-opts"] = JsonObject(o)
            }

            "grpc" -> {
                val mode = query["mode"].orEmpty().trim().lowercase()
                if (mode == "multi") {
                    ctx.unknown.add(
                        UnknownParamInfo(
                            name = "",
                            params = listOf("mode=multi"),
                            upstream = listOf("mode=multi"),
                            mlkemOn = false,
                        ),
                    )
                } else if (mode.isNotEmpty() && mode != "gun") {
                    throw IllegalArgumentException("grpc mode=$mode 不支持（mihomo 只认 gun）")
                }
                val o = LinkedHashMap<String, JsonElement>()
                o.putString("grpc-service-name", query["serviceName"])
                p["network"] = JsonPrimitive("grpc")
                if (o.isNotEmpty()) p["grpc-opts"] = JsonObject(o)
            }

            "h2", "http" -> {
                val o = LinkedHashMap<String, JsonElement>()
                val hostHeader = query["host"].orEmpty()
                if (hostHeader.isNotEmpty()) {
                    o["host"] = JsonArray(hostHeader.split(',').map { JsonPrimitive(it.trim()) })
                }
                o["path"] = JsonPrimitive(query["path"].orEmpty().ifEmpty { "/" })
                p["network"] = JsonPrimitive("h2")
                p["h2-opts"] = JsonObject(o)
            }

            "xhttp", "splithttp" -> {
                val o = LinkedHashMap<String, JsonElement>()
                o["path"] = JsonPrimitive(query["path"].orEmpty().ifEmpty { "/" })
                o.putString("host", query["host"])
                o.putString("mode", query["mode"])
                applyXhttpExtra(o, query["extra"], ctx)
                p["network"] = JsonPrimitive("xhttp")
                p["xhttp-opts"] = JsonObject(o)
            }

            else -> throw IllegalArgumentException("传输层 $raw 暂不支持（mihomo 只认 tcp / ws / grpc / h2 / xhttp）")
        }
    }

    private fun applyEch(
        p: MutableMap<String, JsonElement>,
        raw: String?,
        security: String,
    ) {
        val echRaw = raw?.trim().orEmpty()
        if (echRaw.isEmpty() || BOOL_FALSE_RE.matches(echRaw)) return
        if (security == "none") {
            throw IllegalArgumentException("带了 ech 但 security=none：ECH 需要 TLS")
        }
        buildEchOpts(echRaw)?.let { p["ech-opts"] = it }
    }

    private fun buildEchOpts(raw: String): JsonObject? {
        val echRaw = raw.trim()
        if (echRaw.isEmpty() || BOOL_FALSE_RE.matches(echRaw)) return null
        val eo = LinkedHashMap<String, JsonElement>()
        eo["enable"] = JsonPrimitive(true)
        when {
            BOOL_TRUE_RE.matches(echRaw) -> Unit
            isDynamicDohEch(echRaw) -> {
                val domain = echRaw.substringBefore('+').trim()
                if (domain.isNotEmpty()) eo["query-server-name"] = JsonPrimitive(domain)
            }
            DOMAIN_RE.matches(echRaw) -> eo["query-server-name"] = JsonPrimitive(echRaw)
            else -> eo["config"] = JsonPrimitive(echRaw)
        }
        return JsonObject(eo)
    }

    private fun isDynamicDohEch(raw: String): Boolean {
        val idx = raw.indexOf('+')
        if (idx <= 0) return false
        val domain = raw.substring(0, idx).trim()
        val doh = raw.substring(idx + 1).trim()
        return DOMAIN_RE.matches(domain) && doh.contains("://")
    }

    private fun applyXhttpExtra(
        target: MutableMap<String, JsonElement>,
        extraRaw: String?,
        ctx: ParseContext,
    ) {
        if (extraRaw.isNullOrBlank()) return
        val el = try {
            compactJson.parseToJsonElement(extraRaw)
        } catch (_: Exception) {
            throw IllegalArgumentException("xhttp extra 不是合法 JSON 对象")
        }
        val obj = el as? JsonObject
            ?: throw IllegalArgumentException("xhttp extra 不是合法 JSON 对象")
        mapXhttpExtraFields(target, obj, ctx)
    }

    private fun mapXhttpExtraFields(
        target: MutableMap<String, JsonElement>,
        obj: JsonObject,
        ctx: ParseContext,
        prefix: String = "extra",
    ) {
        val unknownKeys = mutableListOf<String>()
        for ((k, v) in obj) {
            when (k) {
                "headers" -> {
                    val headersObj = v as? JsonObject ?: continue
                    val mapped = LinkedHashMap<String, JsonElement>()
                    for ((hk, hv) in headersObj) {
                        val str = jsonNonBlankString(hv) ?: continue
                        mapped[hk] = JsonPrimitive(str)
                    }
                    if (mapped.isNotEmpty()) target["headers"] = JsonObject(mapped)
                }

                "noGRPCHeader", "no-grpc-header" ->
                    jsonBool(v)?.let { target["no-grpc-header"] = JsonPrimitive(it) }

                "noSSEHeader", "no-sse-header" ->
                    jsonBool(v)?.let { target["no-sse-header"] = JsonPrimitive(it) }

                "xPaddingBytes", "x-padding-bytes" ->
                    jsonRangeOrScalar(v)?.let { target["x-padding-bytes"] = it }

                "scMaxEachPostBytes", "sc-max-each-post-bytes" ->
                    jsonRangeOrScalar(v)?.let { target["sc-max-each-post-bytes"] = it }

                "scMinPostsIntervalMs", "sc-min-posts-interval-ms" ->
                    jsonRangeOrScalar(v)?.let { target["sc-min-posts-interval-ms"] = it }

                "scMaxBufferedPosts", "sc-max-buffered-posts" ->
                    jsonInt(v)?.let { target["sc-max-buffered-posts"] = JsonPrimitive(it) }

                "xmux", "reuse-settings" -> {
                    val xmuxObj = v as? JsonObject ?: continue
                    val reuse = mapXmux(xmuxObj, ctx, "$prefix.$k")
                    if (reuse.isNotEmpty()) target["reuse-settings"] = JsonObject(reuse)
                }

                "downloadSettings", "download-settings" -> {
                    val dlObj = v as? JsonObject ?: continue
                    val dl = mapDownloadSettings(dlObj, ctx, "$prefix.$k")
                    if (dl.isNotEmpty()) target["download-settings"] = JsonObject(dl)
                }

                else -> unknownKeys.add("$prefix.$k")
            }
        }
        if (unknownKeys.isNotEmpty()) {
            ctx.unknown.add(
                UnknownParamInfo(
                    name = "",
                    params = unknownKeys,
                    upstream = emptyList(),
                    mlkemOn = false,
                ),
            )
        }
    }

    private fun mapXmux(
        obj: JsonObject,
        ctx: ParseContext,
        prefix: String,
    ): Map<String, JsonElement> {
        val reuse = LinkedHashMap<String, JsonElement>()
        val unknownKeys = mutableListOf<String>()
        for ((k, v) in obj) {
            val outKey = when (k) {
                "maxConcurrency", "max-concurrency" -> "max-concurrency"
                "maxConnections", "max-connections" -> "max-connections"
                "cMaxReuseTimes", "c-max-reuse-times" -> "c-max-reuse-times"
                "hMaxRequestTimes", "h-max-request-times" -> "h-max-request-times"
                "hMaxReusableSecs", "h-max-reusable-secs" -> "h-max-reusable-secs"
                "hKeepAlivePeriod", "h-keep-alive-period" -> "h-keep-alive-period"
                else -> {
                    unknownKeys.add("$prefix.$k")
                    continue
                }
            }
            jsonRangeOrScalar(v)?.let { reuse[outKey] = it }
        }
        if (unknownKeys.isNotEmpty()) {
            ctx.unknown.add(
                UnknownParamInfo(
                    name = "",
                    params = unknownKeys,
                    upstream = emptyList(),
                    mlkemOn = false,
                ),
            )
        }
        return reuse
    }

    private fun mapDownloadSettings(
        obj: JsonObject,
        ctx: ParseContext,
        prefix: String,
    ): Map<String, JsonElement> {
        val dl = LinkedHashMap<String, JsonElement>()
        val unknownKeys = mutableListOf<String>()
        for ((k, v) in obj) {
            when (k) {
                "address", "server" -> {
                    val rawServer = jsonNonBlankString(v) ?: continue
                    dl["server"] = JsonPrimitive(stripIpv6Brackets(rawServer))
                }

                "port" -> {
                    val portVal = jsonInt(v)
                    if (portVal == null || portVal !in 1..65535) {
                        throw IllegalArgumentException("downloadSettings 端口非法（应为 1-65535）")
                    }
                    dl["port"] = JsonPrimitive(portVal)
                }

                "network" -> {
                    val net = jsonNonBlankString(v)?.lowercase().orEmpty()
                    if (net.isNotEmpty() && net != "xhttp" && net != "splithttp") {
                        unknownKeys.add("$prefix.network=$net")
                    }
                }

                "security" -> {
                    val sec = jsonNonBlankString(v)?.lowercase().orEmpty()
                    if (sec == "tls" || sec == "reality") {
                        dl["tls"] = JsonPrimitive(true)
                    } else if (sec == "none") {
                        dl["tls"] = JsonPrimitive(false)
                    }
                }

                "tls" -> jsonBool(v)?.let { dl["tls"] = JsonPrimitive(it) }

                "servername" -> jsonNonBlankString(v)?.let { dl["servername"] = JsonPrimitive(it) }

                "client-fingerprint" -> jsonNonBlankString(v)?.let { dl["client-fingerprint"] = JsonPrimitive(it) }

                "skip-cert-verify" -> jsonBool(v)?.let { dl["skip-cert-verify"] = JsonPrimitive(it) }

                "alpn" -> mapAlpnElement(v)?.let { dl["alpn"] = it }

                "ech-opts" -> (v as? JsonObject)?.let { dl["ech-opts"] = it }

                "reality-opts" -> (v as? JsonObject)?.let { dl["reality-opts"] = it }

                "path", "host", "mode" -> jsonNonBlankString(v)?.let { dl[k] = JsonPrimitive(it) }

                "headers", "no-grpc-header", "no-sse-header", "x-padding-bytes",
                "sc-max-each-post-bytes", "sc-min-posts-interval-ms",
                "sc-max-buffered-posts", "reuse-settings",
                -> mapXhttpExtraFields(dl, JsonObject(mapOf(k to v)), ctx, prefix)

                "tlsSettings" -> {
                    val ts = v as? JsonObject ?: continue
                    jsonNonBlankString(ts["serverName"])?.let { dl["servername"] = JsonPrimitive(it) }
                    mapAlpnElement(ts["alpn"])?.let { dl["alpn"] = it }
                    jsonNonBlankString(ts["fingerprint"])?.let { dl["client-fingerprint"] = JsonPrimitive(it) }
                    val insecure = ts["allowInsecure"] ?: ts["insecure"]
                    jsonBool(insecure)?.let { dl["skip-cert-verify"] = JsonPrimitive(it) }
                    val echEl = ts["echConfigList"] ?: ts["ech"]
                    extractEchString(echEl)?.let { rawEch ->
                        buildEchOpts(rawEch)?.let { dl["ech-opts"] = it }
                    }
                }

                "realitySettings" -> {
                    val rs = v as? JsonObject ?: continue
                    jsonNonBlankString(rs["serverName"])?.let { dl["servername"] = JsonPrimitive(it) }
                    jsonNonBlankString(rs["fingerprint"])?.let { dl["client-fingerprint"] = JsonPrimitive(it) }
                    val ro = LinkedHashMap<String, JsonElement>()
                    jsonNonBlankString(rs["publicKey"])?.let { rawPbk ->
                        ro["public-key"] = JsonPrimitive(requireRealityKey(rawPbk))
                    }
                    jsonNonBlankString(rs["shortId"])?.let { rawSid ->
                        checkRealityShortId(rawSid)?.let { ro["short-id"] = JsonPrimitive(it) }
                    }
                    val mlkemEl = rs["support-x25519mlkem768"] ?: rs["supportX25519mlkem768"]
                    if (jsonBool(mlkemEl) == true) ro["support-x25519mlkem768"] = JsonPrimitive(true)
                    if (ro.isNotEmpty()) dl["reality-opts"] = JsonObject(ro)
                }

                "xhttpSettings" -> {
                    val xs = v as? JsonObject ?: continue
                    jsonNonBlankString(xs["path"])?.let { dl["path"] = JsonPrimitive(it) }
                    jsonNonBlankString(xs["host"])?.let { dl["host"] = JsonPrimitive(it) }
                    jsonNonBlankString(xs["mode"])?.let { dl["mode"] = JsonPrimitive(it) }
                    val nestedExtra = xs["extra"] as? JsonObject
                    if (nestedExtra != null) {
                        mapXhttpExtraFields(dl, nestedExtra, ctx, "$prefix.xhttpSettings.extra")
                    }
                    val remaining = xs.filterKeys { it !in setOf("path", "host", "mode", "extra") }
                    if (remaining.isNotEmpty()) {
                        mapXhttpExtraFields(dl, JsonObject(remaining), ctx, "$prefix.xhttpSettings")
                    }
                }

                else -> unknownKeys.add("$prefix.$k")
            }
        }
        if (unknownKeys.isNotEmpty()) {
            ctx.unknown.add(
                UnknownParamInfo(
                    name = "",
                    params = unknownKeys,
                    upstream = emptyList(),
                    mlkemOn = false,
                ),
            )
        }
        return dl
    }

    private fun extractEchString(el: JsonElement?): String? = when (el) {
        is JsonArray -> el.firstNotNullOfOrNull { jsonNonBlankString(it) }
        else -> jsonNonBlankString(el)
    }

    private fun mapAlpnElement(el: JsonElement?): JsonArray? = when (el) {
        is JsonArray -> el.mapNotNull { jsonNonBlankString(it) }.takeIf { it.isNotEmpty() }
            ?.let { list -> JsonArray(list.map { JsonPrimitive(it) }) }
        is JsonPrimitive -> jsonNonBlankString(el)?.let { alpnList(it) }
            ?.let { list -> JsonArray(list.map { JsonPrimitive(it) }) }
        else -> null
    }

    private fun applyReality(
        p: MutableMap<String, JsonElement>,
        query: Map<String, String>,
        security: String,
    ) {
        if (security != "reality") return
        val ro = LinkedHashMap<String, JsonElement>()
        ro["public-key"] = JsonPrimitive(requireRealityKey(query["pbk"]))
        ro.putString("short-id", checkRealityShortId(query["sid"]))
        if (parseBool(query["support-x25519mlkem768"])) {
            ro["support-x25519mlkem768"] = JsonPrimitive(true)
        }
        p["reality-opts"] = JsonObject(ro)
    }

    private fun parseSs(rest: String, ctx: ParseContext): JsonObject {
        val (body, frag) = splitFragment(rest)
        var (head, query) = splitQuery(body)
        val userinfo: String
        val host: String
        val port: Int

        if (head.contains('@')) {
            val auth = splitAuthority(head)
            userinfo = decodeSsUserInfo(auth.userinfo)
            val s = requireServer(auth, fallbackPort = 0)
            host = s.first
            port = s.second
        } else {
            val decoded = b64decodeUtf8(head.trimEnd('/'))
            if (decoded.isEmpty()) throw IllegalArgumentException("Base64 解码失败（不是合法 ss 链接）")
            val at = decoded.lastIndexOf('@')
            if (at < 0) throw IllegalArgumentException("ss 内容缺少 @（既不是 SIP002 也不是 legacy 格式）")
            userinfo = decoded.substring(0, at)
            val tail = decoded.substring(at + 1)
            val tailQueryIdx = tail.indexOf('?')
            val tailWithoutQuery = if (tailQueryIdx >= 0) tail.substring(0, tailQueryIdx) else tail
            if (query.isEmpty()) {
                if (tailQueryIdx >= 0) {
                    query = splitQuery(tail.substring(tailQueryIdx)).second
                } else if (body.contains('?')) {
                    query = splitQuery(body.substring(body.indexOf('?'))).second
                }
            }
            val slash = tailWithoutQuery.indexOf('/')
            val hostport = if (slash >= 0) tailWithoutQuery.substring(0, slash) else tailWithoutQuery
            val hp = splitHostPort(hostport)
            if (hp.host.isEmpty()) throw IllegalArgumentException("缺少服务器地址")
            if (!hp.hasPort) throw IllegalArgumentException("ss 内容缺少端口")
            if (hp.port == null || hp.port !in 1..65535) throw IllegalArgumentException("ss 端口非法")
            host = hp.host
            port = hp.port
        }

        val sep = userinfo.indexOf(':')
        if (sep < 0) throw IllegalArgumentException("ss 缺少加密方式或密码")
        val cipher = userinfo.substring(0, sep).trim()
        val password = userinfo.substring(sep + 1)
        if (cipher.isEmpty()) throw IllegalArgumentException("ss 缺少加密方式")

        val ssNet = query["type"].orEmpty().lowercase()
        if (ssNet.isNotEmpty() && ssNet != "tcp" && ssNet != "raw" && ssNet != "none") {
            throw IllegalArgumentException("ss 的 $ssNet 传输层暂不支持（mihomo 需 v2ray-plugin 配置，请手动补）")
        }
        val ssSec = query["security"].orEmpty().lowercase()
        if (ssSec.isNotEmpty() && ssSec != "none") {
            throw IllegalArgumentException("ss + TLS 暂不支持（请手动补 tls / sni）")
        }

        trackUnknown(ctx, query, KNOWN_SS)
        val map = LinkedHashMap<String, JsonElement>()
        map["type"] = JsonPrimitive("ss")
        map["name"] = JsonPrimitive(frag.ifBlank { "SS $host:$port" })
        map["server"] = JsonPrimitive(host)
        map["port"] = JsonPrimitive(port)
        map["cipher"] = JsonPrimitive(cipher)
        map["password"] = JsonPrimitive(password)
        val udpVal = query["udp"].orEmpty().trim()
        map["udp"] = JsonPrimitive(!BOOL_FALSE_RE.matches(udpVal))
        val uotVal = query["uot"].orEmpty().trim()
        if (uotVal == "1" || uotVal.equals("true", ignoreCase = true)) {
            map["udp-over-tcp"] = JsonPrimitive(true)
        }
        applySsPlugin(map, query["plugin"], ctx)
        return JsonObject(map)
    }

    private fun decodeSsUserInfo(raw: String): String {
        val s = safeDecode(raw)
        if (s.contains(':')) return s
        return b64decodeUtf8(s).ifEmpty { s }
    }

    private fun applySsPlugin(
        p: MutableMap<String, JsonElement>,
        plugin: String?,
        ctx: ParseContext,
    ) {
        if (plugin.isNullOrBlank()) return
        val parts = splitUnescaped(plugin, ';')
        val kind = unescapeSip002(parts[0]).trim().lowercase()
        val opts = LinkedHashMap<String, String>()
        for (rawKv in parts.drop(1)) {
            val kv = rawKv.trim()
            if (kv.isEmpty()) continue
            val i = indexOfUnescaped(kv, '=')
            if (i > 0) {
                val key = unescapeSip002(kv.substring(0, i)).trim().lowercase()
                val value = unescapeSip002(kv.substring(i + 1)).trim()
                if (key.isNotEmpty()) opts[key] = value
            } else if (i < 0) {
                val flag = unescapeSip002(kv).trim().lowercase()
                if (flag.isNotEmpty()) opts[flag] = "true"
            }
        }
        val consumed: Set<String>
        when (kind) {
            "obfs-local", "simple-obfs" -> {
                consumed = setOf("obfs", "mode", "obfs-host", "host")
                val o = LinkedHashMap<String, JsonElement>()
                o["mode"] = JsonPrimitive(opts["obfs"] ?: opts["mode"] ?: "http")
                o.putString("host", opts["obfs-host"] ?: opts["host"])
                p["plugin"] = JsonPrimitive("obfs")
                p["plugin-opts"] = JsonObject(o)
            }

            "v2ray-plugin" -> {
                consumed = setOf(
                    "mode", "host", "path", "tls", "mux",
                    "skip-cert-verify", "allowinsecure", "insecure",
                    "v2ray-http-upgrade", "fingerprint", "fp",
                )
                val o = LinkedHashMap<String, JsonElement>()
                o["mode"] = JsonPrimitive(opts["mode"]?.takeIf { it.isNotEmpty() } ?: "websocket")
                o.putString("host", opts["host"])
                o.putString("path", opts["path"])
                if (opts.containsKey("tls")) {
                    o["tls"] = JsonPrimitive(parseBool(opts["tls"]))
                }
                if (opts.containsKey("mux")) {
                    o["mux"] = JsonPrimitive(parseBool(opts["mux"]))
                }
                if (opts.containsKey("skip-cert-verify") || opts.containsKey("allowinsecure") || opts.containsKey("insecure")) {
                    val rawInsecure = opts["skip-cert-verify"] ?: opts["allowinsecure"] ?: opts["insecure"]
                    o["skip-cert-verify"] = JsonPrimitive(parseBool(rawInsecure))
                }
                if (opts.containsKey("v2ray-http-upgrade")) {
                    o["v2ray-http-upgrade"] = JsonPrimitive(parseBool(opts["v2ray-http-upgrade"]))
                }
                o.putString("fingerprint", opts["fingerprint"] ?: opts["fp"])
                p["plugin"] = JsonPrimitive("v2ray-plugin")
                p["plugin-opts"] = JsonObject(o)
            }

            "shadow-tls" -> {
                consumed = setOf("host", "sni", "password", "version")
                val o = LinkedHashMap<String, JsonElement>()
                o.putString("host", opts["host"] ?: opts["sni"])
                o.putString("password", opts["password"])
                opts["version"]?.trim()?.let { rawVer ->
                    parseInt(rawVer.removePrefix("v").removePrefix("V"))
                }?.let { o["version"] = JsonPrimitive(it) }
                p["plugin"] = JsonPrimitive("shadow-tls")
                p["plugin-opts"] = JsonObject(o)
            }

            else -> {
                throw IllegalArgumentException("ss 插件 $kind 暂不支持（缺少插件配置将导致节点无法连接）")
            }
        }
        val extraOpts = opts.keys.filter { it !in consumed }.map { "plugin.$it" }
        if (extraOpts.isNotEmpty()) {
            ctx.unknown.add(
                UnknownParamInfo(
                    name = "",
                    params = extraOpts,
                    upstream = emptyList(),
                    mlkemOn = false,
                ),
            )
        }
    }

    private fun splitFragment(rest: String): Pair<String, String> {
        val i = rest.indexOf('#')
        if (i < 0) return rest to ""
        return rest.substring(0, i) to safeDecode(rest.substring(i + 1)).trim()
    }

    private fun splitQuery(body: String): Pair<String, Map<String, String>> {
        val i = body.indexOf('?')
        if (i < 0) return body to emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in body.substring(i + 1).split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val k = safeDecode(if (eq < 0) part else part.substring(0, eq))
            if (k.isEmpty()) continue
            out[k] = safeDecode(if (eq < 0) "" else part.substring(eq + 1))
        }
        return body.substring(0, i) to out
    }

    private fun splitAuthority(head: String): Authority {
        val at = head.lastIndexOf('@')
        val userinfo = if (at >= 0) head.substring(0, at) else ""
        val hostport = if (at >= 0) head.substring(at + 1) else head
        val hp = splitHostPort(hostport)
        return Authority(
            userinfo = safeDecode(userinfo),
            host = hp.host,
            port = hp.port,
            hasPort = hp.hasPort,
        )
    }

    private fun splitHostPort(rawHostPort: String): HostPort {
        val slash = rawHostPort.indexOf('/')
        val hostport = if (slash >= 0) rawHostPort.substring(0, slash) else rawHostPort
        val host: String
        val portRaw: String
        val hasPort: Boolean
        if (hostport.startsWith('[')) {
            val end = hostport.indexOf(']')
            if (end > 1) {
                host = hostport.substring(1, end)
                val tail = hostport.substring(end + 1)
                hasPort = tail.startsWith(':')
                portRaw = if (hasPort) tail.substring(1) else ""
            } else {
                host = ""
                hasPort = false
                portRaw = ""
            }
        } else {
            val ci = hostport.lastIndexOf(':')
            if (ci > 0) {
                host = hostport.substring(0, ci)
                hasPort = true
                portRaw = hostport.substring(ci + 1)
            } else {
                host = hostport
                hasPort = false
                portRaw = ""
            }
        }
        return HostPort(safeDecode(host), parseInt(portRaw.trim()), hasPort)
    }

    private fun stripIpv6Brackets(raw: String): String =
        if (raw.startsWith('[') && raw.endsWith(']') && raw.length > 2) {
            raw.substring(1, raw.length - 1)
        } else {
            raw
        }

    private fun splitUnescaped(s: String, delimiter: Char): List<String> {
        val parts = mutableListOf<String>()
        val buf = StringBuilder()
        var escaped = false
        for (ch in s) {
            if (escaped) {
                buf.append('\\').append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == delimiter) {
                parts.add(buf.toString())
                buf.setLength(0)
            } else {
                buf.append(ch)
            }
        }
        if (escaped) buf.append('\\')
        parts.add(buf.toString())
        return parts
    }

    private fun indexOfUnescaped(s: String, ch: Char): Int {
        var escaped = false
        for (i in s.indices) {
            val c = s[i]
            if (escaped) {
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == ch) {
                return i
            }
        }
        return -1
    }

    private fun unescapeSip002(s: String): String {
        val buf = StringBuilder(s.length)
        var escaped = false
        for (ch in s) {
            if (escaped) {
                buf.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else {
                buf.append(ch)
            }
        }
        if (escaped) buf.append('\\')
        return buf.toString()
    }

    private fun canonicalize(el: JsonElement): JsonElement = when (el) {
        is JsonObject -> JsonObject(el.entries.sortedBy { it.key }.associate { it.key to canonicalize(it.value) })
        is JsonArray -> JsonArray(el.map { canonicalize(it) })
        else -> el
    }

    private fun jsonNonBlankString(el: JsonElement?): String? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return p.content.trim().takeIf { it.isNotEmpty() }
    }

    private fun jsonBool(el: JsonElement?): Boolean? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return p.booleanOrNull ?: when {
            BOOL_TRUE_RE.matches(p.content.trim()) -> true
            BOOL_FALSE_RE.matches(p.content.trim()) -> false
            else -> null
        }
    }

    private fun jsonInt(el: JsonElement?): Int? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return p.intOrNull ?: p.content.trim().toIntOrNull()
    }

    private fun jsonRangeOrScalar(el: JsonElement?): JsonElement? = when (el) {
        is JsonPrimitive -> {
            if (el is JsonNull) {
                null
            } else if (el.isString) {
                el.content.trim().takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) }
            } else {
                el.longOrNull?.let { JsonPrimitive(it) }
            }
        }

        is JsonObject -> {
            val from = jsonNonBlankString(el["from"])
            val to = jsonNonBlankString(el["to"])
            if (from != null && to != null) JsonPrimitive("$from-$to") else null
        }

        else -> null
    }

    private fun requireServer(authority: Authority, fallbackPort: Int): Pair<String, Int> {
        if (authority.host.isEmpty()) throw IllegalArgumentException("缺少服务器地址")
        if (authority.hasPort) {
            val p = authority.port
            if (p == null || p !in 1..65535) {
                throw IllegalArgumentException("端口非法（应为 1-65535）")
            }
            return authority.host to p
        }
        if (fallbackPort !in 1..65535) throw IllegalArgumentException("缺少端口")
        return authority.host to fallbackPort
    }

    private fun requireUuid(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) throw IllegalArgumentException("缺少 uuid")
        if (!UUID_RE.matches(s)) {
            val preview = if (s.length > 18) "${s.take(18)}…" else s
            throw IllegalArgumentException("uuid 格式不对（应为 32 位十六进制，可带连字符）：$preview")
        }
        return s
    }

    private fun requireRealityKey(raw: String?): String {
        val s = raw.orEmpty().trim().trimEnd('=')
        if (s.isEmpty()) {
            throw IllegalArgumentException("security=reality 但缺少 pbk（REALITY 公钥），节点无法握手")
        }
        if (!REALITY_KEY_RE.matches(s)) {
            throw IllegalArgumentException("pbk 长度不对（应为 43 字符的 base64，即 32 字节，当前 ${s.length} 字符）")
        }
        return s
    }

    private fun checkRealityShortId(raw: String?): String? {
        val s = raw.orEmpty().trim()
        if (s.isEmpty()) return null
        if (!HEX_RE.matches(s)) throw IllegalArgumentException("sid 应为十六进制：$s")
        if (s.length > 16 || s.length % 2 != 0) {
            throw IllegalArgumentException("sid 应为偶数位、最多 16 位的十六进制（当前 ${s.length} 位）")
        }
        return s
    }

    private fun mapPacketEncoding(raw: String?): String? {
        val s = raw.orEmpty().trim().lowercase()
        if (s.isEmpty() || s == "none") return null
        if (s == "packet") return "packetaddr"
        return "xudp"
    }

    private fun alpnList(raw: String?): List<String>? {
        val s = raw.orEmpty().trim()
        if (s.isEmpty()) return null
        return s.split(',').map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
    }

    private fun trackUnknown(ctx: ParseContext, query: Map<String, String>, known: Set<String>) {
        val extra = query.keys.filter { it !in known }
        if (extra.isNotEmpty()) {
            ctx.unknown.add(
                UnknownParamInfo(
                    name = "",
                    params = extra,
                    upstream = extra.filter { it in UPSTREAM_UNSUPPORTED },
                    mlkemOn = false,
                ),
            )
        }
    }

    private fun hasValue(v: String?): Boolean = !v.isNullOrBlank()
    private fun parseBool(v: String?): Boolean = BOOL_TRUE_RE.matches(v.orEmpty().trim())
    private fun parseInt(v: String?): Int? = v?.trim()?.takeIf { it.isNotEmpty() }?.toIntOrNull()

    private fun safeDecode(raw: String): String {
        return try {
            // Preserve literal '+' signs (URLDecoder converts '+' to space; encode them first).
            URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            raw
        }
    }

    private fun MutableMap<String, JsonElement>.putString(key: String, value: String?) {
        if (!value.isNullOrEmpty()) this[key] = JsonPrimitive(value)
    }

    private fun JsonObject.stringOrEmpty(key: String): String =
        (this[key] as? JsonPrimitive)?.content.orEmpty()
}
