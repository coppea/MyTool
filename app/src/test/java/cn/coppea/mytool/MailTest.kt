package cn.coppea.mytool

import cn.coppea.mytool.core.security.EncryptingSecretStore
import cn.coppea.mytool.core.security.KeyValueBackend
import cn.coppea.mytool.core.security.SecretCrypto
import cn.coppea.mytool.feature.mail.MailApi
import cn.coppea.mytool.feature.mail.MailApiException
import cn.coppea.mytool.feature.mail.MailClient
import cn.coppea.mytool.feature.mail.MailConfig
import cn.coppea.mytool.feature.mail.MailCreateResponse
import cn.coppea.mytool.feature.mail.MailDeleteResponse
import cn.coppea.mytool.feature.mail.MailDisplayState
import cn.coppea.mytool.feature.mail.MailFilter
import cn.coppea.mytool.feature.mail.MailItem
import cn.coppea.mytool.feature.mail.MailListResponse
import cn.coppea.mytool.feature.mail.MailStore
import cn.coppea.mytool.feature.mail.MailValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Base64

class MailTest {

    @Test
    fun recipientValidationEnforcesSingleValidEmail() {
        assertNull(MailValidator.recipientError("alice@example.com"))
        assertNull(MailValidator.recipientError("  bob.smith+tag@sub.example.cn  "))

        assertNotNull(MailValidator.recipientError(""))
        assertNotNull(MailValidator.recipientError("   "))
        assertNotNull(MailValidator.recipientError("a@x.com b@x.com"))
        assertNotNull(MailValidator.recipientError("a@x.com,b@x.com"))
        assertNotNull(MailValidator.recipientError("a@x.com，b@x.com"))
        assertNotNull(MailValidator.recipientError("a@x.com;b@x.com"))
        assertNotNull(MailValidator.recipientError("a@x.com\nb@x.com"))
        assertNotNull(MailValidator.recipientError("not-an-email"))
        assertNotNull(MailValidator.recipientError("alice@localhost"))
    }

    @Test
    fun resolveStateAndPillLabelMatchBackendContract() {
        val opened = MailItem(id = "1", opened = true, status = "opened", openCount = 3)
        assertEquals(MailDisplayState.OPENED, MailValidator.resolveState(opened))
        assertEquals("已打开 · 3次", MailValidator.pillLabel(opened))

        val openedOnce = MailItem(id = "2", opened = true, openCount = 1)
        assertEquals("已打开", MailValidator.pillLabel(openedOnce))

        val cooldown = MailItem(id = "3", opened = false, status = "cooldown")
        assertEquals(MailDisplayState.COOLDOWN, MailValidator.resolveState(cooldown))
        assertEquals("冷静期", MailValidator.pillLabel(cooldown))

        val waiting = MailItem(id = "4", opened = false, status = "waiting", botCount = 2)
        assertEquals(MailDisplayState.WAITING, MailValidator.resolveState(waiting))
        assertEquals("等待中", MailValidator.pillLabel(waiting))
        assertTrue(MailValidator.subtitleFor(waiting).contains("已过滤 2 次扫描"))
    }

    @Test
    fun cooldownExpiresAutomaticallyWhenPastActiveAt() {
        val cooldown = MailItem(
            id = "c1",
            opened = false,
            status = "cooldown",
            activeAt = 1_000_000L,
        )
        assertEquals(MailDisplayState.COOLDOWN, MailValidator.resolveState(cooldown, nowMs = 999_999L))
        assertEquals("冷静期", MailValidator.pillLabel(cooldown, nowMs = 999_999L))

        assertEquals(MailDisplayState.WAITING, MailValidator.resolveState(cooldown, nowMs = 1_000_000L))
        assertEquals("等待中", MailValidator.pillLabel(cooldown, nowMs = 1_000_000L))

        val legacyCooldown = MailItem(id = "c2", opened = false, status = "cooldown", activeAt = 0L)
        assertEquals(MailDisplayState.COOLDOWN, MailValidator.resolveState(legacyCooldown, nowMs = 5_000_000L))
    }

