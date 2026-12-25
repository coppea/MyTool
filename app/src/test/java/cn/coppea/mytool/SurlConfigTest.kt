package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.security.EncryptingSecretStore
import cn.coppea.mytool.core.security.KeyValueBackend
import cn.coppea.mytool.core.security.SecretCrypto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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

        override suspend fun createShort(config: SurlConfig, url: String, slug: String, note: String): SurlLink {
            if (slug == "taken") {
                throw SurlApiException("conflict", code = "CONFLICT", status = 409)
            }
            val link = SurlLink(slug = slug.ifBlank { "abc123" }, url = url, note = note, createdAt = 1766644800000L)
            items.add(0, link)
            return link
        }

        override suspend fun listShort(config: SurlConfig, limit: Int, cursor: String?): SurlListResponse =
            SurlListResponse(items = items.toList(), nextCursor = null)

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
    fun parsesEoShortUrlEpochMillisAndNullableFields() {
        val listPayload = """
            {
              "items": [
                {"slug": "abc234", "url": "https://example.com/a", "note": "demo", "created_at": 1766644800000},
                {"slug": "def567", "url": "https://example.com/b", "note": null, "created_at": 1766644700000.5},
                {"slug": "ghi789", "url": "https://example.com/c", "created_at": "2026-12-25T06:00:00Z"},
                {"slug": "jkl012", "url": "https://example.com/d"},
                {"slug": "", "url": "https://example.com/broken"},
                {"note": "missing slug and url"}
              ],
              "next_cursor": ""
            }
        """.trimIndent()

        val list = SurlClient.parseListResponse(listPayload)
        assertEquals(4, list.items.size)
        assertEquals(1766644800000L, list.items[0].createdAt)
        assertEquals("demo", list.items[0].note)
        assertEquals("", list.items[1].note)
        assertEquals(1766644700000L, list.items[1].createdAt)
        assertTrue(list.items[2].createdAt > 0L)
        assertEquals(0L, list.items[3].createdAt)
        assertEquals(null, list.nextCursor)

        val pagedPayload = """{"items":[],"next_cursor":"eyJsYXN0IjoibF9zMDAxIn0"}"""
        assertEquals("eyJsYXN0IjoibF9zMDAxIn0", SurlClient.parseListResponse(pagedPayload).nextCursor)

        val createdPayload = """
            {"slug":"xyz234","url":"https://example.com/new","note":"","created_at":1766644900000}
        """.trimIndent()
        val created = SurlClient.parseLink(createdPayload)
        assertEquals("xyz234", created.slug)
        assertEquals(1766644900000L, created.createdAt)

        try {
            SurlClient.parseListResponse("<!DOCTYPE html><html>challenge</html>")
            org.junit.Assert.fail("Expected parse failure on HTML payload")
        } catch (_: Exception) {
            // Expected
        }
    }
}
