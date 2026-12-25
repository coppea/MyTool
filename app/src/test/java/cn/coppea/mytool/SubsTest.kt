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
                {"id": "s7", "name": "Schema7", "kind": "member", "direction": "expense", "price": 40, "every": 1, "unit": "year", "once": false, "nextAt": "2027-06-08", "fields": [{"k": "闲鱼", "v": "demo"}], "createdAt": 1761825600000},
                {"id": "old1", "name": "Legacy", "kind": "member", "direction": "expense", "price": 88, "every": 1, "unit": "year", "once": false, "nextAt": "2027-06-08", "note": "ignored", "createdAt": 1761825600000}
              ]
            }
        """.trimIndent()
        val doc = SubsClient.parseLedger(payload)
        assertEquals(7, doc.rev)
        assertEquals(2, doc.items.size)
        assertEquals(listOf(SubsField("闲鱼", "demo")), doc.items[0].fields)
        assertTrue(doc.items[1].fields.isEmpty())
        assertEquals("", doc.items[1].rateUntil)
        assertNull(doc.items[1].nextPrice)
        assertFalse(doc.items[1].autoRenew)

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
        assertEquals(56, keys.size)
        assertEquals(56, SubsIcons.GROUPS.sumOf { it.choices.size })
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.all { SubsIcons.ICON_RE.matches(it) })
        assertTrue(keys.all { SubsIcons.hasVectorDrawable(it) || it in SubsIcons.LUCIDE_BY_KEY })
        assertEquals(52, SubsVectorDrawables.KEYS.size)
        assertTrue(SubsVectorDrawables.KEYS.all { SubsVectorDrawables.forKey(it) != null })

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
        assertEquals("tencentvideo", SubsIcons.inferFromName("腾讯视频VIP"))
        assertEquals("aliyundrive", SubsIcons.inferFromName("阿里云盘"))
        assertEquals("aliyun", SubsIcons.inferFromName("阿里云ECS"))
        assertEquals("taobao", SubsIcons.inferFromName("淘宝 88VIP"))
        assertEquals("jd", SubsIcons.inferFromName("京东PLUS"))
        assertEquals("meituan", SubsIcons.inferFromName("美团外卖"))
        assertEquals("youku", SubsIcons.inferFromName("优酷出租"))
        assertEquals("youtube", SubsIcons.inferFromName("YouTube"))
        assertEquals("netflix", SubsIcons.inferFromName("Netflix"))
        assertEquals("bilibili", SubsIcons.inferFromName("B站大会员"))
        assertEquals("iqiyi", SubsIcons.inferFromName("爱奇艺"))
        assertEquals("netease", SubsIcons.inferFromName("网易云音乐"))
        assertEquals("qqmusic", SubsIcons.inferFromName("QQ音乐"))
        assertEquals("weread", SubsIcons.inferFromName("微信读书"))
        assertEquals("baidu", SubsIcons.inferFromName("百度网盘"))
        assertEquals("pan115", SubsIcons.inferFromName("115网盘"))
        assertEquals("onepassword", SubsIcons.inferFromName("1password"))
        assertEquals("wps", SubsIcons.inferFromName("WPS"))
        assertEquals("sim", SubsIcons.inferFromName("ClubSim"))
        assertEquals("domain", SubsIcons.inferFromName("888899.best"))
        assertEquals("domain", SubsIcons.inferFromName("a19.win"))
        assertEquals("vps", SubsIcons.inferFromName("wap.ac"))
        assertEquals("vps", SubsIcons.inferFromName("野草云ix收租"))
        assertEquals("insurance", SubsIcons.inferFromName("医疗险6年版"))
        assertEquals("claude", SubsIcons.inferFromName("Claude Pro"))
        assertEquals("chatgpt", SubsIcons.inferFromName("ChatGPT Plus"))
        assertEquals("gemini", SubsIcons.inferFromName("Gemini Advanced"))
        assertEquals("deepseek", SubsIcons.inferFromName("DeepSeek"))
        assertEquals("ai", SubsIcons.inferFromName("Cursor Pro"))
        assertEquals("cloudflare", SubsIcons.inferFromName("Cloudflare"))
        assertEquals("aws", SubsIcons.inferFromName("AWS"))
        assertEquals("oracle", SubsIcons.inferFromName("甲骨文云"))

        // Short ASCII boundary checks avoid false positives
        assertNull(SubsIcons.inferFromName("Pixel"))
        assertNull(SubsIcons.inferFromName("2115"))
        assertNull(SubsIcons.inferFromName("Swap"))

        // Kind fallback
        assertEquals("member", SubsIcons.defaultForKind(SubsKind.MEMBER.wire))
        assertEquals("vps", SubsIcons.defaultForKind(SubsKind.INFRA.wire))
        assertEquals("domain", SubsIcons.defaultForKind(SubsKind.DOMAIN.wire))
        assertEquals("insurance", SubsIcons.defaultForKind(SubsKind.INSURANCE.wire))
        assertEquals("other", SubsIcons.defaultForKind(SubsKind.OTHER.wire))

        // Legacy Lucide aliases map cleanly to the compact keys
        assertEquals("vps", SubsIcons.normalizeKey("server"))
        assertEquals("domain", SubsIcons.normalizeKey("globe"))
        assertEquals("domain", SubsIcons.normalizeKey("globe-lock"))
        assertEquals("insurance", SubsIcons.normalizeKey("shield-check"))
        assertEquals("insurance", SubsIcons.normalizeKey("heart-pulse"))
        assertEquals("sim", SubsIcons.normalizeKey("smartphone"))
        assertEquals("sim", SubsIcons.normalizeKey("card-sim"))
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
    fun fieldsValidationAndUrlHelpersFollowSchema7() {
        assertTrue(SubsCalculator.isHttpUrl("https://t.me/sample_user"))
        assertTrue(SubsCalculator.isHttpUrl("http://example.com/a?b=1"))
        assertFalse(SubsCalculator.isHttpUrl("TG https://t.me/sample_user"))
        assertFalse(SubsCalculator.isHttpUrl("_cCong02"))
        assertFalse(SubsCalculator.isHttpUrl("https://"))

        assertEquals("t.me/sample_user", SubsCalculator.displayUrlLabel("https://t.me/sample_user"))
        assertEquals(
            "nodeseek.com",
            SubsCalculator.displayUrlLabel("https://www.nodeseek.com/notification#/message?mode=talk&to=34730"),
        )

        val base = SubsItem(
            id = "f1",
            name = "字段校验",
            nextAt = "2027-06-08",
            fields = listOf(
                SubsField(k = " 闲鱼 ", v = " 买家123 "),
                SubsField(k = "链接", v = " https://t.me/sample_user "),
            ),
        )
        val saved = SubsCalculator.normalizeForSave(base).getOrThrow()
        assertEquals(
            listOf(
                SubsField(k = "闲鱼", v = "买家123"),
                SubsField(k = "链接", v = "https://t.me/sample_user"),
            ),
            saved.fields,
        )

        assertTrue(SubsCalculator.normalizeForSave(base.copy(fields = listOf(SubsField("   ", "v")))).isFailure)
        assertTrue(SubsCalculator.normalizeForSave(base.copy(fields = listOf(SubsField("k", "   ")))).isFailure)
        assertTrue(
            SubsCalculator.normalizeForSave(
                base.copy(fields = List(SubsCalculator.MAX_FIELDS + 1) { SubsField("k$it", "v") }),
            ).isFailure,
        )
        assertTrue(
            SubsCalculator.normalizeForSave(
                base.copy(fields = listOf(SubsField("k".repeat(SubsCalculator.MAX_FIELD_KEY + 1), "v"))),
            ).isFailure,
        )
        assertTrue(
            SubsCalculator.normalizeForSave(
                base.copy(fields = listOf(SubsField("k", "v".repeat(SubsCalculator.MAX_FIELD_VAL + 1)))),
            ).isFailure,
        )
        assertTrue(SubsCalculator.normalizeForSave(base.copy(fields = listOf(SubsField("k\n1", "v")))).isFailure)
        assertTrue(SubsCalculator.normalizeForSave(base.copy(fields = listOf(SubsField("k", "v\u00001")))).isFailure)
    }
}
