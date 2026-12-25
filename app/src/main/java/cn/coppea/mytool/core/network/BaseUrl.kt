package cn.coppea.mytool.core.network

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException

enum class BaseUrlErrorCode {
    NONE,
    EMPTY,
    INVALID,
    INSECURE,
}

data class BaseUrlResult(
    val origin: String,
    val code: BaseUrlErrorCode,
    val message: String,
)

/**
 * Single source of truth for backend base URL normalization and network error classification.
 * Public hosts must use HTTPS; HTTP is permitted only for loopback and RFC1918/link-local IPv4.
 */
object BaseUrl {
    private val SCHEME_RE = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)
    private val IPV4_RE = Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$")
    private val LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "[::1]", "::1")

    fun isLocalHost(hostname: String): Boolean {
        val h = hostname.trim().lowercase()
        if (h in LOOPBACK_HOSTS) return true
        // Require strict 4-octet IPv4 so domains like "10.example.com" are never treated as local.
        if (!IPV4_RE.matches(h)) return false
        val octets = h.split('.').map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets
        return when {
            a == 10 -> true
            a == 192 && b == 168 -> true
            a == 169 && b == 254 -> true
            a == 172 && b in 16..31 -> true
            else -> false
        }
    }

    fun parse(raw: String?, strict: Boolean = false): BaseUrlResult {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return BaseUrlResult("", BaseUrlErrorCode.EMPTY, "先填后端地址")
        }

        val withScheme = if (SCHEME_RE.containsMatchIn(trimmed)) trimmed else "https://$trimmed"
        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            return BaseUrlResult("", BaseUrlErrorCode.INVALID, "后端地址格式不对")
        }

        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https" && scheme != "http") {
            return BaseUrlResult("", BaseUrlErrorCode.INSECURE, "只支持 https://")
        }

        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank()) {
            return BaseUrlResult("", BaseUrlErrorCode.INVALID, "后端地址格式不对")
        }

        val port = uri.port
        if (port != -1 && port !in 1..65535) {
            return BaseUrlResult("", BaseUrlErrorCode.INVALID, "端口超出范围")
        }

        if (scheme == "http" && !isLocalHost(host)) {
            return BaseUrlResult(
                "",
                BaseUrlErrorCode.INSECURE,
                "公网地址只支持 https://（本机 / 内网可用 http）",
            )
        }

        if (strict) {
            if (!uri.rawUserInfo.isNullOrEmpty() || !uri.rawQuery.isNullOrEmpty() || !uri.rawFragment.isNullOrEmpty()) {
                return BaseUrlResult("", BaseUrlErrorCode.INVALID, "地址不要带账号、查询串或 # 片段")
            }
            val path = uri.rawPath.orEmpty()
            if (path.isNotEmpty() && path != "/") {
                return BaseUrlResult("", BaseUrlErrorCode.INVALID, "只填域名，不要带路径")
            }
        }

        val hostPart = if (':' in host && !host.startsWith('[')) "[$host]" else host
        val isDefaultPort = (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
        val portPart = if (port == -1 || isDefaultPort) "" else ":$port"
        return BaseUrlResult("$scheme://$hostPart$portPart", BaseUrlErrorCode.NONE, "")
    }

    fun normalize(raw: String?): String = parse(raw).origin

    fun errorText(raw: String?): String {
        val result = parse(raw)
        return if (result.code == BaseUrlErrorCode.EMPTY || result.code == BaseUrlErrorCode.NONE) {
            ""
        } else {
            result.message
        }
    }

    fun classifyNetworkError(error: Throwable): String {
        if (error is SocketTimeoutException) return "请求超时"
        if (error is UnknownHostException || error is ConnectException || error is NoRouteToHostException) {
            return "网络连接失败"
        }
        val raw = error.message.orEmpty()
        return when {
            Regex("timeout|timed out|超时|ETIMEDOUT", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> "请求超时"
            Regex("failed to fetch|network|ENOTFOUND|ECONNREFUSED|unable to resolve host|连不上|断网", RegexOption.IGNORE_CASE)
                .containsMatchIn(raw) -> "网络连接失败"
            raw.length > 80 -> "${raw.take(80)}…"
            raw.isNotBlank() -> raw
            else -> "请求失败"
        }
    }
}
