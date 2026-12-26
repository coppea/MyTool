package cn.coppea.mytool

import cn.coppea.mytool.core.security.EncryptingSecretStore
import cn.coppea.mytool.core.security.KeyValueBackend
import cn.coppea.mytool.core.security.SecretCrypto
import cn.coppea.mytool.feature.ghpic.GhpicApi
import cn.coppea.mytool.feature.ghpic.GhpicApiException
import cn.coppea.mytool.feature.ghpic.GhpicClient
import cn.coppea.mytool.feature.ghpic.GhpicConfig
import cn.coppea.mytool.feature.ghpic.GhpicCopyFormat
import cn.coppea.mytool.feature.ghpic.GhpicHistoryItem
import cn.coppea.mytool.feature.ghpic.GhpicHistoryStorage
import cn.coppea.mytool.feature.ghpic.GhpicPreparedImage
import cn.coppea.mytool.feature.ghpic.GhpicRemoteImage
import cn.coppea.mytool.feature.ghpic.GhpicStore
import cn.coppea.mytool.feature.ghpic.GhpicUploadResult
import cn.coppea.mytool.feature.ghpic.GhpicUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

class GhpicTest {

    @Test
    fun buildUrlUsesDefaultAndCustomTemplatesAndEncodesSegments() {
        val defaultUrl = GhpicUrls.buildUrl(
            tpl = "",
            owner = "alice",
            repo = "my pics",
            branch = "main",
            path = "app/2026/中文 图.webp",
        )
        assertEquals(
            "https://cdn.jsdelivr.net/gh/alice/my%20pics@main/app/2026/%E4%B8%AD%E6%96%87%20%E5%9B%BE.webp",
            defaultUrl,
        )

        val customUrl = GhpicUrls.buildUrl(
            tpl = "https://img.example.com/{path}",
            owner = "alice",
            repo = "pics",
            branch = "main",
            path = "dir/a b.png",
        )
        assertEquals("https://img.example.com/dir/a%20b.png", customUrl)
    }

    @Test
    fun hashedFileNameIsDeterministicAndRespectsExtensionPriority() {
        val data = "hello-ghpic".toByteArray(Charsets.UTF_8)
        val first = GhpicUrls.hashedFileName(data, extOverride = "WEBP", originalName = "photo.jpg", mimeType = "image/png")
        val second = GhpicUrls.hashedFileName(data, extOverride = "webp", originalName = "other.gif", mimeType = "image/gif")
        assertEquals(first, second)
        assertTrue(Regex("^[0-9a-f]{10}\\.webp$").matches(first))

        val fromName = GhpicUrls.hashedFileName(data, extOverride = null, originalName = "cat.JPG", mimeType = "image/png")
        assertTrue(fromName.endsWith(".jpg"))

        val fromMime = GhpicUrls.hashedFileName(data, extOverride = null, originalName = "noext", mimeType = "image/gif")
        assertTrue(fromMime.endsWith(".gif"))

        val fallback = GhpicUrls.hashedFileName(data, extOverride = null, originalName = null, mimeType = null)
        assertTrue(fallback.endsWith(".png"))
    }

    @Test
    fun mergeHistoryIsAddOnlyRefreshesMatchingAndCapsAt200() {
        val local = listOf(
            GhpicHistoryItem(path = "app/local-only.png", name = "local-only.png", url = "https://old/local-only.png", sha = "s1", size = 10, uploadedAt = 200L),
            GhpicHistoryItem(path = "app/shared.webp", name = "shared.webp", url = "https://old/shared.webp", sha = "old", size = 20, uploadedAt = 100L),
        )
        val remote = listOf(
            GhpicRemoteImage(name = "shared.webp", path = "app/shared.webp", sha = "new", size = 25),
            GhpicRemoteImage(name = "remote-only.jpg", path = "app/remote-only.jpg", sha = "r1", size = 30),
        )
        val (merged, added) = GhpicUrls.mergeHistory(local, remote) { p -> "https://cdn/$p" }

        assertEquals(3, merged.size)
        assertEquals(1, added)
        // Local-only kept intact
        assertEquals("app/local-only.png", merged[0].path)
        assertEquals("https://old/local-only.png", merged[0].url)
        // Shared updated in place, preserving uploadedAt
        assertEquals("app/shared.webp", merged[1].path)
        assertEquals("new", merged[1].sha)
        assertEquals(25L, merged[1].size)
        assertEquals("https://cdn/app/shared.webp", merged[1].url)
        assertEquals(100L, merged[1].uploadedAt)
        // Remote-only appended with uploadedAt = 0
        assertEquals("app/remote-only.jpg", merged[2].path)
        assertEquals(0L, merged[2].uploadedAt)

        // Cap at MAX_HISTORY (200)
        val manyRemote = (1..250).map {
            GhpicRemoteImage(name = "img$it.png", path = "app/img$it.png", sha = "sha$it", size = 1L)
        }
        val (capped, cappedAdded) = GhpicUrls.mergeHistory(emptyList(), manyRemote) { "https://cdn/$it" }
        assertEquals(GhpicConfig.MAX_HISTORY, capped.size)
        assertEquals(GhpicConfig.MAX_HISTORY, cappedAdded)
    }