    @Test
    fun subtitleAndListTimeAreDecoupled() {
        val zone = ZoneId.of("UTC")
        val created = 1_760_000_000_000L
        val firstOpen = created + 12 * 60 * 1000L
        val activeAt = created + 60 * 1000L

        val waitingWithBots = MailItem(
            id = "w1",
            subject = "面试材料与过往作品集链接",
            status = "waiting",
            botCount = 2,
            createdAt = created,
        )
        assertEquals("面试材料与过往作品集链接 · 已过滤 2 次扫描", MailValidator.subtitleFor(waitingWithBots))
        assertEquals(MailValidator.formatTime(created, zone), MailValidator.listTimeFor(waitingWithBots, zoneId = zone))

        val opened = MailItem(
            id = "o1",
            subject = "关于2026年度合作方案与报价明细",
            status = "opened",
            opened = true,
            createdAt = created,
            firstOpenAt = firstOpen,
        )
        assertEquals("关于2026年度合作方案与报价明细", MailValidator.subtitleFor(opened))
        assertEquals(MailValidator.formatTime(firstOpen, zone), MailValidator.listTimeFor(opened, zoneId = zone))

        val activeCooldown = MailItem(
            id = "cd1",
            subject = "周报同步",
            status = "cooldown",
            createdAt = created,
            activeAt = activeAt,
        )
        assertEquals("周报同步", MailValidator.subtitleFor(activeCooldown, nowMs = created))
        assertEquals(
            "生效 ${MailValidator.formatTime(activeAt, zone)}",
            MailValidator.listTimeFor(activeCooldown, nowMs = created, zoneId = zone),
        )
        assertEquals(
            MailValidator.formatTime(created, zone),
            MailValidator.listTimeFor(activeCooldown, nowMs = activeAt, zoneId = zone),
        )
    }

    @Test
    fun elapsedAndFirstOpenDisplayFormatProperly() {
        val zone = ZoneId.of("UTC")
        val base = 1_760_000_000_000L

        assertEquals("", MailValidator.formatElapsed(0L, base))
        assertEquals("", MailValidator.formatElapsed(base, 0L))
        assertEquals("", MailValidator.formatElapsed(base + 1000L, base))
        assertEquals("发信后秒开", MailValidator.formatElapsed(base, base))
        assertEquals("发信 45 秒后", MailValidator.formatElapsed(base, base + 45_000L))
        assertEquals("发信 12 分钟后", MailValidator.formatElapsed(base, base + 12 * 60_000L))
        assertEquals("发信 2 小时后", MailValidator.formatElapsed(base, base + 2 * 3_600_000L))
        assertEquals("发信 2 小时 15 分钟后", MailValidator.formatElapsed(base, base + (2 * 60 + 15) * 60_000L))
        assertEquals("发信 3 天后", MailValidator.formatElapsed(base, base + 3 * 86_400_000L))
        assertEquals("发信 3 天 4 小时后", MailValidator.formatElapsed(base, base + (3 * 24 + 4) * 3_600_000L))

        val opened = MailItem(id = "e1", opened = true, createdAt = base, firstOpenAt = base + 12 * 60_000L)
        assertEquals(
            "${MailValidator.formatTime(base + 12 * 60_000L, zone)}（发信 12 分钟后）",
            MailValidator.firstOpenDisplay(opened, zoneId = zone),
        )
        val noCreated = MailItem(id = "e2", opened = true, createdAt = 0L, firstOpenAt = base)
        assertEquals(MailValidator.formatTime(base, zone), MailValidator.firstOpenDisplay(noCreated, zoneId = zone))
    }

    @Test
    fun matchesFilterGroupsCooldownWithWaiting() {
        val now = 2_000_000L
        val opened = MailItem(id = "1", opened = true, status = "opened")
        val cooldown = MailItem(id = "2", opened = false, status = "cooldown", activeAt = now + 30_000L)
        val waiting = MailItem(id = "3", opened = false, status = "waiting")

        assertTrue(MailValidator.matchesFilter(opened, MailFilter.ALL, now))
        assertTrue(MailValidator.matchesFilter(cooldown, MailFilter.ALL, now))
        assertTrue(MailValidator.matchesFilter(waiting, MailFilter.ALL, now))

        assertTrue(MailValidator.matchesFilter(opened, MailFilter.OPENED, now))
        assertFalse(MailValidator.matchesFilter(cooldown, MailFilter.OPENED, now))
        assertFalse(MailValidator.matchesFilter(waiting, MailFilter.OPENED, now))

        assertFalse(MailValidator.matchesFilter(opened, MailFilter.WAITING, now))
        assertTrue(MailValidator.matchesFilter(cooldown, MailFilter.WAITING, now))
        assertTrue(MailValidator.matchesFilter(waiting, MailFilter.WAITING, now))
    }

