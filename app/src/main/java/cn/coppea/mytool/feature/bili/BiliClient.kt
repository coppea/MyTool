package cn.coppea.mytool.feature.bili

import cn.coppea.mytool.core.network.BaseUrl
import cn.coppea.mytool.core.network.HttpClientFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

interface BiliApi {
    suspend fun resolveShortUrl(shortUrl: String): Result<BiliRef>
    suspend fun submitAsync(config: BiliConfig, bv: String, p: Int, skipAi: Boolean): Result<BiliSubmitOutcome>
    suspend fun fetchSummaryStream(
        config: BiliConfig,
        bv: String,
        p: Int,
        skipAi: Boolean,
        onStage: (String) -> Unit,
    ): Result<BiliSummaryResult>
    suspend fun fetchStatus(config: BiliConfig, tasks: List<BiliTask>): Result<BiliStatusResponse>
    suspend fun checkBackendLogin(config: BiliConfig): Result<BiliLoginCheck>
}

class BiliClient(
    private val httpClient: OkHttpClient,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : BiliApi {
    private val sseClient: OkHttpClient = HttpClientFactory.createSseClient(httpClient)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun newConversationId(): String {
        val ts = nowMs().toString(36)
        val suffix = Random.nextInt(0x100000, 0xFFFFFF).toString(36)
        return "bili$ts$suffix"
    }

    private fun summarizeEndpoint(config: BiliConfig): String {
        val base = config.normalizedBase
        if (base.isEmpty()) {
            throw IllegalStateException(BaseUrl.errorText(config.base).ifBlank { "未配置总结服务地址" })
        }
        return "$base/summarize"
    }

    private fun buildPostRequest(url: String, body: JsonObject): Request = Request.Builder()
        .url(url)
        .header("Content-Type", "application/json")
        .header("makers-conversation-id", newConversationId())
        .post(body.toString().toRequestBody(jsonMediaType))
        .build()

    private suspend fun <T> executeCancellable(call: Call, block: (Response) -> T): T = withContext(Dispatchers.IO) {
        val handle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                coroutineContext.ensureActive()
                block(response)
            }
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            throw e
        } finally {
            handle?.dispose()
        }
    }

    private fun readUtf8Bounded(response: Response, maxBytes: Int = 65_536): String {
        val stream = response.body?.byteStream() ?: return ""
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = stream.read(buf, 0, minOf(buf.size, remaining))
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    override suspend fun resolveShortUrl(shortUrl: String): Result<BiliRef> {
        val direct = BiliRefs.refOf(shortUrl)
        if (direct.bv.isNotEmpty()) return Result.success(direct)
        val target = BiliRefs.extractFirstShortUrl(shortUrl)
            ?: return Result.failure(IllegalArgumentException("未识别到短链"))
        return try {
            val request = Request.Builder().url(target).get().build()
            executeCancellable(httpClient.newCall(request)) { response ->
                val finalUrl = response.request.url.toString()
                val fromUrl = BiliRefs.refOf(finalUrl)
                if (fromUrl.bv.isNotEmpty()) return@executeCancellable Result.success(fromUrl)
                val body = readUtf8Bounded(response)
                val fromBody = BiliRefs.refOf(body)
                if (fromBody.bv.isNotEmpty()) return@executeCancellable Result.success(fromBody)
                Result.failure(IllegalStateException("短链解析失败，请复制完整 B 站链接"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BaseUrl.classifyNetworkError(e).let {
                if (it == "请求超时") "短链打开超时，请稍后重试" else "短链打不开：$it"
            }))
        }
    }

    override suspend fun submitAsync(
        config: BiliConfig,
        bv: String,
        p: Int,
        skipAi: Boolean,
    ): Result<BiliSubmitOutcome> = try {
        val endpoint = summarizeEndpoint(config)
        val payload = buildJsonObject {
            put("url", bv)
            put("p", p.coerceAtLeast(1))
            put("token", config.apiToken)
            put("skip_ai_subtitle", skipAi)
            put("async", true)
        }
        executeCancellable(httpClient.newCall(buildPostRequest(endpoint, payload))) { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return@executeCancellable Result.failure(IllegalStateException(parseHttpError(response.code, bodyText)))
            }
            BiliRefs.tupleError(bodyText)?.let {
                return@executeCancellable Result.failure(IllegalStateException(it))
            }
            val trimmed = bodyText.trimStart()
            if (trimmed.startsWith('{')) {
                val obj = json.parseToJsonElement(trimmed).jsonObject
                obj.stringOrNull("error")?.takeIf { it.isNotBlank() }?.let {
                    return@executeCancellable Result.failure(IllegalStateException(it))
                }
                if (obj.boolOrNull("accepted") == true) {
                    val summary = obj.stringOrNull("summary").orEmpty()
                    if (summary.isNotEmpty()) {
                        val result = parseAsyncCachedResult(obj, bv, p, nowMs())
                        return@executeCancellable Result.success(
                            BiliSubmitOutcome(
                                accepted = true,
                                running = false,
                                result = result,
                                bv = result.bv,
                                p = result.p,
                            ),
                        )
                    }
                    return@executeCancellable Result.success(
                        BiliSubmitOutcome(
                            accepted = true,
                            running = true,
                            duplicate = obj.boolOrNull("duplicate") == true,
                            stage = obj.stringOrNull("stage").orEmpty().ifBlank { "已受理" },
                            bv = obj.stringOrNull("bv").orEmpty().ifBlank { bv },
                            p = obj.intOrNull("p") ?: p.coerceAtLeast(1),
                        ),
                    )
                }
            }
            // Fallback for older SSE-only backends ignoring async=true
            val events = parseSseEvents(bodyText)
            val result = buildResultFromEvents(events, bv, p, nowMs())
            Result.success(
                BiliSubmitOutcome(
                    accepted = true,
                    running = false,
                    result = result,
                    bv = result.bv,
                    p = result.p,
                ),
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Result.failure(IllegalStateException(friendlyNetworkError(e)))
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun fetchSummaryStream(
        config: BiliConfig,
        bv: String,
        p: Int,
        skipAi: Boolean,
        onStage: (String) -> Unit,
    ): Result<BiliSummaryResult> = try {
        val endpoint = summarizeEndpoint(config)
        val payload = buildJsonObject {
            put("url", bv)
            put("p", p.coerceAtLeast(1))
            put("token", config.apiToken)
            put("skip_ai_subtitle", skipAi)
        }
        executeCancellable(sseClient.newCall(buildPostRequest(endpoint, payload))) { response ->
            val body = response.body
                ?: return@executeCancellable Result.failure(IllegalStateException("服务未返回内容"))
            if (!response.isSuccessful) {
                val errText = body.string()
                return@executeCancellable Result.failure(IllegalStateException(parseHttpError(response.code, errText)))
            }
            val source = body.source()
            val rawBuffer = StringBuilder()
            val events = ArrayList<JsonObject>()
            val eventLines = ArrayList<String>()
            var isJsonOrTuple = false

            while (true) {
                val line = source.readUtf8Line() ?: break
                val trimmedLine = line.trim()
                if (rawBuffer.isEmpty() && trimmedLine.isNotEmpty()) {
                    if (trimmedLine.startsWith('[') || trimmedLine.startsWith('{')) {
                        isJsonOrTuple = true
                    }
                }
                if (isJsonOrTuple) {
                    rawBuffer.append(line).append('\n')
                    continue
                }
                if (trimmedLine.isEmpty()) {
                    flushEventLines(eventLines, events, onStage)
                    eventLines.clear()
                } else if (trimmedLine.startsWith("data:")) {
                    eventLines.add(trimmedLine.substring(5).trim())
                }
            }
            if (isJsonOrTuple) {
                val full = rawBuffer.toString().trim()
                BiliRefs.tupleError(full)?.let {
                    return@executeCancellable Result.failure(IllegalStateException(it))
                }
                val obj = runCatching { json.parseToJsonElement(full).jsonObject }.getOrNull()
                obj?.stringOrNull("error")?.takeIf { it.isNotBlank() }?.let {
                    return@executeCancellable Result.failure(IllegalStateException(it))
                }
                return@executeCancellable Result.failure(IllegalStateException("服务未返回总结流"))
            }
            if (eventLines.isNotEmpty()) {
                flushEventLines(eventLines, events, onStage)
            }
            Result.success(buildResultFromEvents(events, bv, p, nowMs()))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Result.failure(IllegalStateException(friendlyNetworkError(e)))
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun fetchStatus(config: BiliConfig, tasks: List<BiliTask>): Result<BiliStatusResponse> = try {
        val endpoint = summarizeEndpoint(config)
        val seen = HashSet<String>()
        val refs = ArrayList<String>()
        for (task in tasks) {
            val label = BiliRefs.labelOf(task.bv, task.p)
            if (seen.add(label)) {
                refs.add(label)
                if (refs.size >= 50) break
            }
        }
        val payload = buildJsonObject {
            put("status", buildJsonArray { refs.forEach { add(JsonPrimitive(it)) } })
            put("token", config.apiToken)
        }
        executeCancellable(httpClient.newCall(buildPostRequest(endpoint, payload))) { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return@executeCancellable Result.failure(IllegalStateException(parseHttpError(response.code, text)))
            }
            BiliRefs.tupleError(text)?.let {
                return@executeCancellable Result.failure(IllegalStateException(it))
            }
            val obj = json.parseToJsonElement(text).jsonObject
            obj.stringOrNull("error")?.takeIf { it.isNotBlank() }?.let {
                return@executeCancellable Result.failure(IllegalStateException(it))
            }
            val sessdataConfigured = obj.boolOrNull("sessdata_configured")
            val sessdataExpired = obj.boolOrNull("sessdata_expired") == true
            val arr = obj["items"] as? JsonArray
                ?: return@executeCancellable Result.success(
                    BiliStatusResponse(
                        items = emptyList(),
                        sessdataConfigured = sessdataConfigured,
                        sessdataExpired = sessdataExpired,
                    ),
                )
            val items = arr.mapNotNull { el ->
                val item = el as? JsonObject ?: return@mapNotNull null
                val bv = item.stringOrNull("bv")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                BiliStatusItem(
                    bv = bv,
                    p = item.intOrNull("p") ?: 1,
                    state = item.stringOrNull("state").orEmpty().ifBlank { BiliTaskState.MISSING },
                    stage = item.stringOrNull("stage").orEmpty(),
                    title = item.stringOrNull("title").orEmpty(),
                    imaOk = item.boolOrNull("ima_ok"),
                    error = item.stringOrNull("error").orEmpty(),
                )
            }
            Result.success(
                BiliStatusResponse(
                    items = items,
                    sessdataConfigured = sessdataConfigured,
                    sessdataExpired = sessdataExpired,
                ),
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Result.failure(IllegalStateException(friendlyNetworkError(e)))
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun checkBackendLogin(config: BiliConfig): Result<BiliLoginCheck> = try {
        val endpoint = summarizeEndpoint(config)
        val payload = buildJsonObject {
            put("check", "login")
            put("token", config.apiToken)
        }
        executeCancellable(httpClient.newCall(buildPostRequest(endpoint, payload))) { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return@executeCancellable Result.failure(IllegalStateException(parseHttpError(response.code, text)))
            }
            BiliRefs.tupleError(text)?.let {
                return@executeCancellable Result.failure(IllegalStateException(it))
            }
            val obj = json.parseToJsonElement(text).jsonObject
            obj.stringOrNull("error")?.takeIf { it.isNotBlank() }?.let {
                return@executeCancellable Result.failure(IllegalStateException(it))
            }
            Result.success(
                BiliLoginCheck(
                    ok = obj.boolOrNull("ok") == true,
                    configured = obj.boolOrNull("configured") ?: true,
                    expired = obj.boolOrNull("expired") == true,
                    name = obj.stringOrNull("name").orEmpty(),
                    reason = obj.stringOrNull("reason").orEmpty(),
                ),
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Result.failure(IllegalStateException(friendlyNetworkError(e)))
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun flushEventLines(
        dataLines: List<String>,
        out: MutableList<JsonObject>,
        onStage: (String) -> Unit,
    ) {
        if (dataLines.isEmpty()) return
        val payload = dataLines.joinToString("\n").trim()
        if (payload.isEmpty() || payload == "[DONE]") return
        val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return
        val type = obj.stringOrNull("type") ?: return
        out.add(obj)
        if (type == "tool_call" || type == "tool_result") {
            obj.stringOrNull("name")?.takeIf { it.isNotBlank() }?.let { name ->
                onStage(name)
            }
        }
    }

    private fun parseHttpError(code: Int, bodyText: String): String {
        val msg = runCatching {
            json.parseToJsonElement(bodyText).jsonObject.stringOrNull("error")
        }.getOrNull()
        return msg?.takeIf { it.isNotBlank() } ?: "请求失败（HTTP $code）"
    }

    private fun friendlyNetworkError(error: IOException): String {
        val base = BaseUrl.classifyNetworkError(error)
        return if (base == "请求超时") {
            "等待超时，首次处理长视频较慢，请稍后刷新状态"
        } else {
            base
        }
    }

    companion object {
        private val PARSER = Json { ignoreUnknownKeys = true; isLenient = true }

        fun parseSseEvents(rawText: String): List<JsonObject> {
            val out = ArrayList<JsonObject>()
            val norm = rawText.replace("\r\n", "\n").replace('\r', '\n')
            for (block in norm.split(Regex("\n{2,}"))) {
                val dataLines = block.split('\n')
                    .map { it.trimStart() }
                    .filter { it.startsWith("data:") }
                    .map { it.substring(5).trim() }
                if (dataLines.isEmpty()) continue
                val payload = dataLines.joinToString("\n").trim()
                if (payload.isEmpty() || payload == "[DONE]") continue
                val obj = runCatching { PARSER.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
                if (obj.stringOrNull("type") != null) {
                    out.add(obj)
                }
            }
            return out
        }

        fun buildResultFromEvents(
            events: List<JsonObject>,
            bv: String,
            p: Int,
            nowMs: Long,
        ): BiliSummaryResult {
            if (events.isEmpty()) {
                throw IllegalStateException("服务未返回有效内容，请确认服务地址")
            }
            val errContent = events.lastOrNull { it.stringOrNull("type") == "error_message" }
                ?.stringOrNull("content")
                .orEmpty()
            val summary = events.lastOrNull { it.stringOrNull("type") == "ai_response" }
                ?.stringOrNull("content")
                .orEmpty()
            if (summary.isEmpty()) {
                if (errContent.isNotEmpty()) {
                    throw IllegalStateException(errContent.take(200))
                }
                throw IllegalStateException("未拿到总结正文，请重试")
            }
            val usage = events.lastOrNull { it.stringOrNull("type") == "usage" } ?: JsonObject(emptyMap())
            val stages = events
                .filter {
                    val t = it.stringOrNull("type")
                    t == "tool_call" || t == "tool_result"
                }
                .mapNotNull { it.stringOrNull("name") }

            val sessdataExpired = usage.boolOrNull("sessdata_expired") == true
            val subtitleStatus = when {
                sessdataExpired || "登录态失效" in stages -> "expired"
                "命中字幕" in stages -> "hit"
                "字幕不可用" in stages -> "miss"
                else -> ""
            }
            val sourceRaw = usage.stringOrNull("source").orEmpty()
            val source = if (sourceRaw == "subtitle" || sourceRaw == "asr") sourceRaw else ""
            val imaObj = usage["ima"] as? JsonObject
            val chars = usage.intOrNull("input_tokens") ?: 0
            val totalChars = usage.intOrNull("total_chars") ?: chars
            val coveredChars = usage.intOrNull("covered_chars") ?: totalChars

            return BiliSummaryResult(
                bv = bv,
                p = usage.intOrNull("p") ?: p.coerceAtLeast(1),
                title = usage.stringOrNull("title").orEmpty(),
                summary = summary,
                warning = errContent.take(200),
                chars = chars,
                summaryChars = usage.intOrNull("output_tokens") ?: summary.length,
                cached = "命中总结" in stages,
                subtitleStatus = subtitleStatus,
                source = source,
                subtitleAi = usage.boolOrNull("subtitle_ai"),
                parts = usage.intOrNull("parts") ?: 1,
                imaOk = imaObj?.boolOrNull("ok"),
                imaMsg = imaObj?.stringOrNull("msg").orEmpty(),
                truncated = usage.boolOrNull("truncated") == true,
                totalChars = totalChars,
                coveredChars = coveredChars,
                coveredSec = usage.intOrNull("covered_sec") ?: 0,
                inputLimit = usage.intOrNull("input_limit") ?: 0,
                stale = usage.boolOrNull("stale") == true,
                outputTruncated = usage.boolOrNull("output_truncated") == true,
                uploader = usage.stringOrNull("uploader").orEmpty(),
                duration = usage.intOrNull("duration") ?: 0,
                pubdate = usage.longOrNull("pubdate") ?: 0L,
                model = usage.stringOrNull("model").orEmpty(),
                at = nowMs,
            )
        }

        internal fun parseAsyncCachedResult(
            obj: JsonObject,
            fallbackBv: String,
            fallbackP: Int,
            nowMs: Long,
        ): BiliSummaryResult {
            val summary = obj.stringOrNull("summary").orEmpty()
            val imaObj = obj["ima"] as? JsonObject
            val srcRaw = obj.stringOrNull("source").orEmpty()
            val chars = obj.intOrNull("chars") ?: 0
            val sessdataExpired = obj.boolOrNull("sessdata_expired") == true
            return BiliSummaryResult(
                bv = obj.stringOrNull("bv").orEmpty().ifBlank { fallbackBv },
                p = obj.intOrNull("p") ?: fallbackP.coerceAtLeast(1),
                title = obj.stringOrNull("title").orEmpty(),
                summary = summary,
                warning = obj.stringOrNull("warning").orEmpty().take(200),
                chars = chars,
                summaryChars = obj.intOrNull("summary_chars") ?: summary.length,
                cached = obj.boolOrNull("cached") != false,
                subtitleStatus = if (sessdataExpired) "expired" else "",
                source = if (srcRaw == "subtitle" || srcRaw == "asr") srcRaw else "",
                subtitleAi = obj.boolOrNull("subtitle_ai"),
                parts = obj.intOrNull("parts") ?: 1,
                imaOk = imaObj?.boolOrNull("ok"),
                imaMsg = imaObj?.stringOrNull("msg").orEmpty(),
                truncated = obj.boolOrNull("truncated") == true,
                totalChars = obj.intOrNull("total_chars") ?: chars,
                coveredChars = obj.intOrNull("covered_chars") ?: chars,
                coveredSec = obj.intOrNull("covered_sec") ?: 0,
                inputLimit = obj.intOrNull("input_limit") ?: 0,
                stale = obj.boolOrNull("stale") == true,
                outputTruncated = obj.boolOrNull("output_truncated") == true,
                uploader = obj.stringOrNull("uploader").orEmpty(),
                duration = obj.intOrNull("duration") ?: 0,
                pubdate = obj.longOrNull("pubdate") ?: 0L,
                model = obj.stringOrNull("model").orEmpty(),
                at = nowMs,
            )
        }

        private fun JsonObject.stringOrNull(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        private fun JsonObject.boolOrNull(key: String): Boolean? =
            (this[key] as? JsonPrimitive)?.booleanOrNull

        private fun JsonObject.intOrNull(key: String): Int? {
            val prim = this[key] as? JsonPrimitive ?: return null
            return prim.intOrNull ?: prim.doubleOrNull?.toInt()
        }

        private fun JsonObject.longOrNull(key: String): Long? {
            val prim = this[key] as? JsonPrimitive ?: return null
            return prim.longOrNull ?: prim.doubleOrNull?.toLong()
        }
    }
}
