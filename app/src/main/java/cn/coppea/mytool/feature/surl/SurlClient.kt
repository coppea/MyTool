package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

interface SurlApi {
    suspend fun createShort(config: SurlConfig, url: String, slug: String = "", note: String = ""): SurlLink
    suspend fun listShort(config: SurlConfig, limit: Int = 100, cursor: String? = null): SurlListResponse
    suspend fun deleteShort(config: SurlConfig, slug: String)
}

class SurlClient(
    baseClient: OkHttpClient,
) : SurlApi {
    private val client: OkHttpClient = baseClient.newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private data class HttpResult(
        val status: Int,
        val contentType: String,
        val body: String,
    )

    override suspend fun createShort(
        config: SurlConfig,
        url: String,
        slug: String,
        note: String,
    ): SurlLink {
        val payload = surlJson.encodeToString(SurlCreateRequest(url = url, slug = slug, note = note))
        val res = execute(config, path = "/api/links", method = "POST", jsonBody = payload)
        return try {
            parseLink(res.body)
        } catch (e: Exception) {
            throw SurlApiException(formatParseError("响应解析失败", res, e))
        }
    }

    override suspend fun listShort(
        config: SurlConfig,
        limit: Int,
        cursor: String?,
    ): SurlListResponse {
        val encodedCursor = if (!cursor.isNullOrBlank()) {
            "&cursor=" + URLEncoder.encode(cursor, "UTF-8").replace("+", "%20")
        } else {
            ""
        }
        val res = execute(config, path = "/api/links?limit=$limit$encodedCursor", method = "GET")
        return try {
            parseListResponse(res.body)
        } catch (e: Exception) {
            throw SurlApiException(formatParseError("列表解析失败", res, e))
        }
    }

    override suspend fun deleteShort(config: SurlConfig, slug: String) {
        val encodedSlug = URLEncoder.encode(slug, "UTF-8").replace("+", "%20")
        execute(config, path = "/api/links/$encodedSlug", method = "DELETE")
    }

    private suspend fun execute(
        config: SurlConfig,
        path: String,
        method: String,
        jsonBody: String? = null,
    ): HttpResult = withContext(Dispatchers.IO) {
        val base = BaseUrl.normalize(config.base)
        if (base.isBlank()) {
            val detail = BaseUrl.errorText(config.base).ifBlank { "未配置短链服务地址" }
            throw SurlApiException(detail)
        }
        if (config.apiToken.isBlank()) {
            throw SurlApiException("未配置 API Token")
        }

        val reqBuilder = Request.Builder()
            .url(base + path)
            .header("Authorization", "Bearer ${config.apiToken}")
            .header("Accept", "application/json")
            .header("User-Agent", MOBILE_USER_AGENT)

        when (method) {
            "POST" -> reqBuilder.post((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
            "DELETE" -> reqBuilder.delete()
            else -> reqBuilder.get()
        }

        val response = try {
            client.newCall(reqBuilder.build()).execute()
        } catch (e: IOException) {
            throw SurlApiException(BaseUrl.classifyNetworkError(e))
        }

        response.use { res ->
            val contentType = res.header("Content-Type").orEmpty().substringBefore(';').trim()
            val bodyText = res.body?.string().orEmpty()
            if (res.code >= 400) {
                val parsed = runCatching {
                    surlJson.decodeFromString(SurlErrorEnvelope.serializer(), bodyText)
                }.getOrNull()
                val msg = parsed?.error?.message?.takeIf { it.isNotBlank() }
                    ?: "请求失败（HTTP ${res.code}）"
                val code = parsed?.error?.code.orEmpty()
                throw SurlApiException(msg, code = code, status = res.code)
            }
            HttpResult(status = res.code, contentType = contentType, body = bodyText)
        }
    }

    private fun formatParseError(prefix: String, res: HttpResult, error: Throwable): String {
        val ct = res.contentType.ifBlank { "unknown" }
        val preview = res.body.replace(Regex("\\s+"), " ").trim().take(60)
        val detail = if (preview.isNotEmpty()) preview else (error.message ?: "空响应")
        return "$prefix（HTTP ${res.status}, $ct）: $detail"
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"

        internal val surlJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
            isLenient = true
        }

        internal fun parseLink(text: String): SurlLink {
            val root = surlJson.parseToJsonElement(text) as? JsonObject
                ?: throw IllegalArgumentException("响应不是 JSON 对象")
            return parseLinkObject(root)
                ?: throw IllegalArgumentException("记录缺少 slug 或 url 字段")
        }

        internal fun parseListResponse(text: String): SurlListResponse {
            val root = surlJson.parseToJsonElement(text) as? JsonObject
                ?: throw IllegalArgumentException("响应不是 JSON 对象")
            val rawItems = root["items"] as? JsonArray
            val items = if (rawItems == null) {
                emptyList()
            } else {
                rawItems.mapNotNull { elem ->
                    (elem as? JsonObject)?.let(::parseLinkObject)
                }
            }
            val nextCursor = root["next_cursor"].asNonBlankStringOrNull()
            return SurlListResponse(items = items, nextCursor = nextCursor)
        }

        private fun parseLinkObject(obj: JsonObject): SurlLink? {
            val slug = obj["slug"].asNonBlankStringOrNull() ?: return null
            val url = obj["url"].asNonBlankStringOrNull() ?: return null
            val note = obj["note"].asStringOrEmpty()
            val createdAt = parseTimestampMs(obj["created_at"])
            return SurlLink(slug = slug, url = url, note = note, createdAt = createdAt)
        }

        private fun parseTimestampMs(element: JsonElement?): Long {
            val primitive = element as? JsonPrimitive ?: return 0L
            if (primitive is JsonNull) return 0L
            primitive.longOrNull?.let { return it }
            primitive.doubleOrNull?.let { if (it.isFinite()) return it.toLong() }
            val text = primitive.content.trim()
            if (text.isEmpty()) return 0L
            text.toLongOrNull()?.let { return it }
            return runCatching { Instant.parse(text).toEpochMilli() }.getOrDefault(0L)
        }

        private fun JsonElement?.asStringOrEmpty(): String {
            val primitive = this as? JsonPrimitive ?: return ""
            return if (primitive is JsonNull) "" else primitive.content
        }

        private fun JsonElement?.asNonBlankStringOrNull(): String? {
            val str = asStringOrEmpty().trim()
            return str.ifEmpty { null }
        }
    }
}