    @Test
    fun clientParsesUploadAndDirectoryListing() {
        val uploadDto = GhpicClient.parseUploadResponse("""{"content":{"name":"abc.webp","path":"app/abc.webp","sha":"deadbeef"}}""")
        assertEquals("deadbeef", uploadDto.content?.sha)

        val listing = GhpicClient.parseDirectoryListing(
            """
            [
              {"name":"a.png","path":"app/a.png","sha":"s1","size":100,"type":"file"},
              {"name":"b.WEBP","path":"app/b.WEBP","sha":"s2","size":200,"type":"file"},
              {"name":"notes.txt","path":"app/notes.txt","sha":"s3","size":50,"type":"file"},
              {"name":"sub","path":"app/sub","sha":"s4","size":0,"type":"dir"}
            ]
            """.trimIndent(),
        )
        assertEquals(2, listing.size)
        assertEquals(listOf("a.png", "b.WEBP"), listing.map { it.name })
    }

    @Test
    fun storeSaveUploadSyncAndDeleteBehaveCorrectly() = runTest {
        val fakeApi = FakeGhpicApi()
        val fakeStorage = FakeGhpicHistoryStorage()
        var now = 1000L
        val store = GhpicStore(createTestSecretStore(), fakeApi, fakeStorage) { now++ }

        assertTrue(store.saveConfig("", "alice", "pics", "", "", "").isFailure)
        assertTrue(store.saveConfig("tok", "alice", "pics", "main", "/img/", "").isSuccess)
        assertEquals("img", store.state.value.config.normalizedDir)

        val summary = store.uploadBatch(
            listOf(
                GhpicPreparedImage("a.webp", "photoA", byteArrayOf(1, 2)),
                GhpicPreparedImage("dup.webp", "photoDup", byteArrayOf(3, 4)),
            ),
        )
        assertEquals(1, summary.uploaded)
        assertEquals(1, summary.existed)
        assertEquals(0, summary.failed)
        assertEquals(listOf("https://cdn/img/a.webp", "https://cdn/img/dup.webp"), summary.urls)
        assertEquals("https://cdn/img/dup.webp", summary.lastUrl)
        assertEquals(2, store.state.value.items.size)
        assertEquals("dup.webp", store.state.value.items.first().name)

        // Default copy format persistence & reload
        assertEquals(GhpicCopyFormat.URL, store.state.value.copyFormat)
        store.setCopyFormat(GhpicCopyFormat.MARKDOWN)
        assertEquals(GhpicCopyFormat.MARKDOWN, store.state.value.copyFormat)
        store.reloadAll()
        assertEquals(GhpicCopyFormat.MARKDOWN, store.state.value.copyFormat)

        fakeApi.remoteList = listOf(
            GhpicRemoteImage("synced.png", "img/synced.png", "sha-sync", 99L),
        )
        val syncRes = store.syncFromRepo().getOrThrow()
        assertEquals(1, syncRes.total)
        assertEquals(1, syncRes.added)
        assertEquals(3, store.state.value.items.size)

        // Delete item with sha calls remote API
        val remoteItem = store.state.value.items.first { it.name == "synced.png" }
        assertTrue(store.delete(remoteItem).getOrThrow())
        assertEquals("img/synced.png", fakeApi.lastDeletedPath)

        // Delete item without sha removes locally only
        fakeApi.lastDeletedPath = null
        val localOnly = GhpicHistoryItem(path = "img/no-sha.png", name = "no-sha.png", url = "https://cdn/x", sha = "")
        fakeStorage.saveItems(store.state.value.items + localOnly)
        store.reloadAll()
        assertFalse(store.delete(localOnly).getOrThrow())
        assertEquals(null, fakeApi.lastDeletedPath)

        // Batch delete handles mixed remote, local-only, and partial remote failure
        val localItem2 = GhpicHistoryItem(path = "img/local-only.png", name = "local-only.png", url = "https://cdn/l", sha = "")
        val failItem = GhpicHistoryItem(path = "img/fail.png", name = "fail.png", url = "https://cdn/f", sha = "sha-fail")
        fakeStorage.saveItems(store.state.value.items + localItem2 + failItem)
        store.reloadAll()
        fakeApi.failDeletePaths = setOf("img/fail.png")
        val aItem = store.state.value.items.first { it.name == "a.webp" }
        val batchRes = store.deleteBatch(listOf(aItem, localItem2, failItem))
        assertEquals(1, batchRes.deletedRemote)
        assertEquals(1, batchRes.removedLocal)
        assertEquals(1, batchRes.failed)
        assertTrue(batchRes.lastError?.contains("boom") == true)
        assertFalse(store.state.value.items.any { it.path == "img/a.webp" })
        assertFalse(store.state.value.items.any { it.path == "img/local-only.png" })
        assertTrue(store.state.value.items.any { it.path == "img/fail.png" })
        assertTrue(fakeStorage.loadItems().any { it.path == "img/fail.png" })
        assertFalse(fakeStorage.loadItems().any { it.path == "img/a.webp" })

        assertTrue(store.clearConfig().isSuccess)
        assertFalse(store.state.value.config.isReady)
    }

