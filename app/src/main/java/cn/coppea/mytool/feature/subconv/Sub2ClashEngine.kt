package cn.coppea.mytool.feature.subconv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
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
    const val RULES_VERSION = "mihomo-2026-10"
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
    private val BOOL_TRUE_RE = Regex("^(true|1|yes|on)$", RegexOption.IGNORE_CASE)
    private val BOOL_FALSE_RE = Regex("^(0|false|no|off)$", RegexOption.IGNORE_CASE)
    private val YAML_HEADER_RE = Regex("^proxies:\\s*$")

    private val UPSTREAM_UNSUPPORTED: Map<String, String> = mapOf(
        "pqv" to "ML-DSA-65 后量子证书验证公钥（Xray PR #4915），mihomo 无对应字段",
    )

    private val KNOWN_TRANSPORT: Set<String> = setOf(
        "type", "headerType", "host", "path", "serviceName", "mode", "ed", "eh", "quicSecurity",
    )

    private val KNOWN_VLESS: Set<String> = KNOWN_TRANSPORT + setOf(
        "encryption", "flow", "security", "sni", "peer", "fp", "alpn",
        "allowInsecure", "insecure", "pbk", "sid", "spx",
        "support-x25519mlkem768", "packetEncoding",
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

    private data class Authority(
        val userinfo: String,
        val host: String,
        val port: Int?,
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

            try {
                val before = ctx.unknown.size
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

                for (k in before until ctx.unknown.size) {
                    val u = ctx.unknown[k]
                    ctx.unknown[k] = u.copy(name = proxyName, mlkemOn = mlkemOn)
                }
                parsed.add(proxy)
            } catch (e: Exception) {
                errors.add(ParseError(idx + 1, e.message ?: e.toString()))
            }
        }

        val deduped = dedupeRename(parsed)
        val byType = LinkedHashMap<String, Int>()
        for (p in deduped.proxies) {
            val type = p["type"]?.jsonPrimitive?.content.orEmpty()
            byType[type] = (byType[type] ?: 0) + 1
        }
        val yamlLines = toYamlLines(deduped.proxies)
        val yamlText = if (yamlLines.isEmpty()) "" else yamlLines.joinToString("\n") + "\n"

        return ConversionResult(
            proxies = deduped.proxies,
            yamlLines = yamlLines,
            yamlText = yamlText,
            errors = errors,
            unknown = ctx.unknown,
            stats = ConversionStats(
                total = deduped.proxies.size,
                byType = byType,
                skipped = skipped,
                duplicated = deduped.duplicated,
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
        val seen = HashSet<String>()
        val kept = ArrayList<JsonObject>(proxies.size)
        var duplicated = 0

        for (p in proxies) {
            val type = p.stringOrEmpty("type")
            val server = p.stringOrEmpty("server")
            val port = p["port"]?.jsonPrimitive?.content.orEmpty()
            val cred = p.stringOrEmpty("uuid").ifEmpty { p.stringOrEmpty("password") }
            val network = p.stringOrEmpty("network")
            val wsPath = (p["ws-opts"] as? JsonObject)?.stringOrEmpty("path").orEmpty()
            val key = listOf(type, server, port, cred, network, wsPath).joinToString("|")
            if (!seen.add(key)) {
                duplicated += 1
                continue
            }
            kept.add(p)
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

        return DedupeResult(renamed, duplicated)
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
            if (net.isNotEmpty() && net != "tcp" && net != "none") {
                throw IllegalArgumentException("flow 只能配 tcp 传输（当前 type=$net）")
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

        applyTransport(map, query)

        val sni = query["sni"].orEmpty().ifBlank { query["peer"].orEmpty() }
        val network = (map["network"] as? JsonPrimitive)?.content.orEmpty()
        if (sni.isNotBlank()) {
            map["servername"] = JsonPrimitive(sni)
        } else if (network == "ws" && !query["host"].isNullOrBlank()) {
            map["servername"] = JsonPrimitive(query["host"])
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
        applyReality(map, query, security)
        return JsonObject(map)
    }

    private fun applyTransport(p: MutableMap<String, JsonElement>, query: Map<String, String>) {
        var raw = (query["type"] ?: "tcp").trim().lowercase()
        if (raw.isEmpty() || raw == "none") raw = "tcp"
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
                o["path"] = JsonPrimitive(query["path"].orEmpty().ifEmpty { "/" })
                val hostHeader = query["host"].orEmpty()
                if (hostHeader.isNotEmpty()) {
                    o["headers"] = JsonObject(mapOf("Host" to JsonPrimitive(hostHeader)))
                }
                if (httpUpgrade) {
                    o["v2ray-http-upgrade"] = JsonPrimitive(true)
                }
                val ed = parseInt(query["ed"])
                if (ed != null && ed > 0) {
                    o["max-early-data"] = JsonPrimitive(ed)
                    o["early-data-header-name"] = JsonPrimitive(
                        query["eh"].orEmpty().ifEmpty { "Sec-WebSocket-Protocol" },
                    )
                }
                p["network"] = JsonPrimitive("ws")
                p["ws-opts"] = JsonObject(o)
            }

            "grpc" -> {
                val mode = query["mode"].orEmpty().trim().lowercase()
                if (mode.isNotEmpty() && mode != "gun") {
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
                p["network"] = JsonPrimitive("xhttp")
                p["xhttp-opts"] = JsonObject(o)
            }

            else -> throw IllegalArgumentException("传输层 $raw 暂不支持（mihomo 只认 tcp / ws / grpc / h2 / xhttp）")
        }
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
            val decoded = b64decodeUtf8(head)
            if (decoded.isEmpty()) throw IllegalArgumentException("Base64 解码失败（不是合法 ss 链接）")
            val at = decoded.lastIndexOf('@')
            if (at < 0) throw IllegalArgumentException("ss 内容缺少 @（既不是 SIP002 也不是 legacy 格式）")
            userinfo = decoded.substring(0, at)
            val tail = decoded.substring(at + 1)
            val ci = tail.lastIndexOf(':')
            if (ci < 0) throw IllegalArgumentException("ss 内容缺少端口")
            host = tail.substring(0, ci)
            val parsedPort = parseInt(tail.substring(ci + 1))
                ?: throw IllegalArgumentException("ss 端口非法")
            port = parsedPort
            if (query.isEmpty() && body.contains('?')) {
                query = splitQuery(body.substring(body.indexOf('?'))).second
            }
        }

        val sep = userinfo.indexOf(':')
        if (sep < 0) throw IllegalArgumentException("ss 缺少加密方式或密码")
        val cipher = userinfo.substring(0, sep).trim()
        val password = userinfo.substring(sep + 1)
        if (cipher.isEmpty()) throw IllegalArgumentException("ss 缺少加密方式")

        val ssNet = query["type"].orEmpty().lowercase()
        if (ssNet.isNotEmpty() && ssNet != "tcp" && ssNet != "none") {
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
        val parts = plugin.split(';')
        val kind = parts[0].trim().lowercase()
        val opts = LinkedHashMap<String, String>()
        for (kv in parts.drop(1)) {
            val i = kv.indexOf('=')
            if (i > 0) {
                opts[kv.substring(0, i).trim().lowercase()] = kv.substring(i + 1).trim()
            }
        }
        when (kind) {
            "obfs-local", "simple-obfs" -> {
                val o = LinkedHashMap<String, JsonElement>()
                o["mode"] = JsonPrimitive(opts["obfs"] ?: opts["mode"] ?: "http")
                o.putString("host", opts["obfs-host"] ?: opts["host"])
                p["plugin"] = JsonPrimitive("obfs")
                p["plugin-opts"] = JsonObject(o)
            }

            "v2ray-plugin" -> {
                val o = LinkedHashMap<String, JsonElement>()
                o["mode"] = JsonPrimitive(opts["mode"] ?: "websocket")
                o.putString("host", opts["host"])
                o.putString("path", opts["path"])
                opts["tls"]?.let { tlsRaw ->
                    o["tls"] = JsonPrimitive(tlsRaw == "1" || tlsRaw.equals("true", ignoreCase = true))
                }
                p["plugin"] = JsonPrimitive("v2ray-plugin")
                p["plugin-opts"] = JsonObject(o)
            }

            else -> {
                ctx.unknown.add(
                    UnknownParamInfo(
                        name = "",
                        params = listOf("plugin=$kind"),
                        upstream = emptyList(),
                        mlkemOn = false,
                    ),
                )
            }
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
        var hostport = if (at >= 0) head.substring(at + 1) else head
        val slash = hostport.indexOf('/')
        if (slash >= 0) hostport = hostport.substring(0, slash)

        var host = hostport
        var portRaw = ""
        if (hostport.startsWith('[')) {
            val end = hostport.indexOf(']')
            if (end > 0) {
                host = hostport.substring(0, end + 1)
                val tail = hostport.substring(end + 1)
                if (tail.startsWith(':')) portRaw = tail.substring(1)
            }
        } else {
            val ci = hostport.lastIndexOf(':')
            if (ci > 0) {
                host = hostport.substring(0, ci)
                portRaw = hostport.substring(ci + 1)
            }
        }

        return Authority(
            userinfo = safeDecode(userinfo),
            host = safeDecode(host),
            port = parseInt(portRaw.trim()),
        )
    }

    private fun requireServer(authority: Authority, fallbackPort: Int): Pair<String, Int> {
        if (authority.host.isEmpty()) throw IllegalArgumentException("缺少服务器地址")
        val port = authority.port ?: fallbackPort
        if (port <= 0) throw IllegalArgumentException("缺少端口")
        return authority.host to port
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
