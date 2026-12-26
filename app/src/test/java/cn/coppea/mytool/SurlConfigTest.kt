package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.security.EncryptingSecretStore
import cn.coppea.mytool.core.security.KeyValueBackend
import cn.coppea.mytool.core.security.SecretCrypto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

class SurlConfigTest {

    private class MemoryBackend : KeyValueBackend {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun snapshot(keys: Collection<String>): Map<String, String?> = keys.associateWith { map[it] }
        override fun commitBatch(updates: Map<String, String?>): Boolean {
            for ((k, v) in updates) {
                if (v == null) map.remove(k) else map[k] = v
            }
            return true
        }
        override fun keysWithPrefix(prefix: String): Set<String> =
            map.keys.filterTo(LinkedHashSet()) { it.startsWith(prefix) }
    }

    private class TestCrypto : SecretCrypto {
        override fun encrypt(plaintext: ByteArray): String =
            Base64.getEncoder().encodeToString(plaintext)
        override fun decrypt(encoded: String): ByteArray =
            Base64.getDecoder().decode(encoded)
    }

    private class FakeSurlApi : SurlApi {
        val items = mutableListOf<SurlLink>()
        var supportUpdate = true

        override suspend fun createShort(config: SurlConfig, url: String, slug: String, note: String): SurlLink {
            if (slug == "taken") {
                throw SurlApiException("conflict", code = "CONFLICT", status = 409)
            }
            val link = SurlLink(slug = slug.ifBlank { "abc123" }, url = url, note = note, createdAt = 1766644800000L)
            items.add(0, link)
            return link
        }

        override suspend fun listShort(config: SurlConfig, limit: Int, cursor: String?): SurlListResponse {
            if (cursor == "boom") {
                throw SurlApiException("network error", status = 500)
            }
            return SurlListResponse(items = items.toList(), nextCursor = nextCursor)
        }

        var nextCursor: String? = null

        override suspend fun updateShort(config: SurlConfig, slug: String, url: String, note: String): SurlLink {
            if (!supportUpdate) {
                throw SurlApiException("method not allowed", code = "method_not_allowed", status = 405)
            }
            val idx = items.indexOfFirst { it.slug == slug }
            if (idx < 0) {
                throw SurlApiException("not found", code = "not_found", status = 404)
            }
            val existing = items[idx]
            val updated = existing.copy(url = url, note = note)
            items[idx] = updated
            return updated
        }

        override suspend fun deleteShort(config: SurlConfig, slug: String) {
            items.removeAll { it.slug == slug }
        }
    }

    @Test
    fun shortUrlOfBuildsFromNormalizedOrigin() {
        val cfg = SurlConfig(base = "https://example.com/extra", apiToken = "tok")
        assertTrue(cfg.isReady)
        assertEquals("https://example.com/hello", cfg.shortUrlOf("hello"))

        val insecure = SurlConfig(base = "http://example.com", apiToken = "tok")
        assertFalse(insecure.isReady)
        assertEquals("", insecure.shortUrlOf("hello"))
    }

    @Test
    fun storePersistsConfigCreatesListsAndDeletesLinks() = runTest {
        val secrets = EncryptingSecretStore(TestCrypto(), MemoryBackend())
        val api = FakeSurlApi()
        val store = SurlStore(secrets, api)

        assertFalse(store.state.value.config.isReady)
        assertTrue(store.saveConfig("http://example.com", "t").isFailure)
        assertTrue(store.saveConfig("https://example.com", "secret-token").isSuccess)
        assertTrue(store.state.value.config.isReady)

        // Create succeeds and prepends to list
        val created = store.create("https://kotlinlang.org", "kt", "Kotlin").getOrThrow()
        assertEquals("kt", created.slug)
        assertEquals(1, store.state.value.items.size)

        // 409 conflict maps to user-friendly error
        val conflict = store.create("https://kotlinlang.org", "taken", "")
        assertTrue(conflict.isFailure)
        assertTrue(conflict.exceptionOrNull()!!.message!!.contains("已被占用"))

        // Delete removes item
        assertTrue(store.delete("kt").isSuccess)
        assertTrue(store.state.value.items.isEmpty())

        // Reloading from a fresh store instance sees persisted config
        val reloaded = SurlStore(secrets, api)
        assertEquals("https://example.com", reloaded.state.value.config.base)
        assertEquals("secret-token", reloaded.state.value.config.apiToken)

        // Clear wipes config
        assertTrue(reloaded.clearConfig().isSuccess)
        assertFalse(reloaded.state.value.config.isReady)
    }

