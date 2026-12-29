package cn.coppea.mytool.feature.ghpic

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

interface GhpicApi {
    suspend fun uploadImage(config: GhpicConfig, bytes: ByteArray, fileName: String): GhpicUploadResult
    suspend fun listImages(config: GhpicConfig): List<GhpicRemoteImage>
    suspend fun deleteImage(config: GhpicConfig, path: String, sha: String)
}

class GhpicClient(
    baseClient: OkHttpClient,
) : GhpicApi {
    private val uploadClient: OkHttpClient = baseClient.newBuilder()
        .callTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val opsClient: OkHttpClient = baseClient.newBuilder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class UploadBody(
        val message: String,
        val content: String,
        val branch: String,
    )

    @Serializable
    private data class DeleteBody(
        val message: String,
        val sha: String,
        val branch: String,
    )

    @Serializable
    internal data class ContentFileDto(
        val name: String = "",
        val path: String = "",
        val sha: String = "",
        val size: Long = 0L,
        val type: String = "",
    )

    @Serializable
    internal data class UploadResponseDto(
        val content: ContentFileDto? = null,
    )

    @Serializable
    internal data class GhErrorDto(
        val message: String = "",
    )

    override suspend fun uploadImage(
        config: GhpicConfig,
        bytes: ByteArray,
        fileName: String,
    ): GhpicUploadResult = withContext(Dispatchers.IO) {
        ensureReady(config)
        if (bytes.size > GhpicImageProcessor.MAX_RAW_BYTES) {
            throw GhpicApiException(GhpicImageProcessor.OVERSIZE_MESSAGE)
        }
        val dir = config.normalizedDir
        val path = if (dir.isNotEmpty()) "$dir/$fileName" else fileName
        val url = contentsUrl(config, path)
        val encoded = Base64.getEncoder().encodeToString(bytes)
        val payload = ghJson.encodeToString(
            UploadBody(
                message = "upload $fileName via app",
                content = encoded,
                branch = config.effectiveBranch,
            ),
        )

        val request = baseRequest(config, url)
            .put(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val (status, body) = execute(uploadClient, request)

        // Content-addressed duplicate: GitHub responds 422 requiring existing sha.
        if (status == 422 && SHA_REGEX.containsMatchIn(body)) {
            val existingSha = runCatching {
                val getReq = baseRequest(config, contentsUrl(config, path, config.effectiveBranch))
                    .get()
                    .build()
                val (getStatus, getBody) = execute(opsClient, getReq)
                if (getStatus in 200..299) parseContentFile(getBody).sha else ""
            }.getOrDefault("")
            return@withContext GhpicUploadResult(
                name = fileName,
                path = path,
                sha = existingSha,
                url = config.urlFor(path),
                size = bytes.size.toLong(),
                existed = true,
            )
        }

        if (status >= 300) throw mapError(status, body)

        val parsed = try {
            parseUploadResponse(body)
        } catch (_: Exception) {
            throw GhpicApiException("GitHub 返回的不是 JSON，上传结果未知，请下拉同步确认", status)
        }

        GhpicUploadResult(
            name = fileName,
            path = path,
            sha = parsed.content?.sha.orEmpty(),
            url = config.urlFor(path),
            size = bytes.size.toLong(),
            existed = false,
        )
    }

    override suspend fun listImages(config: GhpicConfig): List<GhpicRemoteImage> =
        withContext(Dispatchers.IO) {
            ensureReady(config)
            val dir = config.normalizedDir
            val pathPart = if (dir.isNotEmpty()) "/${GhpicUrls.encodePath(dir)}" else ""
            val url = "$GH_API/repos/${GhpicUrls.encodePathSegment(config.owner.trim())}/" +
                "${GhpicUrls.encodePathSegment(config.repo.trim())}/contents$pathPart" +
                "?ref=${GhpicUrls.encodePathSegment(config.effectiveBranch)}"

            val request = baseRequest(config, url).get().build()
            val (status, body) = execute(opsClient, request)

            if (status == 404) {
                throw GhpicApiException("目录不存在（检查仓库 / 分支 / 上传目录）", status)
            }
            if (status >= 300) {
                if (TOO_LARGE_REGEX.containsMatchIn(body)) {
                    throw GhpicApiException("目录超过 1000 个文件，GitHub 一次列不完", status)
                }
                throw mapError(status, body)
            }

            try {
                parseDirectoryListing(body)
            } catch (_: Exception) {
                throw GhpicApiException("仓库目录返回格式异常，请确认上传目录设置正确", status)
            }
        }

    override suspend fun deleteImage(
        config: GhpicConfig,
        path: String,
        sha: String,
    ) = withContext(Dispatchers.IO) {
        ensureReady(config)
        val payload = ghJson.encodeToString(
            DeleteBody(
                message = "delete $path via app",
                sha = sha,
                branch = config.effectiveBranch,
            ),
        )
        val request = baseRequest(config, contentsUrl(config, path))
            .delete(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val (status, body) = execute(opsClient, request)
        if (status >= 300) throw mapError(status, body)
    }

    private fun ensureReady(config: GhpicConfig) {
        if (!config.isReady) {
            throw GhpicApiException("请先在图传设置中填写 Token、用户名和仓库")
        }
    }

    private fun contentsUrl(config: GhpicConfig, path: String, ref: String? = null): String {
        val base = "$GH_API/repos/${GhpicUrls.encodePathSegment(config.owner.trim())}/" +
            "${GhpicUrls.encodePathSegment(config.repo.trim())}/contents/${GhpicUrls.encodePath(path)}"
        return if (!ref.isNullOrBlank()) {
            "$base?ref=${GhpicUrls.encodePathSegment(ref)}"
        } else {
            base
        }
    }

    private fun baseRequest(config: GhpicConfig, url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${config.token.trim()}")
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")

    private fun execute(client: OkHttpClient, request: Request): Pair<Int, String> {
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw GhpicApiException(BaseUrl.classifyNetworkError(e))
        }
        response.use { res ->
            return res.code to res.body?.string().orEmpty()
        }
    }

    private fun mapError(status: Int, body: String): GhpicApiException {
        val rawMsg = runCatching {
            ghJson.decodeFromString(GhErrorDto.serializer(), body).message
        }.getOrDefault("").ifBlank { "GitHub $status" }
        val message = when {
            status == 401 -> "GitHub Token 无效或已过期"
            status == 403 && RATE_LIMIT_REGEX.containsMatchIn(rawMsg) -> "GitHub API 限流，稍后再试"
            status == 404 -> "仓库、分支或目录不存在"
            else -> rawMsg
        }
        return GhpicApiException(message, status)
    }

    companion object {
        private const val GH_API = "https://api.github.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val SHA_REGEX = Regex("\\bsha\\b", RegexOption.IGNORE_CASE)
        private val RATE_LIMIT_REGEX = Regex("rate limit", RegexOption.IGNORE_CASE)
        private val TOO_LARGE_REGEX = Regex("1,000 files|too large", RegexOption.IGNORE_CASE)

        internal val ghJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        internal fun parseUploadResponse(text: String): UploadResponseDto =
            ghJson.decodeFromString(UploadResponseDto.serializer(), text)

        internal fun parseContentFile(text: String): ContentFileDto =
            ghJson.decodeFromString(ContentFileDto.serializer(), text)

        internal fun parseDirectoryListing(text: String): List<GhpicRemoteImage> {
            val dtos = ghJson.decodeFromString<List<ContentFileDto>>(text)
            return dtos
                .filter { it.type == "file" && GhpicUrls.isImageFileName(it.name) }
                .map {
                    GhpicRemoteImage(
                        name = it.name,
                        path = it.path,
                        sha = it.sha,
                        size = it.size,
                    )
                }
        }
    }
}
