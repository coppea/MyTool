package cn.coppea.mytool

import cn.coppea.mytool.core.security.EncryptingSecretStore
import cn.coppea.mytool.core.security.KeyValueBackend
import cn.coppea.mytool.core.security.SecretCrypto
import cn.coppea.mytool.feature.ghpic.GhpicApi
import cn.coppea.mytool.feature.ghpic.GhpicClient
import cn.coppea.mytool.feature.ghpic.GhpicConfig
import cn.coppea.mytool.feature.ghpic.GhpicHistoryItem
import cn.coppea.mytool.feature.ghpic.GhpicHistoryStorage
import cn.coppea.mytool.feature.ghpic.GhpicPreparedImage
import cn.coppea.mytool.feature.ghpic.GhpicRemoteImage
import cn.coppea.mytool.feature.ghpic.GhpicStore
import cn.coppea.mytool.feature.ghpic.GhpicUploadResult
import cn.coppea.mytool.feature.ghpic.GhpicUrls
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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
        assertEquals("https://cdn/img/dup.webp", summary.lastUrl)
        assertEquals(2, store.state.value.items.size)
        assertEquals("dup.webp", store.state.value.items.first().name)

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

        assertTrue(store.clearConfig().isSuccess)
        assertFalse(store.state.value.config.isReady)
    }

    private class FakeGhpicApi : GhpicApi {
        var remoteList: List<GhpicRemoteImage> = emptyList()
        var lastDeletedPath: String? = null

        override suspend fun uploadImage(config: GhpicConfig, bytes: ByteArray, fileName: String): GhpicUploadResult {
            val existed = fileName.startsWith("dup")
            return GhpicUploadResult(
                name = fileName,
                path = "${config.normalizedDir}/$fileName",
                sha = if (existed) "sha-dup" else "sha-new",
                url = "https://cdn/${config.normalizedDir}/$fileName",
                size = bytes.size.toLong(),
                existed = existed,
            )
        }

        override suspend fun listImages(config: GhpicConfig): List<GhpicRemoteImage> = remoteList

        override suspend fun deleteImage(config: GhpicConfig, path: String, sha: String) {
            lastDeletedPath = path
        }
    }

    private class FakeGhpicHistoryStorage : GhpicHistoryStorage {
        private var items: List<GhpicHistoryItem> = emptyList()
        private var compress: Boolean = true
        override fun loadItems(): List<GhpicHistoryItem> = items
        override fun saveItems(items: List<GhpicHistoryItem>) { this.items = items }
        override fun getCompress(): Boolean = compress
        override fun setCompress(value: Boolean) { compress = value }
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
