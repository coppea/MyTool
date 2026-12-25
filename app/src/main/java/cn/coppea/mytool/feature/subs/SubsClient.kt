package cn.coppea.mytool.feature.subs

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

interface SubsApi {
    suspend fun getLedger(config: SubsConfig): SubsLedgerDoc
    suspend fun putLedger(config: SubsConfig, baseRev: Int, items: List<SubsItem>): SubsPutResponse
}

class SubsClient(
    baseClient: OkHttpClient,
) : SubsApi {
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

    override suspend fun getLedger(config: SubsConfig): SubsLedgerDoc {
        val res = execute(config, method = "GET")
        return try {
            parseLedger(res.body)
        } catch (_: Exception) {
            throw SubsApiException("账本解析失败（HTTP ${res.status}, ${res.contentType.ifBlank { "unknown" }}）")
        }
    }

    override suspend fun putLedger(
        config: SubsConfig,
        baseRev: Int,
        items: List<SubsItem>,
    ): SubsPutResponse {
        val payload = subsJson.encodeToString(SubsPutRequest(baseRev = baseRev, items = items))
        val res = execute(config, method = "PUT", jsonBody = payload)
        return try {
            parsePutResponse(res.body)
        } catch (_: Exception) {
            throw SubsApiException("保存响应解析失败（HTTP ${res.status}, ${res.contentType.ifBlank { "unknown" }}）")
        }
    }

    private suspend fun execute(
        config: SubsConfig,
        method: String,
        jsonBody: String? = null,
    ): HttpResult = withContext(Dispatchers.IO) {
        val parsed = BaseUrl.parse(config.base, strict = true)
        if (parsed.origin.isBlank()) {
            throw SubsApiException(parsed.message)
        }
        if (config.apiToken.isBlank()) {
            throw SubsApiException("未配置 API Token")
        }

        val builder = Request.Builder()
            .url("${parsed.origin}/api/ledger")
            .header("Authorization", "Bearer ${config.apiToken}")
            .header("Accept", "application/json")

        if (method == "PUT") {
            builder.put((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
        } else {
            builder.get()
        }

        val response = try {
            client.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw SubsApiException(BaseUrl.classifyNetworkError(e))
        }

        response.use { res ->
            val contentType = res.header("Content-Type").orEmpty().substringBefore(';').trim()
            val bodyText = res.body?.string().orEmpty()
            if (res.code >= 400) {
                val errEnv = runCatching {
                    subsJson.decodeFromString(SubsErrorEnvelope.serializer(), bodyText)
                }.getOrNull()
                if (res.code == 409) {
                    throw SubsApiException(
                        message = "云端数据已更新，请刷新后重试",
                        code = errEnv?.error?.code ?: "CONFLICT",
                        status = 409,
                        serverRev = errEnv?.rev,
                    )
                }
                val msg = errEnv?.error?.message?.takeIf { it.isNotBlank() }
                    ?: "请求失败（HTTP ${res.code}）"
                throw SubsApiException(
                    message = msg,
                    code = errEnv?.error?.code.orEmpty(),
                    status = res.code,
                )
            }
            HttpResult(status = res.code, contentType = contentType, body = bodyText)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal val subsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        internal fun parseLedger(text: String): SubsLedgerDoc =
            subsJson.decodeFromString(SubsLedgerDoc.serializer(), text)

        internal fun parsePutResponse(text: String): SubsPutResponse =
            subsJson.decodeFromString(SubsPutResponse.serializer(), text)
    }
}