    @Test
    fun copyFormatAndLightboxMetadataFormatCorrectly() {
        assertEquals(GhpicCopyFormat.URL, GhpicCopyFormat.fromWire(null))
        assertEquals(GhpicCopyFormat.URL, GhpicCopyFormat.fromWire("unknown"))
        assertEquals(GhpicCopyFormat.MARKDOWN, GhpicCopyFormat.fromWire("MARKDOWN"))

        val urls = listOf("https://cdn/a.webp", " ", "https://cdn/b.png")
        assertEquals("https://cdn/a.webp\nhttps://cdn/b.png", GhpicCopyFormat.URL.formatAll(urls))
        assertEquals("![](https://cdn/a.webp)\n![](https://cdn/b.png)", GhpicCopyFormat.MARKDOWN.formatAll(urls))

        assertEquals("WEBP", GhpicUrls.extensionOf("abc123.webp"))
        assertEquals("", GhpicUrls.extensionOf("noext"))
        assertTrue(GhpicUrls.isGif("anim.GIF"))
        assertFalse(GhpicUrls.isGif("pic.png"))

        val zone = ZoneId.of("Asia/Shanghai")
        val nowMs = Instant.parse("2026-12-26T04:00:00Z").toEpochMilli()
        val sameYearMs = Instant.parse("2026-12-19T04:00:00Z").toEpochMilli()
        val prevYearMs = Instant.parse("2025-11-05T04:00:00Z").toEpochMilli()

        assertEquals("", GhpicUrls.formatUploadDate(0L, nowMs, zone))
        assertEquals("12月19日", GhpicUrls.formatUploadDate(sameYearMs, nowMs, zone))
        assertEquals("2025/11/5", GhpicUrls.formatUploadDate(prevYearMs, nowMs, zone))

        val fullItem = GhpicHistoryItem(
            path = "app/a.webp",
            name = "a.webp",
            url = "https://cdn/app/a.webp",
            size = 1024L * 2,
            uploadedAt = sameYearMs,
        )
        assertEquals("12月19日 · 2.0 KB · WEBP", GhpicUrls.formatLightboxMeta(fullItem, nowMs, zone))

        val remoteOnlyItem = GhpicHistoryItem(
            path = "app/b.png",
            name = "b.png",
            url = "https://cdn/app/b.png",
            size = 512L,
            uploadedAt = 0L,
        )
        assertEquals("512 B · PNG", GhpicUrls.formatLightboxMeta(remoteOnlyItem, nowMs, zone))

        val fallbackItem = GhpicHistoryItem(
            path = "app/blob",
            name = "blob",
            url = "https://cdn/app/blob",
            size = 0L,
            uploadedAt = 0L,
        )
        assertEquals("blob", GhpicUrls.formatLightboxMeta(fallbackItem, nowMs, zone))
    }

