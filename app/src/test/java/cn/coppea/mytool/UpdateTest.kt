package cn.coppea.mytool

import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.feature.update.ApkDownloadPhase
import cn.coppea.mytool.feature.update.ApkDownloadStatus
import cn.coppea.mytool.feature.update.ApkDownloader
import cn.coppea.mytool.feature.update.AutoDownloadAction
import cn.coppea.mytool.feature.update.ReleaseInfo
import cn.coppea.mytool.feature.update.UPDATE_ALLOWED_ASSET_PREFIX
import cn.coppea.mytool.feature.update.UPDATE_ALLOWED_DOWNLOAD_PREFIX
import cn.coppea.mytool.feature.update.UpdateApi
import cn.coppea.mytool.feature.update.UpdateApiException
import cn.coppea.mytool.feature.update.UpdateLocalPrefs
import cn.coppea.mytool.feature.update.UpdateLogic
import cn.coppea.mytool.feature.update.UpdateStore
import cn.coppea.mytool.feature.update.UpdateVerdict
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {

    @Test
    fun tagToBuildLocalBuildAndVerdictMatchCiFormula() {
        assertEquals(1, UpdateLogic.tagToBuild("V1.01"))
        assertEquals(31, UpdateLogic.tagToBuild("V1.31"))
        assertEquals(319, UpdateLogic.tagToBuild("V4.19"))
        assertNull(UpdateLogic.tagToBuild("1.31"))
        assertNull(UpdateLogic.tagToBuild("V0.01"))
        assertNull(UpdateLogic.tagToBuild("V1.5"))

        // Local dev default V1.00 / 1 returns null
        assertNull(UpdateLogic.localBuild(1, "V1.00"))
        assertEquals(31, UpdateLogic.localBuild(31, "V1.31"))
        assertNull(UpdateLogic.localBuild(32, "V1.31"))

        assertEquals(UpdateVerdict.DEV, UpdateLogic.verdict(null, 31))
        assertEquals(UpdateVerdict.UNKNOWN, UpdateLogic.verdict(31, null))
        assertEquals(UpdateVerdict.AVAILABLE, UpdateLogic.verdict(31, 32))
        assertEquals(UpdateVerdict.LATEST, UpdateLogic.verdict(31, 31))
        assertEquals(UpdateVerdict.LOCAL_NEWER, UpdateLogic.verdict(32, 31))
    }

    @Test
    fun parseUpdateMetaAndReleaseValidateMetadataAndAssetOrigin() {
        val digest = "a".repeat(64)
        val validBody = """
            自动构建的签名 Release APK。<br/>build-sha: abcdef123456<br/><!-- update-meta:{"v":1,"versionCode":32,"tag":"V1.32","apk":"mytool-V1.32.apk","size":12345678,"sha256":"$digest","packageName":"cn.coppea.mytool","buildSha":"abcdef123456"} -->
        """.trimIndent()

        val meta = UpdateLogic.parseUpdateMeta(validBody)
        assertNotNull(meta)
        assertEquals(32, meta?.versionCode)
        assertEquals(12345678L, meta?.size)
        assertEquals(digest, meta?.sha256)

        // Mismatched tag vs versionCode must be ignored (returns null)
        val badBody = """<!-- update-meta:{"v":1,"versionCode":99,"tag":"V1.32","size":1} -->"""
        assertNull(UpdateLogic.parseUpdateMeta(badBody))

        // Valid release with metadata and browser_download_url preferred over API asset url
        val releaseJson = """
            {
              "tag_name": "V1.32",
              "published_at": "2026-12-25T12:00:00Z",
              "body": ${'"'}${validBody.replace("\"", "\\\"")}${'"'},
              "assets": [
                {
                  "name": "mytool-V1.32.apk",
                  "url": "${UPDATE_ALLOWED_ASSET_PREFIX}releases/assets/42",
                  "browser_download_url": "${UPDATE_ALLOWED_DOWNLOAD_PREFIX}V1.32/mytool-V1.32.apk",
                  "size": 999
                }
              ]
            }
        """.trimIndent()
        val rel = UpdateLogic.parseRelease(releaseJson)
        assertEquals("V1.32", rel.tag)
        assertEquals(32, rel.versionCode)
        assertEquals("${UPDATE_ALLOWED_DOWNLOAD_PREFIX}V1.32/mytool-V1.32.apk", rel.assetUrl)
        assertEquals(12345678L, rel.size)
        assertEquals("abcdef123456", rel.buildSha)

        // Fallback when meta and browser_download_url are missing (uses API asset url)
        val fallbackJson = """
            {
              "tag_name": "V1.35",
              "body": "plain release notes",
              "assets": [
                {"name": "mytool-V1.35.apk", "url": "${UPDATE_ALLOWED_ASSET_PREFIX}releases/assets/77", "size": 4567}
              ]
            }
        """.trimIndent()
        val fallback = UpdateLogic.parseRelease(fallbackJson)
        assertEquals(35, fallback.versionCode)
        assertEquals("${UPDATE_ALLOWED_ASSET_PREFIX}releases/assets/77", fallback.assetUrl)
        assertEquals(4567L, fallback.size)
        assertEquals("", fallback.sha256)

        // Legacy fallback when only mytool-latest.apk is present
        val legacyJson = """
            {
              "tag_name": "V1.34",
              "body": "legacy release",
              "assets": [
                {"name": "mytool-latest.apk", "url": "${UPDATE_ALLOWED_ASSET_PREFIX}releases/assets/55", "size": 3456}
              ]
            }
        """.trimIndent()
        val legacy = UpdateLogic.parseRelease(legacyJson)
        assertEquals(34, legacy.versionCode)
        assertEquals(3456L, legacy.size)

        // Reject untrusted asset host for both browser_download_url and url
        val evilJson = """
            {
              "tag_name": "V1.32",
              "assets": [
                {"name": "mytool-latest.apk", "url": "https://evil.example.com/app.apk", "size": 1}
              ]
            }
        """.trimIndent()
        assertTrue(runCatching { UpdateLogic.parseRelease(evilJson) }.isFailure)

        val evilBrowserUrlJson = """
            {
              "tag_name": "V1.32",
              "assets": [
                {
                  "name": "mytool-V1.32.apk",
                  "url": "${UPDATE_ALLOWED_ASSET_PREFIX}releases/assets/42",
                  "browser_download_url": "https://evil.example.com/mytool-V1.32.apk",
                  "size": 1
                }
              ]
            }
        """.trimIndent()
        assertTrue(runCatching { UpdateLogic.parseRelease(evilBrowserUrlJson) }.isFailure)

        assertEquals("mytool-V1.32.apk", UpdateLogic.safeApkFileName("V1.32"))
        assertEquals("mytool-V1.32.apk", UpdateLogic.safeApkFileName("../V1.32/"))
        assertTrue(UpdateLogic.isValidDownloadUrl("${UPDATE_ALLOWED_DOWNLOAD_PREFIX}V1.32/mytool-V1.32.apk"))
        assertTrue(UpdateLogic.isValidDownloadUrl("${UPDATE_ALLOWED_ASSET_PREFIX}releases/assets/42"))
        assertFalse(UpdateLogic.isValidDownloadUrl("https://api.github.com/repos/other/repo/assets/1"))
        assertFalse(UpdateLogic.isValidDownloadUrl("https://github.com/other/repo/releases/download/V1.32/app.apk"))
    }

    @Test
    fun storeHandlesAuthErrorsStartupSilentCheckAndDownloadDedup() = runTest {
        val secrets = InMemorySecretStore()
        val prefs = InMemoryPrefs()
        var nextError: Throwable? = null
        var remoteRelease = ReleaseInfo(
            tag = "V1.32",
            versionCode = 32,
            assetUrl = "${UPDATE_ALLOWED_DOWNLOAD_PREFIX}V1.32/mytool-V1.32.apk",
            size = 10_000_000L,
        )
        var lastToken = "unset"
        val fakeApi = object : UpdateApi {
            override suspend fun fetchLatestRelease(token: String): ReleaseInfo {
                lastToken = token
                nextError?.let { throw it }
                return remoteRelease
            }
        }
        var lastReplaceId: Long? = null
        var enqueueCount = 0L
        var lastDownloadToken = "unset"
        val fakeDownloader = object : ApkDownloader {
            override fun enqueue(url: String, token: String, fileName: String, replaceId: Long?): Result<Long> {
                lastReplaceId = replaceId
                lastDownloadToken = token
                enqueueCount += 1L
                return Result.success(100L + enqueueCount)
            }
            override fun queryStatus(downloadId: Long, tag: String): ApkDownloadStatus =
                ApkDownloadStatus(downloadId = downloadId, tag = tag, phase = ApkDownloadPhase.RUNNING, bytesDownloaded = 50L, bytesTotal = 100L)
            override fun openSystemDownloads(): Boolean = true
        }

        val store = UpdateStore(secrets, fakeApi, fakeDownloader, prefs, localTag = "V1.31", localVersionCode = 31)
        assertFalse(store.state.value.hasToken)

        // Startup silent check & download work anonymously without a token
        val startupOutcome = store.checkOnStartupIfEnabled()
        assertNotNull(startupOutcome)
        assertEquals("", lastToken)
        assertEquals("", lastDownloadToken)
        assertEquals(UpdateVerdict.AVAILABLE, startupOutcome?.verdict)
        assertEquals(AutoDownloadAction.STARTED, startupOutcome?.downloadAction)
        assertTrue(store.state.value.hasAvailableUpdate)
        assertEquals(101L, store.state.value.download.downloadId)

        // Second download passes first id for dedup
        val id2 = store.startDownload().getOrThrow()
        assertEquals(101L, lastReplaceId)
        assertEquals(102L, id2)
        assertTrue(store.state.value.download.isActive)

        // Optional token is passed when configured
        assertTrue(store.saveToken("test-token").isSuccess)
        assertTrue(store.state.value.hasToken)

        // Latest check
        remoteRelease = remoteRelease.copy(tag = "V1.31", versionCode = 31)
        val latestOutcome = store.checkForUpdates(silent = false).getOrThrow()
        assertEquals("test-token", lastToken)
        assertEquals(UpdateVerdict.LATEST, latestOutcome.verdict)
        assertFalse(store.state.value.hasAvailableUpdate)

        // 401 marks authError when not silent
        nextError = UpdateApiException("Token 无效", 401)
        assertTrue(store.checkForUpdates(silent = false).isFailure)
        assertTrue(store.state.value.authError)

        // Clear token resets token/auth state while keeping public release info intact
        assertTrue(store.clearToken().isSuccess)
        assertFalse(store.state.value.hasToken)
        assertFalse(store.state.value.authError)
        assertNotNull(store.state.value.release)
    }

    @Test
    fun clearsStaleDownloadedStateOnceVersionInstalledAndAutoDownloadsNewer() = runTest {
        val secrets = InMemorySecretStore()
        val prefs = InMemoryPrefs().apply {
            lastDownloadId = 88L
            lastDownloadTag = "V1.34"
        }
        var enqueued = 0
        var phase = ApkDownloadPhase.RUNNING
        val fakeDownloader = object : ApkDownloader {
            override fun enqueue(url: String, token: String, fileName: String, replaceId: Long?): Result<Long> {
                enqueued += 1
                return Result.success(200L + enqueued)
            }
            override fun queryStatus(downloadId: Long, tag: String): ApkDownloadStatus =
                ApkDownloadStatus(downloadId = downloadId, tag = tag, phase = phase, bytesDownloaded = 50L, bytesTotal = 100L)
            override fun openSystemDownloads(): Boolean = true
        }
        var remote = ReleaseInfo(
            tag = "V1.34",
            versionCode = 34,
            assetUrl = "${UPDATE_ALLOWED_ASSET_PREFIX}releases/assets/101",
            size = 3_400_000L,
        )
        val fakeApi = object : UpdateApi {
            override suspend fun fetchLatestRelease(token: String): ReleaseInfo = remote
        }

        // Already running V1.34 with stale downloaded tag V1.34 -> must clear immediately
        val store = UpdateStore(secrets, fakeApi, fakeDownloader, prefs, localTag = "V1.34", localVersionCode = 34)
        assertEquals(-1L, prefs.lastDownloadId)
        assertEquals("", prefs.lastDownloadTag)
        assertFalse(store.state.value.isCurrentReleaseDownloaded)
        assertEquals(ApkDownloadPhase.IDLE, store.state.value.download.phase)

        // When remote is LATEST, checkAndAutoDownload must NOT enqueue (works without token)
        val latestRes = store.checkAndAutoDownload(silent = false).getOrThrow()
        assertEquals(UpdateVerdict.LATEST, latestRes.verdict)
        assertEquals(AutoDownloadAction.NONE, latestRes.downloadAction)
        assertEquals(0, enqueued)

        // When remote is newer V1.35, auto-enqueues once
        remote = remote.copy(tag = "V1.35", versionCode = 35)
        val started = store.checkAndAutoDownload(silent = false).getOrThrow()
        assertEquals(UpdateVerdict.AVAILABLE, started.verdict)
        assertEquals(AutoDownloadAction.STARTED, started.downloadAction)
        assertEquals(1, enqueued)

        // Calling again while active must NOT double-enqueue
        val active = store.checkAndAutoDownload(silent = false).getOrThrow()
        assertEquals(AutoDownloadAction.ALREADY_DOWNLOADING, active.downloadAction)
        assertEquals(1, enqueued)

        // Calling again once downloaded must NOT double-enqueue
        phase = ApkDownloadPhase.SUCCESSFUL
        val done = store.checkAndAutoDownload(silent = false).getOrThrow()
        assertEquals(AutoDownloadAction.ALREADY_DOWNLOADED, done.downloadAction)
        assertTrue(store.state.value.isCurrentReleaseDownloaded)
        assertEquals(1, enqueued)
    }

    private class InMemoryPrefs : UpdateLocalPrefs {
        override var autoCheck: Boolean = true
        override var lastDownloadId: Long = -1L
        override var lastDownloadTag: String = ""
    }

    private class InMemorySecretStore : SecretStore {
        private val buckets = mutableMapOf<String, MutableMap<String, String>>()
        override fun get(scope: String, key: String): String? = buckets[scope]?.get(key)
        override fun set(scope: String, key: String, value: String) {
            buckets.getOrPut(scope) { mutableMapOf() }[key] = value
        }
        override fun remove(scope: String, key: String) {
            buckets[scope]?.remove(key)
        }
        override fun writeAtomic(scope: String, entries: Map<String, String?>) {
            val map = buckets.getOrPut(scope) { mutableMapOf() }
            for ((k, v) in entries) {
                if (v == null) map.remove(k) else map[k] = v
            }
        }
        override fun clearScope(scope: String) {
            buckets.remove(scope)
        }
    }
}