    @Test
    fun clientParsesListCreateDeleteAndErrorResponses() {
        val list = MailClient.parseListResponse(
            """
            {
              "items": [
                {"id":"aB3xK9mN2p","to":"boss@example.com","subject":"方案","status":"opened","opened":true,"openCount":2,"firstGeo":"山东","url":"https://example.com/i/aB3xK9mN2p.gif","html":"<img src=\"https://example.com/i/aB3xK9mN2p.gif\" alt=\"\">"},
                {"id":"legacyItem","to":"old@example.com","status":"waiting"}
              ],
              "total": 2
            }
            """.trimIndent(),
        )
        assertEquals(2, list.total)
        assertEquals("aB3xK9mN2p", list.items.first().id)
        assertEquals("山东", list.items.first().firstGeo)
        assertEquals("https://example.com/i/aB3xK9mN2p.gif", list.items.first().url)
        assertTrue(list.items.first().html.contains("aB3xK9mN2p.gif"))
        assertEquals("", list.items[1].url)
        assertEquals("", list.items[1].html)

        val created = MailClient.parseCreateResponse(
            """{"id":"aB3xK9mN2p","to":"boss@example.com","sameOffice":true,"cooldownSec":60,"url":"https://example.com/i/aB3xK9mN2p.gif","html":"<img src=\"x\">"}""",
        )
        assertEquals(60, created.cooldownSec)
        assertTrue(created.sameOffice)

        val deleted = MailClient.parseDeleteResponse("""{"deleted":1}""")
        assertEquals(1, deleted.deleted)

        assertEquals("single_recipient_only", MailClient.parseErrorCode("""{"error":"single_recipient_only"}"""))
    }

    @Test
    fun storePreservesStaleItemsOnRefreshErrorAndKeepsBase62IdCase() = runTest {
        val fakeApi = FakeMailApi()
        val store = MailStore(createTestSecretStore(), fakeApi)

        assertTrue(store.saveConfig("https://mail.example.com", "secret").isSuccess)
        fakeApi.items = listOf(
            MailItem(id = "aB3xK9mN2p", to = "boss@example.com", status = "waiting"),
        )

        store.refresh()
        assertTrue(store.state.value.loaded)
        assertEquals(1, store.state.value.items.size)

        // Refresh fails later — existing items must remain intact!
        fakeApi.listError = MailApiException("网络断开")
        store.refresh()
        assertEquals(1, store.state.value.items.size)
        assertEquals("网络断开", store.state.value.listError)

        // Create rejects invalid recipient locally
        assertTrue(store.create("bad email", "", "", false).isFailure)

        // Create succeeds and caches artifact
        fakeApi.listError = null
        val created = store.create("alice@example.com", "Hi", "Note", sameOffice = true).getOrThrow()
        assertEquals("zY9wV8uT7s", created.id)
        assertNotNull(store.state.value.createdArtifacts["zY9wV8uT7s"])

        // Delete preserves exact Base62 case
        assertTrue(store.delete("aB3xK9mN2p").isSuccess)
        assertEquals("aB3xK9mN2p", fakeApi.lastDeletedId)
        assertTrue(store.state.value.items.none { it.id == "aB3xK9mN2p" })
    }

    private class FakeMailApi : MailApi {
        var items: List<MailItem> = emptyList()
        var listError: Throwable? = null
        var lastDeletedId: String? = null

        override suspend fun listMail(config: MailConfig): MailListResponse {
            listError?.let { throw it }
            return MailListResponse(items = items, total = items.size)
        }

        override suspend fun createMail(
            config: MailConfig,
            to: String,
            subject: String,
            note: String,
            sameOffice: Boolean,
        ): MailCreateResponse {
            val res = MailCreateResponse(
                id = "zY9wV8uT7s",
                to = to,
                subject = subject,
                note = note,
                sameOffice = sameOffice,
                cooldownSec = if (sameOffice) 60 else 0,
                url = "https://mail.example.com/i/zY9wV8uT7s.gif",
                html = "<img src=\"https://mail.example.com/i/zY9wV8uT7s.gif\" alt=\"\">",
            )
            items = listOf(MailItem(id = res.id, to = to, subject = subject, note = note, sameOffice = sameOffice)) + items
            return res
        }

        override suspend fun deleteMail(config: MailConfig, id: String): MailDeleteResponse {
            lastDeletedId = id
            items = items.filterNot { it.id == id }
            return MailDeleteResponse(deleted = 1)
        }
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