    @Test
    fun urlTemplateValidationAndConfigRefreshWork() = runTest {
        assertEquals(null, GhpicUrls.validateUrlTemplate(""))
        assertEquals(null, GhpicUrls.validateUrlTemplate("https://img.example.com/{path}"))
        assertTrue(GhpicUrls.validateUrlTemplate("ftp://img.example.com/{path}") != null)
        assertTrue(GhpicUrls.validateUrlTemplate("https://img.example.com/no-placeholder") != null)

        val fakeApi = FakeGhpicApi()
        val fakeStorage = FakeGhpicHistoryStorage()
        val store = GhpicStore(createTestSecretStore(), fakeApi, fakeStorage)

        assertTrue(store.saveConfig("tok", "alice", "pics", "main", "img", "invalid-tpl").isFailure)
        assertTrue(store.saveConfig("tok", "alice", "pics", "main", "img", "").isSuccess)
        val initialItem = GhpicHistoryItem(
            path = "img/a.webp",
            name = "a.webp",
            url = "https://cdn.jsdelivr.net/gh/alice/pics@main/img/a.webp",
            sha = "sha-a",
        )
        fakeStorage.saveItems(listOf(initialItem))
        store.reloadAll()
        assertEquals("https://cdn.jsdelivr.net/gh/alice/pics@main/img/a.webp", store.state.value.items.first().url)

        // Updating template refreshes existing local URLs and persists them.
        assertTrue(store.saveConfig("tok", "alice", "pics", "main", "img", "https://cdn.example.com/{path}").isSuccess)
        assertEquals("https://cdn.example.com/img/a.webp", store.state.value.items.first().url)
        assertEquals("https://cdn.example.com/img/a.webp", fakeStorage.loadItems().first().url)
    }

    @Test
    fun uploadDeduplicatesPreservesShaHandles404AndPropagatesCancellation() = runTest {
        val fakeApi = FakeGhpicApi()
        val fakeStorage = FakeGhpicHistoryStorage()
        val store = GhpicStore(createTestSecretStore(), fakeApi, fakeStorage)
        store.saveConfig("tok", "alice", "pics", "main", "img", "").getOrThrow()

        // Streaming upload deduplicates identical URLs and counts prepare failures without stopping.
        val summary = store.uploadSources(listOf("ok1", "bad", "ok1")) { id, _ ->
            if (id == "bad") throw IllegalStateException("decode error")
            GhpicPreparedImage("$id.webp", id, byteArrayOf(1))
        }
        assertEquals(2, summary.uploaded)
        assertEquals(1, summary.failed)
        assertEquals(listOf("https://cdn/img/ok1.webp"), summary.urls)

        // Duplicate upload returning empty sha preserves existing non-empty sha.
        fakeApi.returnEmptyShaFor = setOf("ok1.webp")
        val dupSummary = store.uploadBatch(listOf(GhpicPreparedImage("ok1.webp", "ok1", byteArrayOf(1))))
        assertEquals(1, dupSummary.uploaded)
        assertEquals("sha-new", store.state.value.items.first { it.name == "ok1.webp" }.sha)

        // Deleting a record that returns HTTP 404 remotely cleans up local history as removedLocal.
        fakeApi.notFoundDeletePaths = setOf("img/ok1.webp")
        assertFalse(store.delete(store.state.value.items.first { it.name == "ok1.webp" }).getOrThrow())
        assertTrue(store.state.value.items.none { it.name == "ok1.webp" })

        val goneItem = GhpicHistoryItem(path = "img/gone.webp", name = "gone.webp", url = "https://cdn/g", sha = "sha-g")
        fakeStorage.saveItems(listOf(goneItem))
        store.reloadAll()
        fakeApi.notFoundDeletePaths = setOf("img/gone.webp")
        val delBatch = store.deleteBatch(listOf(goneItem))
        assertEquals(0, delBatch.deletedRemote)
        assertEquals(1, delBatch.removedLocal)
        assertEquals(0, delBatch.failed)
        assertTrue(store.state.value.items.isEmpty())

        // CancellationException propagates cleanly out of uploadSources and deleteBatch.
        var cancelledUpload = false
        try {
            store.uploadSources(listOf("c1", "c2")) { _, _ -> throw CancellationException("stop") }
        } catch (_: CancellationException) {
            cancelledUpload = true
        }
        assertTrue(cancelledUpload)
        assertEquals(null, store.state.value.uploadingLabel)

        val cItem = GhpicHistoryItem(path = "img/c.webp", name = "c.webp", url = "https://cdn/c", sha = "sha-c")
        fakeApi.cancelDeletePaths = setOf("img/c.webp")
        var cancelledDelete = false
        try {
            store.deleteBatch(listOf(cItem))
        } catch (_: CancellationException) {
            cancelledDelete = true
        }
        assertTrue(cancelledDelete)
        assertEquals(null, store.state.value.batchDeletingLabel)
    }

