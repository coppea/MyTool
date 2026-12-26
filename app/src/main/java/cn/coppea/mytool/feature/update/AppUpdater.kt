package cn.coppea.mytool.feature.update

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

sealed interface UpdateResult {
    data class Downloading(val tag: String) : UpdateResult
    data object Latest : UpdateResult
    data class Dev(val remoteTag: String) : UpdateResult
}

/**
 * Minimal manual updater for the public `coppea/MyTool` repository.
 * Resolves the latest release tag via the `releases/latest` 302 `Location` header (no API quota,
 * no JSON parsing, no token) and delegates APK download to Android's system [DownloadManager].
 */
class AppUpdater(
    private val context: Context,
    baseClient: OkHttpClient,
    val localTag: String,
    private val localVersionCode: Int,
    private val latestUrl: String = LATEST_RELEASE_URL,
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val lastDownloadId = AtomicLong(-1L)

    suspend fun checkAndDownload(): Result<UpdateResult> = withContext(Dispatchers.IO) {
        runCatching {
            val remoteTag = fetchLatestTag()
            val remoteBuild = tagToBuild(remoteTag)
                ?: error("暂无法识别远端版本：$remoteTag")
            val currentBuild = localBuild(localVersionCode, localTag)
                ?: return@runCatching UpdateResult.Dev(remoteTag)
            if (remoteBuild <= currentBuild) {
                return@runCatching UpdateResult.Latest
            }
            enqueueDownload(remoteTag)
            UpdateResult.Downloading(remoteTag)
        }
    }

    private fun fetchLatestTag(): String {
        val request = Request.Builder().url(latestUrl).get().build()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw IOException(BaseUrl.classifyNetworkError(e), e)
        }
        return response.use { res ->
            when {
                res.code in 300..399 -> parseTagFromLocation(res.header("Location"))
                    ?: error("未找到已发布的 Release")
                res.code == 404 -> error("未找到已发布的 Release")
                else -> error("GitHub 返回状态码 ${res.code}")
            }
        }
    }

    private fun enqueueDownload(tag: String) {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            ?: error("系统下载服务不可用")
        val prevId = lastDownloadId.get()
        if (prevId > 0L) {
            runCatching { dm.remove(prevId) }
        }
        val req = DownloadManager.Request(Uri.parse(downloadUrlFor(tag))).apply {
            setMimeType("application/vnd.android.package-archive")
            setTitle("MyTool $tag")
            setDescription("下载完成后点通知安装")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "mytool-$tag.apk")
        }
        lastDownloadId.set(dm.enqueue(req))
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://github.com/coppea/MyTool/releases/latest"
        const val DOWNLOAD_PREFIX = "https://github.com/coppea/MyTool/releases/download/"

        private val TAG_RE = Regex("^V(\\d+)\\.(\\d{2})$")
        private val LOCATION_TAG_RE = Regex(
            "^(?:https://github\\.com)?/coppea/MyTool/releases/tag/(V\\d+\\.\\d{2})(?:[?#].*)?$",
        )

        fun tagToBuild(tag: String): Int? {
            val m = TAG_RE.matchEntire(tag.trim()) ?: return null
            val major = m.groupValues[1].toIntOrNull() ?: return null
            val minor = m.groupValues[2].toIntOrNull() ?: return null
            if (major < 1) return null
            return (major - 1) * 100 + minor
        }

        fun localBuild(versionCode: Int, versionTag: String): Int? {
            if (versionCode <= 0) return null
            val expected = tagToBuild(versionTag) ?: return null
            if (expected != versionCode) return null
            if (versionCode == 1 && versionTag.trim() == "V1.00") return null
            return versionCode
        }

        fun parseTagFromLocation(location: String?): String? {
            val clean = location?.trim().orEmpty()
            return LOCATION_TAG_RE.matchEntire(clean)?.groupValues?.get(1)
        }

        fun downloadUrlFor(tag: String): String {
            val clean = tag.trim()
            require(TAG_RE.matches(clean)) { "非法版本标签：$tag" }
            return "$DOWNLOAD_PREFIX$clean/mytool-$clean.apk"
        }
    }
}