    @Test
    fun storeUpdatesLinksInPlaceAndHandlesErrors() = runTest {
        val secrets = EncryptingSecretStore(TestCrypto(), MemoryBackend())
        val api = FakeSurlApi()
        val store = SurlStore(secrets, api)
        assertTrue(store.saveConfig("https://example.com", "secret-token").isSuccess)

        val first = store.create("https://target.example/1", "s1", "第一条").getOrThrow()
        val second = store.create("https://target.example/2", "s2", "第二条").getOrThrow()
        // Prepend order: [s2, s1]
        assertEquals(listOf("s2", "s1"), store.state.value.items.map { it.slug })

        // Update second item in list (s1), keeping order and createdAt unchanged
        val updated = store.update("s1", "  https://target.example/1-new  ", "  新备注  ").getOrThrow()
        assertEquals("s1", updated.slug)
        assertEquals("https://target.example/1-new", updated.url)
        assertEquals("新备注", updated.note)
        assertEquals(first.createdAt, updated.createdAt)
        assertEquals(listOf("s2", "s1"), store.state.value.items.map { it.slug })
        assertEquals(updated, store.state.value.items[1])
        assertEquals(second, store.state.value.items[0])
        assertFalse(store.state.value.updating)

        // Clearing note works
        val cleared = store.update("s1", "https://target.example/1-new", "   ").getOrThrow()
        assertEquals("", cleared.note)

        // Invalid URL is rejected locally
        val badUrl = store.update("s1", "ftp://target.example", "x")
        assertTrue(badUrl.isFailure)
        assertTrue(badUrl.exceptionOrNull()!!.message!!.contains("http://"))

        // 404 removes stale item from local state
        api.items.removeAll { it.slug == "s2" }
        val missing = store.update("s2", "https://target.example/2-new", "x")
        assertTrue(missing.isFailure)
        assertTrue(missing.exceptionOrNull()!!.message!!.contains("不存在或已被删除"))
        assertEquals(listOf("s1"), store.state.value.items.map { it.slug })
        assertFalse(store.state.value.updating)

        // 405 shows friendly backend upgrade message and preserves list
        api.supportUpdate = false
        val unsupported = store.update("s1", "https://target.example/1-v2", "x")
        assertTrue(unsupported.isFailure)
        assertTrue(unsupported.exceptionOrNull()!!.message!!.contains("暂不支持编辑"))
        assertEquals(listOf("s1"), store.state.value.items.map { it.slug })
        assertFalse(store.state.value.updating)
    }

    @Test
    fun parsesEoShortUrlEpochMillisAndNullableNote() {
        val listPayload = """
            {
              "items": [
                {"slug": "abc234", "url": "https://example.com/a", "note": "demo", "created_at": 1766644800000},
                {"slug": "def567", "url": "https://example.com/b", "note": null, "created_at": 1766644700000},
                {"slug": "ghi789", "url": "https://example.com/c", "created_at": 1766644600000}
              ],
              "next_cursor": null
            }
        """.trimIndent()

        val list = SurlClient.parseListResponse(listPayload)
        assertEquals(3, list.items.size)
        assertEquals(1766644800000L, list.items[0].createdAt)
        assertEquals("demo", list.items[0].note)
        assertEquals("", list.items[1].note)
        assertEquals("", list.items[2].note)
        assertEquals(null, list.nextCursor)

        val created = SurlClient.parseLink(
            """{"slug":"xyz234","url":"https://example.com/new","note":"","created_at":1766644900000}""",
        )
        assertEquals("xyz234", created.slug)
        assertEquals(1766644900000L, created.createdAt)
    }

