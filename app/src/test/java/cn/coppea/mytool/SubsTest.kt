package cn.coppea.mytool.feature.subs

import cn.coppea.mytool.core.security.EncryptingSecretStore
import cn.coppea.mytool.core.security.KeyValueBackend
import cn.coppea.mytool.core.security.SecretCrypto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Base64

class SubsTest {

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
        override fun encrypt(plaintext: ByteArray): String = Base64.getEncoder().encodeToString(plaintext)
        override fun decrypt(encoded: String): ByteArray = Base64.getDecoder().decode(encoded)
    }

    private class FakeSubsApi(
        var failConflictNext: Boolean = false,
    ) : SubsApi {
        var rev = 0
        var items: List<SubsItem> = emptyList()

        override suspend fun getLedger(config: SubsConfig): SubsLedgerDoc =
            SubsLedgerDoc(v = 1, rev = rev, updatedAt = "2026-12-25T00:00:00Z", items = items)

        override suspend fun putLedger(config: SubsConfig, baseRev: Int, items: List<SubsItem>): SubsPutResponse {
            if (failConflictNext || baseRev != rev) {
                failConflictNext = false
                throw SubsApiException("云端数据已更新，请刷新后重试", code = "CONFLICT", status = 409, serverRev = rev + 1)
            }
            this.items = items
            rev += 1
            return SubsPutResponse(rev = rev, updatedAt = "2026-12-25T01:00:00Z")
        }
    }

    @Test
    fun dateMathHandlesLeapYearsAndMonthEndClamping() {
        assertNull(SubsCalculator.parseYmd("2026-02-31"))
        val jan31 = SubsCalculator.parseYmd("2026-01-31")!!
        assertEquals(LocalDate.of(2026, 2, 28), SubsCalculator.addPeriods(jan31, 1, 1, "month"))
        assertEquals(LocalDate.of(2024, 2, 29), SubsCalculator.addPeriods(LocalDate.of(2024, 1, 31), 1, 1, "month"))

        val autoItem = SubsItem(
            id = "a1",
            name = "Auto",
            price = 10.0,
            every = 1,
            unit = "month",
            nextAt = "2026-10-15",
            autoRenew = true,
        )
        assertEquals(
            LocalDate.of(2027, 1, 15),
            SubsCalculator.autoAdvanceTo(autoItem, today = LocalDate.of(2026, 12, 25)),
        )

        val today = LocalDate.of(2026, 12, 26)
        assertEquals("今天", SubsCalculator.dateHint("2026-12-26", today))
        assertEquals("还有 39 天", SubsCalculator.dateHint("2027-02-03", today))
        assertEquals("已过 3 天", SubsCalculator.dateHint("2026-12-23", today))
        assertEquals("", SubsCalculator.dateHint("invalid", today))
    }

    @Test
    fun summaryCalculatesAmortizationAndThisMonthCashflow() {
        val today = LocalDate.of(2026, 12, 25)
        val items = listOf(
            SubsItem(id = "1", name = "Cloud", direction = "expense", price = 120.0, every = 1, unit = "year", nextAt = "2026-12-28"),
            SubsItem(id = "2", name = "Cashback", direction = "income", price = 50.0, every = 1, unit = "month", nextAt = "2026-12-30"),
            SubsItem(id = "3", name = "Once", once = true, startAt = "2026-12-01", price = 30.0, nextAt = "2026-12-31"),
        )
        val s = SubsCalculator.summarize(items, today)
        assertEquals("¥10.00", SubsCalculator.fmtMoney(SubsCalculator.monthlyAmount(items[0])))
        assertEquals(30L, SubsCalculator.amortDays(items[2]))
        assertEquals(150.0, s.thisMonthExpense, 0.001)
        assertEquals(50.0, s.thisMonthIncome, 0.001)
        assertEquals(SubsCalculator.round2(s.monthlyNet * 12.0), s.yearlyNet, 0.001)
    }

    @Test
    fun normalizeForSaveValidatesAndNormalizesOnceItems() {
        val onceItem = SubsItem(
            id = "o1",
            name = " 域名续费 ",
            once = true,
            startAt = "2026-12-01",
            nextAt = "2027-12-01",
            price = 79.0,
            rateFrom = "2026-01-01",
            rateUntil = "2027-01-01",
            nextPrice = 99.0,
            autoRenew = true,
            color = "#2563EB",
        )
        val saved = SubsCalculator.normalizeForSave(onceItem).getOrThrow()
        assertEquals("域名续费", saved.name)
        assertEquals("", saved.rateFrom)
        assertEquals("", saved.rateUntil)
        assertNull(saved.nextPrice)
        assertFalse(saved.autoRenew)
        assertEquals("#2563eb", saved.color)

        val badRate = onceItem.copy(once = false, rateUntil = "", nextPrice = 99.0)
        assertTrue(SubsCalculator.normalizeForSave(badRate).isFailure)

        val badStart = onceItem.copy(startAt = "2028-01-01")
        assertTrue(SubsCalculator.normalizeForSave(badStart).isFailure)
    }

    @Test
    fun parsesEoSubscriptionsSchemaAndLegacyItems() {
        val payload = """
            {
              "v": 1,
              "rev": 7,
              "updatedAt": "2026-12-25T05:00:00.000Z",
              "items": [
                {"id": "old1", "name": "Legacy", "kind": "member", "direction": "expense", "price": 88, "every": 1, "unit": "year", "once": false, "nextAt": "2027-06-08", "note": "", "createdAt": 1761825600000}
              ]
            }
        """.trimIndent()
        val doc = SubsClient.parseLedger(payload)
        assertEquals(7, doc.rev)
        assertEquals(1, doc.items.size)
        assertEquals("", doc.items[0].rateUntil)
        assertNull(doc.items[0].nextPrice)
        assertFalse(doc.items[0].autoRenew)

        val put = SubsClient.parsePutResponse("""{"rev":8,"updatedAt":"2026-12-25T06:00:00.000Z"}""")
        assertEquals(8, put.rev)
    }

    @Test
    fun storeEnforcesStrictOriginAutoAdvancesAndHandlesConflict() = runTest {
        val secrets = EncryptingSecretStore(TestCrypto(), MemoryBackend())
        val api = FakeSubsApi()
        api.items = listOf(
            SubsItem(
                id = "auto1",
                name = "Monthly",
                price = 20.0,
                every = 1,
                unit = "month",
                nextAt = "2026-11-15",
                autoRenew = true,
            ),
        )
        val store = SubsStore(secrets, api)

        // Rejects path in strict mode
        assertTrue(store.saveConfig("https://example.com/api", "tok").isFailure)
        assertTrue(store.saveConfig("https://example.com", "tok").isSuccess)

        // Refresh auto-advances past-due item and bumps rev
        store.refresh(today = LocalDate.of(2026, 12, 25))
        assertEquals("2027-01-15", store.state.value.items.single().nextAt)
        assertEquals(1, store.state.value.rev)

        // Upsert adds item
        val created = SubsItem(id = "n1", name = "New", price = 50.0, nextAt = "2027-05-01")
        assertTrue(store.upsert(created).isSuccess)
        assertEquals(2, store.state.value.items.size)
        assertEquals(2, store.state.value.rev)

        // Conflict returns failure
        api.failConflictNext = true
        val conflict = store.delete("n1")
        assertTrue(conflict.isFailure)
        assertEquals(2, store.state.value.items.size)
    }

    @Test
    fun iconResolutionAndValidationFollowContract() {
        val keys = SubsIcons.CHOICES.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.all { SubsIcons.ICON_RE.matches(it) })

        // Keyword inference
        assertEquals("server", SubsIcons.inferFromName("腾讯云轻量"))
        assertEquals("globe", SubsIcons.inferFromName("example.com 域名"))
        assertEquals("tv", SubsIcons.inferFromName("B站大会员"))
        assertEquals("sparkles", SubsIcons.inferFromName("Claude Pro"))
        assertEquals("shield-check", SubsIcons.inferFromName("百万医疗险"))
        assertEquals("music", SubsIcons.inferFromName("Apple Music"))

        // Kind fallback
        assertEquals("crown", SubsIcons.defaultForKind(SubsKind.MEMBER.wire))
        assertEquals("server", SubsIcons.defaultForKind(SubsKind.INFRA.wire))
        assertEquals("globe", SubsIcons.defaultForKind(SubsKind.DOMAIN.wire))
        assertEquals("shield-check", SubsIcons.defaultForKind(SubsKind.INSURANCE.wire))
        assertEquals("layers", SubsIcons.defaultForKind(SubsKind.OTHER.wire))

        // Explicit valid icon overrides inference; unknown legacy key falls back safely
        val explicit = SubsItem(id = "i1", name = "B站大会员", kind = "member", nextAt = "2027-01-01", icon = "crown")
        assertEquals("crown", SubsIcons.resolveIconName(explicit))

        val legacyUnknown = explicit.copy(icon = "legacy-brand-xyz")
        assertEquals("tv", SubsIcons.resolveIconName(legacyUnknown))

        // Validation in normalizeForSave
        val validSaved = SubsCalculator.normalizeForSave(explicit.copy(icon = "shield-check"))
        assertTrue(validSaved.isSuccess)
        assertEquals("shield-check", validSaved.getOrThrow().icon)

        val invalidSaved = SubsCalculator.normalizeForSave(explicit.copy(icon = "BAD_ICON!"))
        assertTrue(invalidSaved.isFailure)
    }
}
