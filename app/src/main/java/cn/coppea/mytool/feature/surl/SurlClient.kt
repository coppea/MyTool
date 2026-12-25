package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

interface SurlApi {
    suspend fun createShort(config: SurlConfig, url: String, slug: String = "", note: String = ""): SurlLink
    suspend fun listShort(config: SurlConfig, limit: Int = 50, cursor: String? = null): SurlListResponse
    suspend fun updateShort(config: SurlConfig, slug: String, url: String, note: String = ""): SurlLink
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
        } catch (_: Exception) {
            throw SurlApiException("响应解析失败（HTTP ${res.status}, ${res.contentType.ifBlank { "unknown" }}）")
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
        } catch (_: Exception) {
            throw SurlApiException("列表解析失败（HTTP ${res.status}, ${res.contentType.ifBlank { "unknown" }}）")
        }
    }

    override suspend fun updateShort(
        config: SurlConfig,
        slug: String,
        url: String,
        note: String,
    ): SurlLink {
        val payload = surlJson.encodeToString(SurlUpdateRequest(url = url, note = note))
        val encodedSlug = URLEncoder.encode(slug, "UTF-8").replace("+", "%20")
        val res = execute(config, path = "/api/links/$encodedSlug", method = "PATCH", jsonBody = payload)
        return try {
            parseLink(res.body)
        } catch (_: Exception) {
            throw SurlApiException("响应解析失败（HTTP ${res.status}, ${res.contentType.ifBlank { "unknown" }}）")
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

        when (method) {
            "POST" -> reqBuilder.post((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
            "PATCH" -> reqBuilder.patch((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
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

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal val surlJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        internal fun parseLink(text: String): SurlLink =
            surlJson.decodeFromString(SurlLink.serializer(), text)

        internal fun parseListResponse(text: String): SurlListResponse =
            surlJson.decodeFromString(SurlListResponse.serializer(), text)
    }
}