    @Test
    fun visualsFormatDisplayTitleAndCompactUrl() {
        assertEquals("github.com", SurlVisuals.extractHost("https://www.GitHub.com/coppea/MyTool"))
        assertEquals("", SurlVisuals.extractHost("not a valid url"))

        val withNote = SurlLink(slug = "s1", url = "https://github.com/a", note = "我的仓库")
        val noNote = SurlLink(slug = "s2", url = "https://github.com/b", note = "")
        val badUrl = SurlLink(slug = "s3", url = "invalid", note = "")
        assertEquals("我的仓库", SurlVisuals.displayTitle(withNote))
        assertEquals("github.com", SurlVisuals.displayTitle(noNote))
        assertEquals("s3", SurlVisuals.displayTitle(badUrl))

        assertEquals("ip.net.coffee", SurlVisuals.compactUrl("https://ip.net.coffee/"))
        assertEquals("itdog.cn/ping", SurlVisuals.compactUrl("https://www.itdog.cn/ping/"))
        assertEquals("youtube.com/watch?v=123", SurlVisuals.compactUrl("https://www.youtube.com/watch?v=123"))
        assertEquals("example.com/a/b", SurlVisuals.compactUrl("http://example.com/a/b"))
    }

    @Test
    fun visualsFormatDeduplicatedSubtitleAndRelativeTime() {
        val withNote = SurlLink(slug = "s1", url = "https://www.github.com/feice11/mochi-compose", note = "Mochi")
        val noNotePath = SurlLink(slug = "s2", url = "https://www.github.com/feice11/mochi-compose", note = "")
        val noNoteRoot = SurlLink(slug = "s3", url = "https://coppea.cn/", note = "")
        val invalid = SurlLink(slug = "s4", url = "not a url", note = "")

        assertEquals("github.com/feice11/mochi-compose", SurlVisuals.displaySubtitle(withNote))
        assertEquals("/feice11/mochi-compose", SurlVisuals.displaySubtitle(noNotePath))
        assertEquals("coppea.cn", SurlVisuals.displaySubtitle(noNoteRoot))
        assertEquals("not a url", SurlVisuals.displaySubtitle(invalid))

        val zone = ZoneId.of("Asia/Shanghai")
        val now = Instant.parse("2026-12-26T03:00:00Z").toEpochMilli()
        assertEquals("", SurlVisuals.formatRelativeTime(0L, now, zone))
        assertEquals("", SurlVisuals.formatRelativeTime(-5L, now, zone))
        assertEquals("刚刚", SurlVisuals.formatRelativeTime(now - 60_000L, now, zone))
        assertEquals("15分钟前", SurlVisuals.formatRelativeTime(now - 15 * 60_000L, now, zone))
        assertEquals("3小时前", SurlVisuals.formatRelativeTime(now - 3 * 3600_000L, now, zone))
        assertEquals("2天前", SurlVisuals.formatRelativeTime(now - 2 * 86_400_000L, now, zone))
        assertEquals("12/10", SurlVisuals.formatRelativeTime(Instant.parse("2026-12-10T03:00:00Z").toEpochMilli(), now, zone))
        assertEquals("25/12/19", SurlVisuals.formatRelativeTime(Instant.parse("2025-12-19T03:00:00Z").toEpochMilli(), now, zone))
    }

