package cn.coppea.mytool.feature.subconv

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

class Sub2ClashEngineTest {
    private val validUuid = "123e4567-e89b-12d3-a456-426614174000"
    private val validPbk = "A".repeat(43)

    @Test
    fun parsesVlessRealityVisionAndOptionalMlkemFlag() {
        val link = "vless://$validUuid@example.com:443" +
            "?encryption=none&flow=xtls-rprx-vision-udp443&security=reality" +
            "&sni=sni.example.com&fp=chrome&alpn=h2,http/1.1" +
            "&pbk=$validPbk&sid=abcd12&type=tcp&pqv=xyz123&support-x25519mlkem768=1#HK%2001"

        val result = Sub2ClashEngine.parseSubscription(link)
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(1, result.stats.total)
        assertEquals(mapOf("vless" to 1), result.stats.byType)

        val p = result.proxies.single()
        assertEquals("HK 01", p.str("name"))
        assertEquals("vless", p.str("type"))
        assertEquals("example.com", p.str("server"))
        assertEquals(443, p.int("port"))
        assertEquals("xtls-rprx-vision", p.str("flow"))
        assertNull(p["encryption"])
        assertEquals("true", p["tls"]?.jsonPrimitive?.content)
        assertEquals("sni.example.com", p.str("servername"))
        assertEquals("chrome", p.str("client-fingerprint"))
        assertEquals(listOf("h2", "http/1.1"), (p["alpn"] as JsonArray).map { it.jsonPrimitive.content })

        val ro = p["reality-opts"] as JsonObject
        assertEquals(validPbk, ro.str("public-key"))
        assertEquals("abcd12", ro.str("short-id"))
        assertEquals("true", ro["support-x25519mlkem768"]?.jsonPrimitive?.content)

        // pqv is reported as upstream-unsupported
        assertEquals(1, result.unknown.size)
        assertEquals(listOf("pqv"), result.unknown[0].upstream)
        assertTrue(result.unknown[0].mlkemOn)

        // Output format: single-line JSON flow mapping without proxies: header
        assertEquals(1, result.yamlLines.size)
        assertTrue(result.yamlLines[0].startsWith("- {"))
        assertFalse(result.yamlText.contains("proxies:"))
    }

    @Test
    fun parsesVlessWsHttpUpgradeAndFallsBackSniFromHost() {
        val link = "vless://$validUuid@edge.example.com:8443" +
            "?security=tls&type=httpupgrade&host=ws.example.com&path=/ray&ed=2048#WS"

        val result = Sub2ClashEngine.parseSubscription(link)
        assertTrue(result.errors.isEmpty())
        val p = result.proxies.single()
        assertEquals("ws", p.str("network"))
        assertEquals("ws.example.com", p.str("servername"))

        val wsOpts = p["ws-opts"] as JsonObject
        assertEquals("/ray", wsOpts.str("path"))
        assertEquals("true", wsOpts["v2ray-http-upgrade"]?.jsonPrimitive?.content)
        assertEquals(2048, wsOpts.int("max-early-data"))
        assertEquals("Sec-WebSocket-Protocol", wsOpts.str("early-data-header-name"))
    }

    @Test
    fun rejectsInvalidVlessConfigurations() {
        val badUuid = Sub2ClashEngine.parseSubscription("vless://not-a-uuid@a.example:443?security=tls#Bad")
        assertEquals(1, badUuid.errors.size)

        val missingPbk = Sub2ClashEngine.parseSubscription("vless://$validUuid@a.example:443?security=reality#Bad")
        assertEquals(1, missingPbk.errors.size)

        val oddSid = Sub2ClashEngine.parseSubscription(
            "vless://$validUuid@a.example:443?security=reality&pbk=$validPbk&sid=abc#Bad",
        )
        assertEquals(1, oddSid.errors.size)

        val noneWithSni = Sub2ClashEngine.parseSubscription(
            "vless://$validUuid@a.example:443?security=none&sni=s.example#Bad",
        )
        assertEquals(1, noneWithSni.errors.size)

        val flowOnWs = Sub2ClashEngine.parseSubscription(
            "vless://$validUuid@a.example:443?security=tls&type=ws&flow=xtls-rprx-vision#Bad",
        )
        assertEquals(1, flowOnWs.errors.size)

        val grpcMulti = Sub2ClashEngine.parseSubscription(
            "vless://$validUuid@a.example:443?security=tls&type=grpc&mode=multi#Bad",
        )
        assertEquals(1, grpcMulti.errors.size)
    }

