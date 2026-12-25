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
        assertEquals(18, keys.size)
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.all { SubsIcons.ICON_RE.matches(it) })
        assertTrue(keys.all { SubsIcons.isBrandKey(it) || it in SubsIcons.LUCIDE_BY_KEY })
        assertTrue(SubsBrandVectors.KEYS.all { SubsBrandVectors.forKey(it) != null })

        // All 14 real KV keys resolve directly to themselves
        val kvKeys = listOf(
            "xunlei", "tencentcloud", "taobao", "jd", "youku",
            "youtube", "netease", "baidu", "onepassword", "wps",
            "vps", "domain", "insurance", "sim",
        )
        for (kvKey in kvKeys) {
            val item = SubsItem(id = "k_$kvKey", name = "Test", kind = "other", nextAt = "2027-01-01", icon = kvKey)
            assertEquals(kvKey, SubsIcons.resolveIconKey(item))
        }

        // Brand and category keyword inference
        assertEquals("xunlei", SubsIcons.inferFromName("迅雷收租"))
        assertEquals("tencentcloud", SubsIcons.inferFromName("北京无忧云"))
        assertEquals("tencentcloud", SubsIcons.inferFromName("上海锐驰型"))
        assertEquals("taobao", SubsIcons.inferFromName("淘宝 88VIP"))
        assertEquals("jd", SubsIcons.inferFromName("京东PLUS"))
        assertEquals("youku", SubsIcons.inferFromName("优酷出租"))
        assertEquals("youtube", SubsIcons.inferFromName("YouTube"))
        assertEquals("netease", SubsIcons.inferFromName("网易云音乐"))
        assertEquals("baidu", SubsIcons.inferFromName("百度网盘"))
        assertEquals("onepassword", SubsIcons.inferFromName("1password"))
        assertEquals("wps", SubsIcons.inferFromName("WPS"))
        assertEquals("sim", SubsIcons.inferFromName("ClubSim"))
        assertEquals("domain", SubsIcons.inferFromName("888899.best"))
        assertEquals("domain", SubsIcons.inferFromName("a19.win"))
        assertEquals("vps", SubsIcons.inferFromName("野草云ix收租"))
        assertEquals("insurance", SubsIcons.inferFromName("医疗险6年版"))
        assertEquals("ai", SubsIcons.inferFromName("Claude Pro"))
        assertEquals("ai", SubsIcons.inferFromName("ChatGPT Plus"))

        // Kind fallback
        assertEquals("member", SubsIcons.defaultForKind(SubsKind.MEMBER.wire))
        assertEquals("vps", SubsIcons.defaultForKind(SubsKind.INFRA.wire))
        assertEquals("domain", SubsIcons.defaultForKind(SubsKind.DOMAIN.wire))
        assertEquals("insurance", SubsIcons.defaultForKind(SubsKind.INSURANCE.wire))
        assertEquals("other", SubsIcons.defaultForKind(SubsKind.OTHER.wire))

        // Legacy Lucide aliases map cleanly to the new compact keys
        assertEquals("vps", SubsIcons.normalizeKey("server"))
        assertEquals("domain", SubsIcons.normalizeKey("globe"))
        assertEquals("insurance", SubsIcons.normalizeKey("shield-check"))
        assertEquals("sim", SubsIcons.normalizeKey("smartphone"))
        assertEquals("ai", SubsIcons.normalizeKey("sparkles"))
        assertEquals("member", SubsIcons.normalizeKey("crown"))
        assertEquals("network", SubsIcons.normalizeKey("wifi"))
        assertEquals("other", SubsIcons.normalizeKey("layers"))

        // Explicit valid icon overrides inference; unknown legacy key falls back safely
        val explicit = SubsItem(id = "i1", name = "优酷出租", kind = "member", nextAt = "2027-01-01", icon = "member")
        assertEquals("member", SubsIcons.resolveIconKey(explicit))

        val legacyUnknown = explicit.copy(icon = "legacy-brand-xyz")
        assertEquals("youku", SubsIcons.resolveIconKey(legacyUnknown))

        // Validation in normalizeForSave
        val validSaved = SubsCalculator.normalizeForSave(explicit.copy(icon = "insurance"))
        assertTrue(validSaved.isSuccess)
        assertEquals("insurance", validSaved.getOrThrow().icon)

        val invalidSaved = SubsCalculator.normalizeForSave(explicit.copy(icon = "BAD_ICON!"))
        assertTrue(invalidSaved.isFailure)
    }

    @Test
    fun editorUnitIndexPreservesEveryUnit() {
        assertEquals(3, SubsCalculator.unitIndexForEditor(null))
        assertEquals(0, SubsCalculator.unitIndexForEditor("day"))
        assertEquals(1, SubsCalculator.unitIndexForEditor("week"))
        assertEquals(2, SubsCalculator.unitIndexForEditor("month"))
        assertEquals(3, SubsCalculator.unitIndexForEditor("year"))
    }

    @Test
    fun noteUrlAndContactExtractionHandlesRealFormats() {
        val nsNote = "https://example.com/notification#/message?mode=talk&to=12345"
        val nsMatches = SubsCalculator.findUrlMatches(nsNote)
        assertEquals(1, nsMatches.size)
        assertEquals(nsMatches[0].url, nsNote.substring(nsMatches[0].start, nsMatches[0].endExclusive))
        assertEquals(listOf(nsNote), SubsCalculator.extractUrls(nsNote))
        assertTrue(SubsCalculator.extractContacts(nsNote).isEmpty())

        val tgNote = "TG @sample_user\nhttps://t.me/sample_user"
        assertEquals(listOf("https://t.me/sample_user"), SubsCalculator.extractUrls(tgNote))
        assertEquals(listOf(SubsNoteContact("TG", "@sample_user")), SubsCalculator.extractContacts(tgNote))

        val tgUrlOnly = "TG  https://t.me/sample_user"
        assertEquals(listOf("https://t.me/sample_user"), SubsCalculator.extractUrls(tgUrlOnly))
        assertTrue(SubsCalculator.extractContacts(tgUrlOnly).isEmpty())

        assertEquals(
            listOf(SubsNoteContact("微信", "demo_wx")),
            SubsCalculator.extractContacts("合租 微信号 demo_wx"),
        )
        assertEquals(
            listOf(SubsNoteContact("微信", "demo_wx2")),
            SubsCalculator.extractContacts("微信 demo_wx2"),
        )
        assertEquals(
            listOf(SubsNoteContact("微信", "简默")),
            SubsCalculator.extractContacts("微信:简默"),
        )

        assertEquals(
            listOf(SubsNoteContact("闲鱼", "买家123")),
            SubsCalculator.extractContacts("闲鱼:买家123\n安卓端/河北保定"),
        )
        assertEquals(
            listOf(SubsNoteContact("闲鱼", "你说你?呢？?")),
            SubsCalculator.extractContacts("闲鱼:你说你?呢？?\niOS  端/内蒙古包头"),
        )

        assertEquals(
            listOf("https://example.com/a", "https://example.com/b"),
            SubsCalculator.extractUrls("见 https://example.com/a, 和 https://example.com/b。 https://example.com/a"),
        )

        assertTrue(SubsCalculator.extractUrls("4年308元").isEmpty())
        assertTrue(SubsCalculator.extractContacts("4年308元").isEmpty())
    }
}
