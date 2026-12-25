package cn.coppea.mytool

import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.feature.gist.GistApi
import cn.coppea.mytool.feature.gist.GistConfig
import cn.coppea.mytool.feature.gist.GistConflictException
import cn.coppea.mytool.feature.gist.GistDoc
import cn.coppea.mytool.feature.gist.GistEditorMode
import cn.coppea.mytool.feature.gist.GistFile
import cn.coppea.mytool.feature.gist.GistListItem
import cn.coppea.mytool.feature.gist.GistRefs
import cn.coppea.mytool.feature.gist.GistStore
import cn.coppea.mytool.feature.gist.GIST_MAX_FILE_BYTES
import cn.coppea.mytool.feature.gist.MihomoConfigPatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GistTest {

    private val sampleMihomoConfig = """
        # 以下修改自定义
        proxies:
          # 主分组
          - {type: ss, name: node-a, server: 1.1.1.1, port: 20001, udp: true, password: "j", cipher: aes-256-gcm}
          - {type: ss, name: node-b, server: 1.2.3.4, port: 20001, udp: true, password: "rug", cipher: aes-256-gcm}

          # 备用分组
          - {type: ss, name: node-c, server: 1.2.3.4, port: 20001, udp: true, password: "1tr", cipher: aes-256-gcm}

          # 示例节点A，每月100G
          - {"type":"vless","name":"node-d","server":"1.2.3.4","port":20002,"uuid":"123e4567-e89b-12d3-a456-426614174000","udp":true,"tls":true,"flow":"xtls-rprx-vision","servername":"example.com","client-fingerprint":"chrome","reality-opts":{"public-key":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","short-id":"000000000001","support-x25519mlkem768":true}}

        # 锚点，用于简化配置
        names1: &name1 "node-d"
        names2: &name2 "node-c"
        names3: &name3 "node-a"
        names4: &name4 "node-b"
        #names5: &name5 "node-e"

        # 以上修改自定义

        # 锚点，用于简化配置
        pp: &pp {type: http, interval: 86400}
        pr: &pr {type: select, proxies: [默认,自动回退,AI,自动选择,DIRECT]}
        pg: &pg {type: url-test, interval: 60}
        pf: &pf {type: fallback, interval: 120}

        proxy-providers:
          #AirPort: { <<: *pp, url: "https://example.com/sub"}

        proxy-groups:
          - { name: 默认, type: select, proxies: [自动回退,*name1,*name3,*name4,*name2]}
          - { name: 自动回退, <<: *pf, proxies: [*name1,*name2,*name3,*name4,自动选择]}
          - { name: AI, <<: *pf, proxies: [*name3,*name4,*name2]}
          - { name: 视频, <<: *pf, proxies: [*name1,*name2,*name3,*name4,自动选择]}
          - { name: 其他, <<: *pr}
          - { name: 自动选择, <<: *pg, include-all: true, exclude-type: direct, tolerance: 10}

          #分隔,下面是地区分组
          #- { name: 谷歌, <<: *pr}
          #- { name: 电报, <<: *pr}
          #- { name: 香港, <<: *pg, include-all: true, exclude-type: direct, filter: "(?i)(?!直连)(港|hongkong|hong kong)"}
          #- { name: 日本, <<: *pg, include-all: true, exclude-type: direct, filter: "(?i)(?!直连)(日本|jp|japan)"}
          #- { name: 美国, <<: *pg, include-all: true, exclude-type: direct, filter: "(?i)(?!直连)(美|us|unitedstates|united states)"}

        rules:
          - DOMAIN-SUFFIX,cdn.oaistatic.com,AI
          - MATCH,其他

        dns:
          enable: true
          enhanced-mode: fake-ip
    """.trimIndent()

    @Test
    fun parseGistRefHandlesUrlsGitSuffixAndBareId() {
        assertEquals("a1b2c3d4e5", GistRefs.parseGistRef("a1b2c3d4e5"))
        assertEquals("a1b2c3d4e5", GistRefs.parseGistRef("A1B2C3D4E5.git"))
        assertEquals(
            "a1b2c3d4e5f6",
            GistRefs.parseGistRef("https://gist.github.com/coppea/a1b2c3d4e5f6"),
        )
        assertEquals(
            "a1b2c3d4e5f6",
            GistRefs.parseGistRef("https://gist.github.com/a1b2c3d4e5f6.git?foo=1"),
        )
        assertEquals("", GistRefs.parseGistRef("https://example.com/not-a-gist"))
        assertEquals("", GistRefs.parseGistRef("xyz"))
    }

    @Test
    fun parsesRealMihomoConfigAndIgnoresTemplateAnchors() {
        assertTrue(MihomoConfigPatcher.isMihomoConfig(sampleMihomoConfig))
        assertFalse(MihomoConfigPatcher.isMihomoConfig("#EXTM3U\nhttps://example.com/live.m3u8"))

        val doc = MihomoConfigPatcher.parse(sampleMihomoConfig)
        assertEquals(4, doc.proxies.size)
        assertEquals(listOf("node-a", "node-b", "node-c", "node-d"), doc.proxies.map { it.name })
        assertEquals("主分组", doc.proxies[0].comment)
        assertEquals("vless", doc.proxies[3].type)
        assertTrue(doc.proxies[3].isJsonStyle)
        assertEquals(20002, doc.proxies[3].port)

        // Only scalar name anchors, NOT pp / pr / pg / pf.
        assertEquals(5, doc.anchors.size)
        assertEquals(listOf("name1", "name2", "name3", "name4", "name5"), doc.anchors.map { it.alias })
        assertTrue(doc.anchors[0].enabled)
        assertFalse(doc.anchors[4].enabled)
        assertEquals("node-e", doc.anchors[4].target)

        // 6 active + 5 commented regional groups
        assertEquals(11, doc.groups.size)
        assertEquals(6, doc.groups.count { it.enabled })
        assertEquals(5, doc.groups.count { !it.enabled && it.isRegional })
        assertEquals(listOf("*name3", "*name4", "*name2"), doc.groups[2].members)

        val jumps = MihomoConfigPatcher.findSectionLines(sampleMihomoConfig).map { it.key }
        assertTrue(jumps.containsAll(listOf("proxies", "anchors", "groups", "rules", "dns")))
    }

    @Test
    fun surgicalPatchesPreserveStaticTailVerbatim() {
        val originalTail = sampleMihomoConfig.substring(sampleMihomoConfig.indexOf("rules:"))

        // 1. Toggle proxy off
        val doc1 = MihomoConfigPatcher.parse(sampleMihomoConfig)
        val toggled = MihomoConfigPatcher.toggleProxyEnabled(sampleMihomoConfig, doc1.proxies[0], false)
        assertTrue(toggled.contains("  # - {type: ss, name: node-a"))
        assertTrue(toggled.endsWith(originalTail))
        val issuesAfterDisable = MihomoConfigPatcher.validate(toggled)
        assertTrue(issuesAfterDisable.any { it.message.contains("name3") })

        // 2. Rename proxy and sync anchors
        val renamed = MihomoConfigPatcher.updateProxy(
            content = sampleMihomoConfig,
            item = doc1.proxies[3],
            newName = "node-d-renamed",
            newServer = "9.9.9.9",
            newPort = 443,
            newComment = "示例节点A200G",
            syncAnchors = true,
        )
        assertTrue(renamed.contains("\"name\":\"node-d-renamed\""))
        assertTrue(renamed.contains("\"server\":\"9.9.9.9\""))
        assertTrue(renamed.contains("\"port\":443"))
        assertTrue(renamed.contains("names1: &name1 \"node-d-renamed\""))
        assertTrue(renamed.contains("# 示例节点A200G"))
        assertTrue(renamed.contains("\"public-key\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\""))
        assertTrue(renamed.endsWith(originalTail))

        // 3. Reorder group members
        val aiGroup = doc1.groups.first { it.name == "AI" }
        val reordered = MihomoConfigPatcher.updateGroupMembers(
            sampleMihomoConfig,
            aiGroup,
            listOf("*name2", "*name3", "*name4"),
        )
        assertTrue(reordered.contains("- { name: AI, <<: *pf, proxies: [*name2,*name3,*name4]}"))
        assertTrue(reordered.endsWith(originalTail))

        // 4. Toggle regional group on
        val hkGroup = doc1.groups.first { it.name == "香港" }
        val regionalOn = MihomoConfigPatcher.toggleGroupEnabled(sampleMihomoConfig, hkGroup, true)
        assertTrue(regionalOn.contains("  - { name: 香港,"))
        assertTrue(regionalOn.endsWith(originalTail))

        // 5. Anchor rebind & toggle
        val a5 = doc1.anchors.first { it.alias == "name5" }
        val a5On = MihomoConfigPatcher.toggleAnchorEnabled(sampleMihomoConfig, a5, true)
        assertTrue(a5On.contains("names5: &name5 \"node-e\""))
        val a5Rebound = MihomoConfigPatcher.updateAnchorTarget(a5On, MihomoConfigPatcher.parse(a5On).anchors[4], "node-a")
        assertTrue(a5Rebound.contains("names5: &name5 \"node-a\""))
        assertTrue(a5Rebound.endsWith(originalTail))

        // 6. Add anchor
        val withAnchor = MihomoConfigPatcher.addAnchor(sampleMihomoConfig, "names6", "name6", "node-d")
        assertTrue(withAnchor.contains("names6: &name6 \"node-d\""))
        assertTrue(withAnchor.endsWith(originalTail))
    }

    @Test
    fun shareLinkInsertAndInPlaceReplaceWorkViaSub2ClashEngine() {
        val sampleLink =
            "ss://YWVzLTI1Ni1nY206cGFzczEyMw@203.0.113.10:8388#jp-test"

        val inserted = MihomoConfigPatcher.insertProxiesFromShareLinks(
            sampleMihomoConfig,
            sampleLink,
            comment = "日本测试",
        ).getOrThrow()
        assertEquals(1, inserted.second)
        assertTrue(inserted.first.contains("# 日本测试"))
        assertTrue(inserted.first.contains("\"name\":\"jp-test\""))
        assertTrue(inserted.first.contains("\"server\":\"203.0.113.10\""))

        val doc = MihomoConfigPatcher.parse(sampleMihomoConfig)
        val replaced = MihomoConfigPatcher.replaceProxyFromShareLink(
            sampleMihomoConfig,
            doc.proxies[0], // node-a
            sampleLink,
        ).getOrThrow()
        assertEquals("node-a", replaced.second)
        assertTrue(replaced.first.contains("\"name\":\"node-a\""))
        assertTrue(replaced.first.contains("\"server\":\"203.0.113.10\""))
        assertTrue(MihomoConfigPatcher.validate(replaced.first).isEmpty())
    }

    @Test
    fun deleteProxyKeepsSharedCommentAndRemovesExclusiveComment() {
        val doc = MihomoConfigPatcher.parse(sampleMihomoConfig)
        // node-a shares `# 主分组` with node-b
        val afterDeleteShared = MihomoConfigPatcher.deleteProxy(sampleMihomoConfig, doc.proxies[0])
        assertFalse(afterDeleteShared.contains("name: node-a"))
        assertTrue(afterDeleteShared.contains("# 主分组"))

        // node-d has its own exclusive comment `# 示例节点A，每月100G`
        val afterDeleteExclusive = MihomoConfigPatcher.deleteProxy(sampleMihomoConfig, doc.proxies[3])
        assertFalse(afterDeleteExclusive.contains("name\":\"node-d"))
        assertFalse(afterDeleteExclusive.contains("示例节点A"))
    }

    @Test
    fun storeHandlesTruncatedReadOnlyAndOptimisticConflict() = runTest {
        val secrets = InMemorySecretStore()
        val remoteV2 = GistDoc(
            id = "abcdef1234",
            description = "mihomo",
            files = listOf(
                GistFile(
                    name = "mihomo.yaml",
                    content = sampleMihomoConfig + "\n# remote v2",
                    truncated = false,
                    rawUrl = "",
                    size = 500L,
                ),
            ),
            version = "v2",
            updatedAt = "2026-12-25T10:00:00Z",
        )
        var throwConflict = true
        val fakeApi = object : GistApi {
            override suspend fun listGists(config: GistConfig, perPage: Int): List<GistListItem> = emptyList()
            override suspend fun getGist(config: GistConfig, gistId: String): GistDoc = GistDoc(
                id = gistId,
                description = "mihomo",
                files = listOf(
                    GistFile("mihomo.yaml", sampleMihomoConfig, truncated = false, rawUrl = "", size = 400L),
                    GistFile("huge.log", "partial", truncated = true, rawUrl = "", size = (GIST_MAX_FILE_BYTES + 10).toLong()),
                ),
                version = "v1",
                updatedAt = "2026-12-25T09:00:00Z",
            )
            override suspend fun saveFile(
                config: GistConfig,
                gistId: String,
                fileName: String,
                content: String,
                baseVersion: String,
                force: Boolean,
            ): GistDoc {
                if (throwConflict && !force) throw GistConflictException(remoteV2)
                return GistDoc(
                    id = gistId,
                    description = "mihomo",
                    files = listOf(GistFile(fileName, content, truncated = false, rawUrl = "", size = content.length.toLong())),
                    version = "v3",
                    updatedAt = "2026-12-25T10:05:00Z",
                )
            }
        }

        val store = GistStore(secrets, fakeApi)
        assertTrue(store.saveConfig("tok-test", "https://gist.github.com/u/abcdef1234").isSuccess)
        store.loadInitialIfNeeded()
        // Alphabetically huge.log sorts before mihomo.yaml
        assertEquals("huge.log", store.state.value.activeFileName)
        assertTrue(store.state.value.isReadOnly)
        assertFalse(store.state.value.isDirty)
        store.updateDraft("should be ignored")
        assertEquals("partial", store.state.value.draftContent)

        // Switch to mihomo.yaml -> auto VISUAL mode
        store.selectFile("mihomo.yaml")
        assertEquals(GistEditorMode.VISUAL, store.state.value.mode)
        store.updateDraft(sampleMihomoConfig + "\n# local edit")
        assertTrue(store.state.value.isDirty)

        // Conflict triggers conflictDoc
        val conflictRes = store.saveCurrent(force = false)
        assertTrue(conflictRes.isFailure)
        assertNotNull(store.state.value.conflictDoc)

        // Force save succeeds and clears dirty flag
        throwConflict = false
        val forced = store.saveCurrent(force = true)
        assertTrue(forced.isSuccess)
        assertFalse(store.state.value.isDirty)
        assertEquals("v3", store.state.value.doc?.version)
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