    @Test
    fun parsesSsSip002AndLegacyAndPlugins() {
        val userB64 = Base64.getEncoder().encodeToString("aes-256-gcm:secretpass".toByteArray(StandardCharsets.UTF_8))
        val sip002 = "ss://$userB64@ss.example.com:8388?plugin=obfs-local;obfs=http;obfs-host=bing.com&udp=0&uot=1#SS1"
        val legacyRaw = "chacha20-ietf-poly1305:pw123@legacy.example.com:9000"
        val legacyB64 = Base64.getEncoder().encodeToString(legacyRaw.toByteArray(StandardCharsets.UTF_8))
        val legacy = "ss://$legacyB64#SS2"

        val result = Sub2ClashEngine.parseSubscription("$sip002\n$legacy")
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(2, result.stats.total)

        val p1 = result.proxies[0]
        assertEquals("aes-256-gcm", p1.str("cipher"))
        assertEquals("false", p1["udp"]?.jsonPrimitive?.content)
        assertEquals("true", p1["udp-over-tcp"]?.jsonPrimitive?.content)
        assertEquals("obfs", p1.str("plugin"))

        val p2 = result.proxies[1]
        assertEquals("legacy.example.com", p2.str("server"))
        assertEquals(9000, p2.int("port"))
        assertEquals("true", p2["udp"]?.jsonPrimitive?.content)
    }

    @Test
    fun decodesBase64SubscriptionWithUtf8NamesAndHandlesDedupeAndReservedNames() {
        val raw = listOf(
            "proxies:",
            "vless://$validUuid@a.example.com:443?security=tls#香港-01",
            "vless://$validUuid@a.example.com:443?security=tls#重复节点",
            "vless://$validUuid@b.example.com:443?security=tls#hongkong-01",
            "vless://$validUuid@c.example.com:443?security=tls#HONGKONG-01",
            "vless://$validUuid@d.example.com:443?security=tls#DIRECT",
        ).joinToString("\n")
        val encoded = Base64.getEncoder().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))

        val result = Sub2ClashEngine.parseSubscription(encoded)
        assertTrue(result.errors.isEmpty())
        assertEquals(1, result.stats.skipped)
        assertEquals(1, result.stats.duplicated)
        assertEquals(4, result.stats.total)

        val names = result.proxies.map { it.str("name") }
        assertEquals(listOf("香港-01", "hongkong-01", "HONGKONG-01-2", "Node - DIRECT"), names)
    }

    @Test
    fun detectsSubscriptionUrlsUnsupportedProtocolsAndInputCap() {
        val res = Sub2ClashEngine.parseSubscription(
            listOf(
                "https://sub.example.com/feed",
                "sub.example.com/feed",
                "vmess://abc",
            ).joinToString("\n"),
        )
        assertEquals(3, res.errors.size)
        assertEquals(Sub2ClashEngine.SUB_URL_HINT, res.errors[0].reason)
        assertEquals(Sub2ClashEngine.SUB_URL_HINT, res.errors[1].reason)
        assertTrue(res.errors[2].reason.contains("vmess"))

        val oversized = "a".repeat(Sub2ClashEngine.MAX_INPUT_CHARS + 1)
        val capRes = Sub2ClashEngine.parseSubscription(oversized)
        assertEquals(1, capRes.errors.size)
        assertEquals(0, capRes.errors[0].line)
    }

    @Test
    fun subconvPackageHasZeroNetworkImports() {
        val candidates = listOf(
            File("src/main/java/cn/coppea/mytool/feature/subconv"),
            File("app/src/main/java/cn/coppea/mytool/feature/subconv"),
        )
        val dir = candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate feature/subconv relative to ${File(".").absolutePath}")

        val forbidden = listOf("okhttp3", "HttpClientFactory", "HttpURLConnection", "java.net.URL(")
        val violations = mutableListOf<String>()
        dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText(StandardCharsets.UTF_8)
                for (token in forbidden) {
                    if (text.contains(token)) {
                        violations.add("${file.name} references '$token'")
                    }
                }
            }

        assertTrue("Offline invariant violated: ${violations.joinToString()}", violations.isEmpty())
    }

    private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.content.orEmpty()
    private fun JsonObject.int(key: String): Int = this[key]?.jsonPrimitive?.content?.toInt() ?: -1
}
