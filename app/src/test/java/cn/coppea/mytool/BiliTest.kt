package cn.coppea.mytool

import cn.coppea.mytool.core.security.EncryptingSecretStore
import cn.coppea.mytool.core.security.KeyValueBackend
import cn.coppea.mytool.core.security.SecretCrypto
import cn.coppea.mytool.feature.bili.BiliApi
import cn.coppea.mytool.feature.bili.BiliClient
import cn.coppea.mytool.feature.bili.BiliConfig
import cn.coppea.mytool.feature.bili.BiliInlineSpan
import cn.coppea.mytool.feature.bili.BiliLocalStorage
import cn.coppea.mytool.feature.bili.BiliLoginCheckResult
import cn.coppea.mytool.feature.bili.BiliMarkdown
import cn.coppea.mytool.feature.bili.BiliMdBlock
import cn.coppea.mytool.feature.bili.BiliRef
import cn.coppea.mytool.feature.bili.BiliRefs
import cn.coppea.mytool.feature.bili.BiliStatusItem
import cn.coppea.mytool.feature.bili.BiliStore
import cn.coppea.mytool.feature.bili.BiliSubmitOutcome
import cn.coppea.mytool.feature.bili.BiliSummaryResult
import cn.coppea.mytool.feature.bili.BiliTask
import cn.coppea.mytool.feature.bili.BiliTaskState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class BiliTest {

    // ---------- BiliRefs ----------

    @Test
    fun refOfParsesBareUrlAtAndClampsP() {
        assertEquals(BiliRef("BV1TestDemo1", 1), BiliRefs.refOf("BV1TestDemo1"))
        assertEquals(
            BiliRef("BV1TestDemo1", 3),
            BiliRefs.refOf("https://www.bilibili.com/video/BV1TestDemo1/?p=3&spm=1"),
        )
        assertEquals(BiliRef("BV1TestDemo1", 4), BiliRefs.refOf("BV1TestDemo1@4"))
        assertEquals(BiliRef("BV1TestDemo1", 1000), BiliRefs.refOf("BV1TestDemo1?p=999999"))
        // Lowercase bv prefix must be ignored
        assertEquals("", BiliRefs.refOf("bv1TestDemo1").bv)
    }

    @Test
    fun refsOfExtractsMixedShareTextPreservingOrderAndDedup() {
        val text = """
            【视频标题】 https://b23.tv/demo123
            https://www.bilibili.com/video/BV1TestDemo1/?p=2
            BV1TestDemo1
            BV1TestDemo1@2
            【另一条】 https://bili2233.cn/demo456
            https://b23.tv/demo123
            bv1lowercase
        """.trimIndent()
        val refs = BiliRefs.refsOf(text)
        assertEquals(4, refs.size)
        assertEquals("https://b23.tv/demo123", refs[0].shortUrl)
        assertEquals(BiliRef("BV1TestDemo1", 2), refs[1])
        assertEquals(BiliRef("BV1TestDemo1", 1), refs[2])
        assertEquals("https://bili2233.cn/demo456", refs[3].shortUrl)
    }

    @Test
    fun videoUrlEncodesAndFormatsTimestamps() {
        assertEquals(
            "https://www.bilibili.com/video/BV1TestDemo1/?t=135",
            BiliRefs.videoUrl("BV1TestDemo1", p = 1, timeSec = 135),
        )
        assertEquals(
            "https://www.bilibili.com/video/BV1TestDemo1/?p=3&t=65",
            BiliRefs.videoUrl("BV1TestDemo1", p = 3, timeSec = 65),
        )
        assertEquals(3723, BiliRefs.parseTimestampSec("1:02:03"))
        assertEquals("1:02:03", BiliRefs.formatDuration(3723))
        assertEquals("2:05", BiliRefs.formatDuration(125))
    }

    @Test
    fun taskSubtitleJoinsAvailableMetadataInOrder() {
        val now = 1_000_000L
        val full = BiliTask(
            bv = "BV1TestDemo1",
            p = 2,
            uploader = " 影视飓风 ",
            duration = 125,
            at = now - 5 * 60_000L,
        )
        assertEquals("影视飓风\u00a0· P2\u00a0· 2:05\u00a0· 5 分钟前", BiliRefs.taskSubtitle(full, now))

        val noUploader = BiliTask(
            bv = "BV1TestDemo1",
            p = 1,
            duration = 60,
            at = now - 30_000L,
        )
        assertEquals("1:00\u00a0· 刚刚", BiliRefs.taskSubtitle(noUploader, now))

        val bare = BiliTask(bv = "BV1TestDemo1", p = 1, duration = 0, at = 0L)
        assertEquals("", BiliRefs.taskSubtitle(bare, now))
    }

    @Test
    fun shortStageAndTupleErrorWork() {
        assertEquals("转写 2/4", BiliRefs.shortStage("转写第 2 / 4 片"))
        assertEquals("生成总结", BiliRefs.shortStage("生成总结 · openai/gpt"))
        assertEquals(
            "API_TOKEN 不对",
            BiliRefs.tupleError("""[{"error":"API_TOKEN 不对"}, 401]"""),
        )
        assertNull(BiliRefs.tupleError("""{"items":[]}"""))
        assertNull(BiliRefs.tupleError("""[{"ok":true}, 200]"""))
    }

    // ---------- SSE parsing ----------

    @Test
    fun sseParserHandlesCrlfMultilineAndUsageFields() {
        val raw = buildString {
            append("data: {\"type\":\"tool_call\",\"name\":\"读取字幕\"}\r\n\r\n")
            append("data: {\"type\":\"ping\",\"ts\":1}\r\n\r\n")
            append("data: {\"type\":\"tool_result\",\"name\":\"登录态失效\"}\r\n\r\n")
            append("data: {\"type\":\"tool_result\",\"name\":\"字幕不可用\"}\r\n\r\n")
            append("data: {\"type\":\"ai_response\",\r\n")
            append("data: \"content\":\"# 标题\\n正文内容\"}\r\n\r\n")
            append("data: {\"type\":\"usage\",\"input_tokens\":5000,\"output_tokens\":1200,")
            append("\"title\":\"测试视频\",\"p\":2,\"source\":\"asr\",\"parts\":3,")
            append("\"truncated\":true,\"total_chars\":5000,\"covered_chars\":3000,\"covered_sec\":600,")
            append("\"stale\":true,\"output_truncated\":true,\"uploader\":\"UP主\",\"duration\":1200,")
            append("\"ima\":{\"ok\":false,\"msg\":\"重名\"}}\r\n\r\n")
            append("data: {\"type\":\"error_message\",\"content\":\"归档警告\"}\r\n\r\n")
            append("data: [DONE]\r\n\r\n")
        }
        val events = BiliClient.parseSseEvents(raw)
        val result = BiliClient.buildResultFromEvents(events, "BV1TestDemo1", 1, nowMs = 999L)
        assertEquals("expired", result.subtitleStatus)
        assertEquals("asr", result.source)
        assertEquals(3, result.parts)
        assertEquals(2, result.p)
        assertEquals("测试视频", result.title)
        assertEquals("UP主", result.uploader)
        assertEquals(1200, result.duration)
        assertTrue(result.truncated)
        assertTrue(result.stale)
        assertTrue(result.outputTruncated)
        assertEquals(false, result.imaOk)
        assertEquals("重名", result.imaMsg)
        assertEquals("归档警告", result.warning)
        assertEquals("# 标题\n正文内容", result.summary)
    }

    @Test(expected = IllegalStateException::class)
    fun sseParserThrowsOnFatalErrorWithoutSummary() {
        val raw = """
            data: {"type":"error_message","content":"模型不可用"}

            data: [DONE]
        """.trimIndent()
        val events = BiliClient.parseSseEvents(raw)
        BiliClient.buildResultFromEvents(events, "BV1TestDemo1", 1, nowMs = 1L)
    }

    // ---------- BiliMarkdown ----------

    @Test
    fun markdownStripsTitleEchoButKeepsSectionH1() {
        val (_, base1) = BiliMarkdown.stripTitleEcho("# 视频原标题\n\n## 概览", "视频原标题")
        assertEquals(0, base1)
        val (kept, base2) = BiliMarkdown.stripTitleEcho("# 概览\n\n内容", "不同标题")
        assertEquals(1, base2)
        assertTrue(kept.startsWith("# 概览"))
    }

    @Test
    fun markdownParsesHeadingsBulletsBoldAndTimestamps() {
        val md = """
            # 我的视频标题
            ## 背景与动机 [02:15]
            - **重点**：在 [03:40] 提到核心方案
            段落包含 [1:02:03] 时间戳
        """.trimIndent()
        val blocks = BiliMarkdown.parse(md, "我的视频标题")
        assertEquals(3, blocks.size)
        val h = blocks[0] as BiliMdBlock.Heading
        assertEquals(2, h.level)
        assertEquals(BiliInlineSpan.Timestamp("02:15", 135), h.trailingTimestamp)
        val b = blocks[1] as BiliMdBlock.BulletItem
        assertEquals(BiliInlineSpan.Bold("重点"), b.spans[0])
        assertEquals(BiliInlineSpan.Timestamp("03:40", 220), b.spans[2])
        val p = blocks[2] as BiliMdBlock.Paragraph
        assertEquals(BiliInlineSpan.Timestamp("1:02:03", 3723), p.spans[1])
    }

    @Test
    fun markdownParsesBlockquoteInlineCodeAndDividers() {
        val md = """
            > **核心观点**：使用 `ffmpeg` 处理 [01:30]
            >
            - 调用 `yt-dlp` 下载音频
            ---
            ***
            ___
            正文里的 `code` 片段
        """.trimIndent()
        val blocks = BiliMarkdown.parse(md, "标题")
        assertEquals(6, blocks.size)

        val quote = blocks[0] as BiliMdBlock.Blockquote
        assertEquals(
            listOf(
                BiliInlineSpan.Bold("核心观点"),
                BiliInlineSpan.Plain("：使用 "),
                BiliInlineSpan.Code("ffmpeg"),
                BiliInlineSpan.Plain(" 处理 "),
                BiliInlineSpan.Timestamp("01:30", 90),
            ),
            quote.spans,
        )

        val bullet = blocks[1] as BiliMdBlock.BulletItem
        assertEquals(BiliInlineSpan.Code("yt-dlp"), bullet.spans[1])

        assertTrue(blocks[2] is BiliMdBlock.Divider)
        assertTrue(blocks[3] is BiliMdBlock.Divider)
        assertTrue(blocks[4] is BiliMdBlock.Divider)

        val paragraph = blocks[5] as BiliMdBlock.Paragraph
        assertEquals(BiliInlineSpan.Code("code"), paragraph.spans[1])
    }

    // ---------- BiliStore ----------

    @Test
    fun storeValidatesConfigSingleSubmitSkipAiResetAndGracePeriod() = runTest {
        var clock = 1_000_000L
        val secretStore = EncryptingSecretStore(FakeCrypto(), FakeBackend())
        val storage = FakeLocalStorage()
        val api = FakeBiliApi()
        val store = BiliStore(secretStore, api, storage, nowMs = { clock }, backgroundScope = backgroundScope)

        // Rejects insecure public http
        assertTrue(store.saveConfig("http://public.example.com", "tok", "").isFailure)
        assertTrue(store.saveConfig("https://bili.example.com", "tok", "").isSuccess)
        assertTrue(store.state.value.config.isReady)
        assertFalse(store.state.value.config.hasSessdata)

        // Without SESSDATA, skipAiSubtitle cannot be enabled
        store.setSkipAiSubtitle(true)
        assertFalse(store.state.value.skipAiSubtitle)

        // Enabling SESSDATA allows skipAiSubtitle
        assertTrue(store.saveConfig("https://bili.example.com", "tok", "sess").isSuccess)
        assertTrue(store.state.value.config.hasSessdata)

        // Empty and non-Bili texts fail without calling API
        assertFalse(store.submitFromText("   ").ok)
        assertFalse(store.submitFromText("hello world").ok)
        assertEquals(0, api.submitCalls)

        // Multi-link paste submits only the first link and auto-resets skipAiSubtitle on success
        store.setSkipAiSubtitle(true)
        assertTrue(store.state.value.skipAiSubtitle)
        api.nextSubmit = Result.success(
            BiliSubmitOutcome(
                accepted = true,
                running = true,
                stage = "下载音轨",
                bv = "BV1TestDemo1",
                p = 1,
            ),
        )
        val submitFb = store.submitFromText("BV1TestDemo1 BV1AAAAAAAAA")
        assertTrue(submitFb.ok)
        assertNull(submitFb.openDetail)
        assertEquals(1, api.submitCalls)
        assertEquals(true, api.lastSkipAi)
        assertTrue(submitFb.message.contains("已取第 1 条链接"))
        assertFalse(store.state.value.skipAiSubtitle)
        assertEquals("BV1TestDemo1", store.state.value.tasks.first().bv)
        assertEquals(BiliTaskState.RUNNING, store.state.value.tasks.first().state)

        // Within 2-minute grace window, remote "missing" is ignored
        api.nextStatus = Result.success(
            listOf(BiliStatusItem("BV1TestDemo1", 1, BiliTaskState.MISSING)),
        )
        clock += 60_000L
        assertFalse(store.refreshStatus().getOrThrow().changed)
        assertEquals(BiliTaskState.RUNNING, store.state.value.tasks.first().state)

        // Past 2-minute grace window, remote "missing" applies
        clock += 120_000L
        assertTrue(store.refreshStatus().getOrThrow().changed)
        assertEquals(BiliTaskState.MISSING, store.state.value.tasks.first().state)

        // Clear tasks preserves config
        store.clearTasks()
        assertTrue(store.state.value.tasks.isEmpty())
        assertTrue(store.state.value.config.isReady)
    }

    @Test
    fun storeHotCacheSubmitOpensDetailAndUsesLocalCache() = runTest {
        val secretStore = EncryptingSecretStore(FakeCrypto(), FakeBackend())
        val storage = FakeLocalStorage()
        val api = FakeBiliApi()
        val store = BiliStore(secretStore, api, storage, nowMs = { 5000L }, backgroundScope = backgroundScope)
        store.saveConfig("https://bili.example.com", "tok", "")

        val cached = BiliSummaryResult(
            bv = "BV1TestDemo1",
            p = 1,
            title = "缓存视频",
            uploader = "测试 UP 主",
            duration = 320,
            summary = "## 概览\n正文",
            cached = true,
            imaOk = true,
        )
        api.nextSubmit = Result.success(
            BiliSubmitOutcome(
                accepted = true,
                running = false,
                result = cached,
                bv = cached.bv,
                p = cached.p,
            ),
        )
        val fb = store.submitFromText("BV1TestDemo1")
        assertEquals("BV1TestDemo1" to 1, fb.openDetail)
        assertEquals("测试 UP 主", store.state.value.tasks.first().uploader)
        assertEquals(320, store.state.value.tasks.first().duration)

        // Re-opening hits local cache with 0 stream calls
        store.openTask("BV1TestDemo1", 1, this)
        assertNotNull(store.state.value.detailResult)
        assertEquals("缓存视频", store.state.value.detailResult?.title)
        assertEquals(0, api.streamCalls)
    }

    @Test
    fun storeHydratesUploaderAndDurationFromCacheOnInitAndOpenWithoutReordering() = runTest {
        val secretStore = EncryptingSecretStore(FakeCrypto(), FakeBackend())
        val storage = FakeLocalStorage()
        storage.saveTasks(
            listOf(
                BiliTask(bv = "BV1FirstItem", p = 1, title = "第一条", at = 2000L, state = BiliTaskState.SUMMARY_READY),
                BiliTask(bv = "BV1OlderItem", p = 1, title = "第二条", at = 1000L, state = BiliTaskState.SUMMARY_READY),
            ),
        )
        storage.saveResult(
            BiliSummaryResult(
                bv = "BV1OlderItem",
                p = 1,
                title = "第二条",
                uploader = "老 UP 主",
                duration = 600,
                summary = "正文",
            ),
        )

        val store = BiliStore(secretStore, FakeBiliApi(), storage, nowMs = { 5000L }, backgroundScope = backgroundScope)
        val afterInit = store.state.value.tasks
        assertEquals(listOf("BV1FirstItem", "BV1OlderItem"), afterInit.map { it.bv })
        assertEquals("老 UP 主", afterInit[1].uploader)
        assertEquals(600, afterInit[1].duration)

        // Verify openTask hydrates in place without reordering when cache appears after init
        val storage2 = FakeLocalStorage()
        storage2.saveTasks(
            listOf(
                BiliTask(bv = "BV1TopItem11", p = 1, title = "置顶", at = 3000L, state = BiliTaskState.SUMMARY_READY),
                BiliTask(bv = "BV1SecondItm", p = 1, title = "次条", at = 2000L, state = BiliTaskState.SUMMARY_READY),
            ),
        )
        val store2 = BiliStore(secretStore, FakeBiliApi(), storage2, nowMs = { 5000L }, backgroundScope = backgroundScope)
        storage2.saveResult(
            BiliSummaryResult(
                bv = "BV1SecondItm",
                p = 1,
                title = "次条",
                uploader = "补全 UP 主",
                duration = 240,
                summary = "正文",
            ),
        )
        store2.openTask("BV1SecondItm", 1, this)
        val afterOpen = store2.state.value.tasks
        assertEquals(listOf("BV1TopItem11", "BV1SecondItm"), afterOpen.map { it.bv })
        assertEquals("补全 UP 主", afterOpen[1].uploader)
        assertEquals(240, afterOpen[1].duration)
        assertEquals("补全 UP 主", storage2.loadTasks()[1].uploader)
    }

    @Test
    fun shortLinkSubmitResolvesAndDoesNotPoisonCacheOnFailure() = runTest {
        val secretStore = EncryptingSecretStore(FakeCrypto(), FakeBackend())
        val storage = FakeLocalStorage()
        val api = FakeBiliApi()
        val store = BiliStore(
            secretStore,
            api,
            storage,
            nowMs = { 10_000L },
            backgroundScope = backgroundScope,
        )
        store.saveConfig("https://bili.example.com", "tok", "sess")
        store.setSkipAiSubtitle(true)

        // 1. Temporary short link failure reports submitError and preserves skipAiSubtitle for retry
        api.nextShort = Result.failure(IllegalStateException("短链打开超时"))
        val failFb = store.submitFromText("【失败测试】 https://b23.tv/fail123")
        assertFalse("failing short submit should fail", failFb.ok)
        assertNotNull("submitError should explain failure", store.state.value.submitError)
        assertTrue("skipAiSubtitle should be preserved on failure", store.state.value.skipAiSubtitle)

        // 2. Retrying after recovery resolves, submits with skipAi=true, and resets the switch
        api.nextShort = Result.success(BiliRef("BV1RetryOk12", 2))
        api.nextSubmit = Result.success(
            BiliSubmitOutcome(
                accepted = true,
                running = true,
                stage = "已受理",
                bv = "BV1RetryOk12",
                p = 2,
            ),
        )
        val okFb = store.submitFromText("【失败测试】 https://b23.tv/fail123")
        assertTrue("submit retry should succeed: ${okFb.message}", okFb.ok)
        assertEquals(true, api.lastSkipAi)
        assertFalse("skipAiSubtitle should reset after success", store.state.value.skipAiSubtitle)
        assertEquals("BV1RetryOk12", store.state.value.tasks.first().bv)
        assertEquals(2, store.state.value.tasks.first().p)
    }

    // ---------- Fakes ----------

    private class FakeBiliApi : BiliApi {
        var nextShort: Result<BiliRef> = Result.success(BiliRef("BV1TestDemo1", 1))
        var nextSubmit: Result<BiliSubmitOutcome> = Result.failure(IllegalStateException("unset"))
        var nextStatus: Result<List<BiliStatusItem>> = Result.success(emptyList())
        var submitCalls = 0
        var lastSkipAi: Boolean? = null
        var streamCalls = 0

        override suspend fun resolveShortUrl(shortUrl: String): Result<BiliRef> = nextShort

        override suspend fun submitAsync(
            config: BiliConfig,
            bv: String,
            p: Int,
            skipAi: Boolean,
        ): Result<BiliSubmitOutcome> {
            submitCalls++
            lastSkipAi = skipAi
            return nextSubmit
        }

        override suspend fun fetchSummaryStream(
            config: BiliConfig,
            bv: String,
            p: Int,
            skipAi: Boolean,
            onStage: (String) -> Unit,
        ): Result<BiliSummaryResult> {
            streamCalls++
            return Result.failure(IllegalStateException("unexpected stream"))
        }

        override suspend fun fetchStatus(
            config: BiliConfig,
            tasks: List<BiliTask>,
        ): Result<List<BiliStatusItem>> = nextStatus

        override suspend fun checkLogin(
            config: BiliConfig,
            sessdata: String,
        ): Result<BiliLoginCheckResult> = Result.success(BiliLoginCheckResult(ok = true, name = "demo"))
    }

    private class FakeLocalStorage : BiliLocalStorage {
        private var tasks: List<BiliTask> = emptyList()
        private val results = LinkedHashMap<String, BiliSummaryResult>()

        override fun loadTasks(): List<BiliTask> = tasks
        override fun saveTasks(tasks: List<BiliTask>) {
            this.tasks = tasks
        }

        override fun loadResult(bv: String, p: Int): BiliSummaryResult? =
            results[BiliRefs.taskKey(bv, p)]

        override fun saveResult(result: BiliSummaryResult) {
            results[BiliRefs.taskKey(result.bv, result.p)] = result
        }

        override fun removeResult(bv: String, p: Int) {
            results.remove(BiliRefs.taskKey(bv, p))
        }

        override fun clearAll() {
            tasks = emptyList()
            results.clear()
        }
    }

    private class FakeCrypto : SecretCrypto {
        override fun encrypt(plaintext: ByteArray): String = Base64.getEncoder().encodeToString(plaintext)
        override fun decrypt(encoded: String): ByteArray = Base64.getDecoder().decode(encoded)
    }

    private class FakeBackend : KeyValueBackend {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun snapshot(keys: Collection<String>): Map<String, String?> = keys.associateWith { map[it] }
        override fun commitBatch(updates: Map<String, String?>): Boolean {
            for ((k, v) in updates) {
                if (v == null) map.remove(k) else map[k] = v
            }
            return true
        }
        override fun keysWithPrefix(prefix: String): Set<String> = map.keys.filter { it.startsWith(prefix) }.toSet()
    }
}
