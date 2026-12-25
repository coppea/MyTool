package cn.coppea.mytool.feature.gist

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

interface GistApi {
    suspend fun listGists(config: GistConfig, perPage: Int = 100): List<GistListItem>
    suspend fun getGist(config: GistConfig, gistId: String): GistDoc
    suspend fun saveFile(
        config: GistConfig,
        gistId: String,
        fileName: String,
        content: String,
        baseVersion: String,
        force: Boolean = false,
    ): GistDoc
}

/**
 * GitHub Gist API client targeting `https://api.github.com` exclusively.
 *
 * Intentionally avoids `github.com` and `gist.githubusercontent.com` (`raw_url`) so editing works
 * anywhere `api.github.com` is reachable. Enforces:
 * 1. <= 1 MB UTF-8 per-file limit before PATCH.
 * 2. Optimistic lock check via `history[0].version` unless `force = true`.
 */
class GistClient(
    baseClient: OkHttpClient,
    private val apiBase: String = GIST_API_BASE,
) : GistApi {
    private val readClient: OkHttpClient = baseClient.newBuilder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val writeClient: OkHttpClient = baseClient.newBuilder()
        .callTimeout(45, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    @Serializable
    internal data class GistFileDto(
        val filename: String = "",
        val content: String = "",
        val truncated: Boolean = false,
        @SerialName("raw_url") val rawUrl: String = "",
        val size: Long = 0L,
    )

    @Serializable
    internal data class GistHistoryDto(
        val version: String = "",
    )

    @Serializable
    internal data class GistDocDto(
        val id: String = "",
        val description: String? = null,
        val files: Map<String, GistFileDto> = emptyMap(),
        val history: List<GistHistoryDto> = emptyList(),
        @SerialName("updated_at") val updatedAt: String = "",
        val public: Boolean = false,
    )

    @Serializable
    internal data class GhErrorDto(
        val message: String = "",
    )

    override suspend fun listGists(config: GistConfig, perPage: Int): List<GistListItem> =
        withContext(Dispatchers.IO) {
            ensureToken(config)
            val safePerPage = perPage.coerceIn(1, 100)
            val request = baseRequest(config, "$apiBase/gists?per_page=$safePerPage")
                .get()
                .build()
            val (status, body) = execute(readClient, request)
            if (status >= 300) throw mapError(status, body, "读取 Gist 列表")
            try {
                parseGistList(body)
            } catch (_: Exception) {
                throw GistApiException("读取 Gist 列表：响应不是 JSON（HTTP $status），可能是网络中间层拦截", status)
            }
        }

    override suspend fun getGist(config: GistConfig, gistId: String): GistDoc =
        withContext(Dispatchers.IO) {
            ensureToken(config)
            val cleanId = GistRefs.parseGistRef(gistId)
            if (cleanId.isEmpty()) {
                throw GistApiException("Gist 地址或 ID 格式无法识别")
            }
            val request = baseRequest(config, "$apiBase/gists/$cleanId")
                .get()
                .build()
            val (status, body) = execute(readClient, request)
            if (status >= 300) throw mapError(status, body, "读取 Gist")
            try {
                parseGistDoc(body)
            } catch (_: Exception) {
                throw GistApiException("读取 Gist：响应不是 JSON（HTTP $status），可能是网络中间层拦截", status)
            }
        }

    override suspend fun saveFile(
        config: GistConfig,
        gistId: String,
        fileName: String,
        content: String,
        baseVersion: String,
        force: Boolean,
    ): GistDoc = withContext(Dispatchers.IO) {
        ensureToken(config)
        val cleanId = GistRefs.parseGistRef(gistId)
        if (cleanId.isEmpty()) {
            throw GistApiException("Gist 地址或 ID 格式无法识别")
        }
        val bytes = GistRefs.utf8ByteLength(content)
        if (bytes > GIST_MAX_FILE_BYTES) {
            val mb = GistRefs.formatBytes(bytes.toLong())
            throw GistApiException("内容 $mb 超过 GitHub API 单文件 1 MB 上限，请拆分文件")
        }

        if (!force && baseVersion.isNotBlank()) {
            val fresh = getGist(config, cleanId)
            if (fresh.version.isNotBlank() && fresh.version != baseVersion) {
                throw GistConflictException(fresh)
            }
        }

        val payloadObj = buildJsonObject {
            put("files", buildJsonObject {
                put(fileName, JsonObject(mapOf("content" to JsonPrimitive(content))))
            })
        }
        val payload = gistJson.encodeToString(JsonObject.serializer(), payloadObj)
        val request = baseRequest(config, "$apiBase/gists/$cleanId")
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val (status, body) = execute(writeClient, request)
        if (status >= 300) throw mapError(status, body, "保存")
        try {
            parseGistDoc(body)
        } catch (_: Exception) {
            throw GistApiException("保存：响应不是 JSON（HTTP $status），结果未知请刷新确认", status)
        }
    }

    private fun ensureToken(config: GistConfig) {
        if (!config.hasToken) {
            throw GistApiException("还没配置 GitHub Token")
        }
    }

    private fun baseRequest(config: GistConfig, url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${config.normalizedToken}")
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")

    private fun execute(client: OkHttpClient, request: Request): Pair<Int, String> {
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw GistApiException(BaseUrl.classifyNetworkError(e))
        }
        response.use { res ->
            return res.code to res.body?.string().orEmpty()
        }
    }

    private fun mapError(status: Int, body: String, action: String): GistApiException {
        val rawMsg = runCatching {
            gistJson.decodeFromString(GhErrorDto.serializer(), body).message
        }.getOrDefault("").ifBlank { "GitHub $status" }
        val message = when {
            status == 401 -> "GitHub Token 无效或已过期"
            status == 403 && RATE_LIMIT_RE.containsMatchIn(rawMsg) -> "GitHub API 限流，稍后再试"
            status == 404 -> "Gist 不存在，或这个 Token 没有访问权限"
            else -> rawMsg
        }
        return GistApiException("$action：$message", status)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val RATE_LIMIT_RE = Regex("rate limit", RegexOption.IGNORE_CASE)

        internal val gistJson = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
        }

        internal fun parseGistDoc(text: String): GistDoc {
            val dto = gistJson.decodeFromString(GistDocDto.serializer(), text)
            val files = dto.files.values.map {
                GistFile(
                    name = it.filename,
                    content = it.content,
                    truncated = it.truncated,
                    rawUrl = it.rawUrl,
                    size = it.size,
                )
            }.sortedBy { it.name.lowercase() }
            return GistDoc(
                id = dto.id,
                description = dto.description.orEmpty(),
                files = files,
                version = dto.history.firstOrNull()?.version.orEmpty(),
                updatedAt = dto.updatedAt,
            )
        }

        internal fun parseGistList(text: String): List<GistListItem> {
            val list = gistJson.decodeFromString<List<GistDocDto>>(text)
            return list.map { g ->
                GistListItem(
                    id = g.id,
                    description = g.description.orEmpty(),
                    files = g.files.values.map {
                        GistFileSummary(name = it.filename, size = it.size)
                    }.sortedBy { it.name.lowercase() },
                    updatedAt = g.updatedAt,
                    isPublic = g.public,
                )
            }
        }
    }
}
