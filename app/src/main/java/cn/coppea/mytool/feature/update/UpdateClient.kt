package cn.coppea.mytool.feature.update

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

interface UpdateApi {
    suspend fun fetchLatestRelease(token: String): ReleaseInfo
}

/**
 * Fetches the latest GitHub Release for `coppea/MyTool` directly via `api.github.com`.
 * Because the repository is private, a read-only token scoped to `Contents: Read-only` is required.
 */
class UpdateClient(
    baseClient: OkHttpClient,
    private val releaseUrl: String = UPDATE_RELEASE_API,
) : UpdateApi {
    private val client: OkHttpClient = baseClient.newBuilder()
        .callTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class GhErrorDto(
        val message: String = "",
    )

    override suspend fun fetchLatestRelease(token: String): ReleaseInfo = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            throw UpdateApiException("请先配置 GitHub 只读 Token", 401)
        }
        val request = Request.Builder()
            .url(releaseUrl)
            .header("Authorization", "Bearer $cleanToken")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .get()
            .build()

        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw UpdateApiException(BaseUrl.classifyNetworkError(e))
        }

        val (status, body) = response.use { res ->
            res.code to res.body?.string().orEmpty()
        }

        if (status >= 300) {
            val rawMsg = runCatching {
                UpdateLogic.json.decodeFromString(GhErrorDto.serializer(), body).message
            }.getOrDefault("").ifBlank { "GitHub $status" }
            val message = when {
                status == 401 -> "Token 无效或已过期"
                status == 403 && RATE_LIMIT_RE.containsMatchIn(rawMsg) -> "GitHub API 限流，稍后再试"
                status == 404 -> "未找到 Release，或 Token 缺少该私有仓库读取权限"
                else -> rawMsg
            }
            throw UpdateApiException(message, status)
        }

        UpdateLogic.parseRelease(body)
    }

    private companion object {
        val RATE_LIMIT_RE = Regex("rate limit", RegexOption.IGNORE_CASE)
    }
}