    @Test
    fun storeLoadMoreReturnsFailureWithoutDroppingExistingItems() = runTest {
        val secrets = EncryptingSecretStore(TestCrypto(), MemoryBackend())
        val api = FakeSurlApi()
        val store = SurlStore(secrets, api)
        assertTrue(store.saveConfig("https://example.com", "secret-token").isSuccess)

        val existing = SurlLink(slug = "keep1", url = "https://example.com/1", note = "保留")
        api.items.add(existing)
        api.nextCursor = "boom"

        store.refresh()
        assertEquals(listOf(existing), store.state.value.items)
        assertEquals("boom", store.state.value.nextCursor)

        val more = store.loadMore()
        assertTrue(more.isFailure)
        assertFalse(store.state.value.loadingMore)
        assertEquals(listOf(existing), store.state.value.items)
        assertEquals("boom", store.state.value.nextCursor)
    }

    @Test
    fun storeValidatesUrlSlugAndNoteLocally() = runTest {
        val secrets = EncryptingSecretStore(TestCrypto(), MemoryBackend())
        val api = FakeSurlApi()
        val store = SurlStore(secrets, api)
        assertTrue(store.saveConfig("https://o9o.cn", "secret-token").isSuccess)

        // Self-host URL rejected
        val selfUrl = store.create("https://o9o.cn/abc", "ok1", "")
        assertTrue(selfUrl.isFailure)
        assertTrue(selfUrl.exceptionOrNull()!!.message!!.contains("自身域名"))

        // Reserved & invalid slug rejected; uppercase normalized to lowercase
        assertTrue(store.create("https://kotlinlang.org", "api", "").isFailure)
        assertTrue(store.create("https://kotlinlang.org", "bad-slug", "").isFailure)
        assertTrue(store.create("https://kotlinlang.org", "a".repeat(33), "").isFailure)
        val upper = store.create("https://kotlinlang.org", "My_Slug1", "备注").getOrThrow()
        assertEquals("my_slug1", upper.slug)

        // Note > 200 chars rejected on create & update
        assertTrue(store.create("https://kotlinlang.org", "ok2", "n".repeat(201)).isFailure)
        assertTrue(store.update("my_slug1", "https://kotlinlang.org", "n".repeat(201)).isFailure)

        // URL > 2048 chars rejected
        val longUrl = "https://kotlinlang.org/" + "a".repeat(2050)
        assertTrue(store.create(longUrl, "ok3", "").isFailure)
        assertTrue(store.update("my_slug1", longUrl, "").isFailure)
    }

    @Test
    fun storeDiscardsStaleRefreshAfterConfigChange() = runTest {
        val secrets = EncryptingSecretStore(TestCrypto(), MemoryBackend())
        val gate = CompletableDeferred<Unit>()
        val racingApi = object : SurlApi {
            override suspend fun createShort(config: SurlConfig, url: String, slug: String, note: String): SurlLink =
                error("unused")

            override suspend fun listShort(config: SurlConfig, limit: Int, cursor: String?): SurlListResponse {
                if (config.normalizedBase == "https://old.example") {
                    gate.await()
                    return SurlListResponse(items = listOf(SurlLink(slug = "old1", url = "https://a.example")))
                }
                return SurlListResponse(items = listOf(SurlLink(slug = "new1", url = "https://b.example")))
            }

            override suspend fun updateShort(config: SurlConfig, slug: String, url: String, note: String): SurlLink =
                error("unused")

            override suspend fun deleteShort(config: SurlConfig, slug: String) = Unit
        }

        val store = SurlStore(secrets, racingApi)
        assertTrue(store.saveConfig("https://old.example", "tok1").isSuccess)

        val oldRefresh = launch { store.refresh() }
        // Advance until old refresh is suspended on gate
        kotlinx.coroutines.yield()

        assertTrue(store.saveConfig("https://new.example", "tok2").isSuccess)
        store.refresh()
        assertEquals(listOf("new1"), store.state.value.items.map { it.slug })

        gate.complete(Unit)
        oldRefresh.join()
        assertEquals(listOf("new1"), store.state.value.items.map { it.slug })
        assertFalse(store.state.value.loading)
    }
}