    private class FakeGhpicApi : GhpicApi {
        var remoteList: List<GhpicRemoteImage> = emptyList()
        var lastDeletedPath: String? = null
        var failDeletePaths: Set<String> = emptySet()
        var notFoundDeletePaths: Set<String> = emptySet()
        var cancelDeletePaths: Set<String> = emptySet()
        var returnEmptyShaFor: Set<String> = emptySet()

        override suspend fun uploadImage(config: GhpicConfig, bytes: ByteArray, fileName: String): GhpicUploadResult {
            val existed = fileName.startsWith("dup")
            return GhpicUploadResult(
                name = fileName,
                path = "${config.normalizedDir}/$fileName",
                sha = when {
                    fileName in returnEmptyShaFor -> ""
                    existed -> "sha-dup"
                    else -> "sha-new"
                },
                url = "https://cdn/${config.normalizedDir}/$fileName",
                size = bytes.size.toLong(),
                existed = existed,
            )
        }

        override suspend fun listImages(config: GhpicConfig): List<GhpicRemoteImage> = remoteList

        override suspend fun deleteImage(config: GhpicConfig, path: String, sha: String) {
            if (path in cancelDeletePaths) throw CancellationException("cancelled")
            if (path in notFoundDeletePaths) throw GhpicApiException("not found", status = 404)
            if (path in failDeletePaths) throw IllegalStateException("boom")
            lastDeletedPath = path
        }
    }

    private class FakeGhpicHistoryStorage : GhpicHistoryStorage {
        private var items: List<GhpicHistoryItem> = emptyList()
        private var compress: Boolean = true
        private var copyFormat: GhpicCopyFormat = GhpicCopyFormat.URL
        override fun loadItems(): List<GhpicHistoryItem> = items
        override fun saveItems(items: List<GhpicHistoryItem>) { this.items = items }
        override fun getCompress(): Boolean = compress
        override fun setCompress(value: Boolean) { compress = value }
        override fun getCopyFormat(): GhpicCopyFormat = copyFormat
        override fun setCopyFormat(value: GhpicCopyFormat) { copyFormat = value }
    }

    private fun createTestSecretStore(): EncryptingSecretStore {
        val backing = LinkedHashMap<String, String>()
        val backend = object : KeyValueBackend {
            override fun getString(key: String): String? = backing[key]
            override fun snapshot(keys: Collection<String>): Map<String, String?> =
                keys.associateWith { backing[it] }
            override fun commitBatch(updates: Map<String, String?>): Boolean {
                updates.forEach { (k, v) -> if (v == null) backing.remove(k) else backing[k] = v }
                return true
            }
            override fun keysWithPrefix(prefix: String): Set<String> =
                backing.keys.filter { it.startsWith(prefix) }.toSet()
        }
        val crypto = object : SecretCrypto {
            override fun encrypt(plaintext: ByteArray): String =
                Base64.getEncoder().encodeToString(plaintext)
            override fun decrypt(encoded: String): ByteArray =
                Base64.getDecoder().decode(encoded)
        }
        return EncryptingSecretStore(crypto, backend)
    }
}
