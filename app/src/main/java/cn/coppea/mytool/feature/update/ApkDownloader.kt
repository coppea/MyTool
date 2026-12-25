package cn.coppea.mytool.feature.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment

interface ApkDownloader {
    fun enqueue(url: String, token: String = "", fileName: String, replaceId: Long?): Result<Long>
    fun queryStatus(downloadId: Long, tag: String): ApkDownloadStatus
    fun openSystemDownloads(): Boolean
}

/**
 * Delegates APK downloads strictly to Android's system [DownloadManager] targeting public
 * `DIRECTORY_DOWNLOADS` with `VISIBILITY_VISIBLE_NOTIFY_COMPLETED`.
 *
 * Deliberately requires NO `REQUEST_INSTALL_PACKAGES`, NO `WRITE_EXTERNAL_STORAGE`,
 * NO `FileProvider`, and NO completion receiver/install Intent. The user opens the APK from the
 * system notification or Downloads app so installation is attributed to the system UI.
 */
class SystemApkDownloader(
    private val context: Context,
) : ApkDownloader {

    override fun enqueue(
        url: String,
        token: String,
        fileName: String,
        replaceId: Long?,
    ): Result<Long> = runCatching {
        val cleanUrl = url.trim()
        val cleanToken = token.trim()
        val cleanName = fileName.trim()

        require(UpdateLogic.isValidDownloadUrl(cleanUrl)) { "下载地址不合法" }
        require(
            cleanName.isNotEmpty() &&
                !cleanName.contains("/") &&
                !cleanName.contains("\\") &&
                !cleanName.contains("..") &&
                cleanName.endsWith(".apk"),
        ) { "文件名不合法（必须是 .apk）" }

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            ?: error("系统下载服务不可用")

        // Remove the previous download task for dedup so Downloads does not accumulate `-1.apk` copies.
        if (replaceId != null && replaceId > 0L) {
            runCatching { dm.remove(replaceId) }
        }

        val req = DownloadManager.Request(Uri.parse(cleanUrl)).apply {
            if (cleanUrl.startsWith(UPDATE_ALLOWED_ASSET_PREFIX)) {
                if (cleanToken.isNotEmpty()) {
                    addRequestHeader("Authorization", "Bearer $cleanToken")
                }
                addRequestHeader("Accept", "application/octet-stream")
            }
            setMimeType("application/vnd.android.package-archive")
            setTitle("MyTool 更新包")
            setDescription("下载完成后点通知打开安装")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, cleanName)
        }
        dm.enqueue(req)
    }

    override fun queryStatus(downloadId: Long, tag: String): ApkDownloadStatus {
        if (downloadId <= 0L) {
            return ApkDownloadStatus(downloadId = -1L, tag = tag, phase = ApkDownloadPhase.IDLE)
        }
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            ?: return ApkDownloadStatus(downloadId = downloadId, tag = tag, phase = ApkDownloadPhase.UNKNOWN)

        return runCatching {
            val query = DownloadManager.Query().setFilterById(downloadId)
            dm.query(query)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    return@runCatching ApkDownloadStatus(
                        downloadId = downloadId,
                        tag = tag,
                        phase = ApkDownloadPhase.UNKNOWN,
                    )
                }
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val downloadedIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)

                val rawStatus = if (statusIdx >= 0) cursor.getInt(statusIdx) else -1
                val bytesDownloaded = if (downloadedIdx >= 0) cursor.getLong(downloadedIdx) else 0L
                val bytesTotal = if (totalIdx >= 0) cursor.getLong(totalIdx) else 0L
                val rawReason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else 0

                val phase = when (rawStatus) {
                    DownloadManager.STATUS_PENDING -> ApkDownloadPhase.PENDING
                    DownloadManager.STATUS_RUNNING -> ApkDownloadPhase.RUNNING
                    DownloadManager.STATUS_PAUSED -> ApkDownloadPhase.PAUSED
                    DownloadManager.STATUS_SUCCESSFUL -> ApkDownloadPhase.SUCCESSFUL
                    DownloadManager.STATUS_FAILED -> ApkDownloadPhase.FAILED
                    else -> ApkDownloadPhase.UNKNOWN
                }
                val reason = if (phase == ApkDownloadPhase.FAILED) mapFailureReason(rawReason) else ""
                ApkDownloadStatus(
                    downloadId = downloadId,
                    tag = tag,
                    phase = phase,
                    bytesDownloaded = bytesDownloaded.coerceAtLeast(0L),
                    bytesTotal = bytesTotal.coerceAtLeast(0L),
                    reason = reason,
                )
            } ?: ApkDownloadStatus(downloadId = downloadId, tag = tag, phase = ApkDownloadPhase.UNKNOWN)
        }.getOrElse {
            ApkDownloadStatus(downloadId = downloadId, tag = tag, phase = ApkDownloadPhase.UNKNOWN)
        }
    }

    override fun openSystemDownloads(): Boolean {
        val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun mapFailureReason(reason: Int): String = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "存储空间不足"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "找不到存储目录"
        DownloadManager.ERROR_CANNOT_RESUME -> "无法断点续传，请重新下载"
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "文件已存在"
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "网络传输中断"
        401 -> "Token 无效或已过期"
        404 -> "安装包不存在或已清理"
        else -> "下载失败（错误码 $reason）"
    }
}
