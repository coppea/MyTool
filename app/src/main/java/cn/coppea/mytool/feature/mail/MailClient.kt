package cn.coppea.mytool.feature.mail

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
import java.util.concurrent.TimeUnit

interface MailApi {
    suspend fun listMail(config: MailConfig): MailListResponse
    suspend fun createMail(
        config: MailConfig,
        to: String,
        subject: String = "",
        note: String = "",
        sameOffice: Boolean = false,
    ): MailCreateResponse
    suspend fun deleteMail(config: MailConfig, id: String): MailDeleteResponse
}

class MailClient(
    baseClient: OkHttpClient,
) : MailApi {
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

    override suspend fun listMail(config: MailConfig): MailListResponse {
        val res = execute(config, path = "/api/list", method = "GET")
        return try {
            parseListResponse(res.body)
        } catch (_: Exception) {
            throw MailApiException("列表解析失败（HTTP ${res.status}, ${res.contentType.ifBlank { "unknown" }}）")
        }
    }

    override suspend fun createMail(
        config: MailConfig,
        to: String,
        subject: String,
        note: String,
        sameOffice: Boolean,
    ): MailCreateResponse {
        val payload = mailJson.encodeToString(
            MailCreateRequest(
                to = to,
                subject = subject,
                note = note,
                sameOffice = sameOffice,
            ),
        )
        val res = execute(config, path = "/api/create", method = "POST", jsonBody = payload)
        return try {
            parseCreateResponse(res.body)
        } catch (_: Exception) {
            throw MailApiException("响应解析失败（HTTP ${res.status}, ${res.contentType.ifBlank { "unknown" }}）")
        }
    }

    override suspend fun deleteMail(config: MailConfig, id: String): MailDeleteResponse {
        // Base62 IDs are strictly case-sensitive — only trim, never lowercase.
        val payload = mailJson.encodeToString(MailDeleteRequest(id = id.trim()))
        val res = execute(config, path = "/api/del", method = "POST", jsonBody = payload)
        return try {
            parseDeleteResponse(res.body)
        } catch (_: Exception) {
            throw MailApiException("删除响应解析失败（HTTP ${res.status}）")
        }
    }

    private suspend fun execute(
        config: MailConfig,
        path: String,
        method: String,
        jsonBody: String? = null,
    ): HttpResult = withContext(Dispatchers.IO) {
        val base = BaseUrl.normalize(config.base)
        if (base.isBlank()) {
            val detail = BaseUrl.errorText(config.base).ifBlank { "未配置邮件追踪后端地址" }
            throw MailApiException(detail)
        }
        if (config.apiToken.isBlank()) {
            throw MailApiException("未配置 API Token")
        }

        val reqBuilder = Request.Builder()
            .url(base + path)
            .header("Authorization", "Bearer ${config.apiToken}")
            .header("Accept", "application/json")

        when (method) {
            "POST" -> reqBuilder.post((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
            else -> reqBuilder.get()
        }

        val response = try {
            client.newCall(reqBuilder.build()).execute()
        } catch (e: IOException) {
            throw MailApiException(BaseUrl.classifyNetworkError(e))
        }

        response.use { res ->
            val contentType = res.header("Content-Type").orEmpty().substringBefore(';').trim()
            val bodyText = res.body?.string().orEmpty()
            if (res.code == 401) {
                throw MailApiException("API Token 不正确或未填写", code = "unauthorized", status = 401)
            }
            if (res.code >= 400) {
                val errCode = runCatching { parseErrorCode(bodyText) }.getOrDefault("")
                throw MailApiException(mapErrorMessage(errCode, res.code), code = errCode, status = res.code)
            }
            HttpResult(status = res.code, contentType = contentType, body = bodyText)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal val mailJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        internal fun parseListResponse(text: String): MailListResponse =
            mailJson.decodeFromString(MailListResponse.serializer(), text)

        internal fun parseCreateResponse(text: String): MailCreateResponse =
            mailJson.decodeFromString(MailCreateResponse.serializer(), text)

        internal fun parseDeleteResponse(text: String): MailDeleteResponse =
            mailJson.decodeFromString(MailDeleteResponse.serializer(), text)

        internal fun parseErrorCode(text: String): String =
            mailJson.decodeFromString(MailErrorEnvelope.serializer(), text).error

        internal fun mapErrorMessage(code: String, status: Int): String = when (code) {
            "unauthorized" -> "API Token 不正确或未填写"
            "kv_unavailable" -> "后端未绑定 KV 命名空间"
            "single_recipient_only" -> "一次只能填一个收件人邮箱"
            "missing_recipient" -> "先填收件人邮箱"
            "missing_or_invalid_id" -> "记录 ID 无效"
            else -> code.ifBlank { "请求失败（HTTP $status）" }
        }
    }
}
