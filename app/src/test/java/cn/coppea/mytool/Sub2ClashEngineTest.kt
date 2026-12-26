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
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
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

        val grpcBogus = Sub2ClashEngine.parseSubscription(
            "vless://$validUuid@a.example:443?security=tls&type=grpc&mode=bogus#Bad",
        )
        assertEquals(1, grpcBogus.errors.size)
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
    fun rulesVersionMatchesLatestBaseline() {
        assertEquals("mihomo-2026-12", Sub2ClashEngine.RULES_VERSION)
    }

    @Test
    fun stripsIpv6BracketsForVlessAndShadowsocks() {
        val vlessV6 = "vless://$validUuid@[2001:db8::1]:443?security=tls&sni=v6.example#V6-VLESS"
        val userB64 = Base64.getEncoder().encodeToString("aes-256-gcm:pw".toByteArray(StandardCharsets.UTF_8))
        val ssSip002V6 = "ss://$userB64@[2001:db8::2]:8388#V6-SS1"
        val legacyRaw = "aes-256-gcm:pw@[2001:db8::3]:9000"
        val legacyB64 = Base64.getEncoder().encodeToString(legacyRaw.toByteArray(StandardCharsets.UTF_8))
        val ssLegacyV6 = "ss://$legacyB64#V6-SS2"

        val result = Sub2ClashEngine.parseSubscription("$vlessV6\n$ssSip002V6\n$ssLegacyV6")
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(3, result.stats.total)

        assertEquals("2001:db8::1", result.proxies[0].str("server"))
        assertEquals(443, result.proxies[0].int("port"))
        assertEquals("2001:db8::2", result.proxies[1].str("server"))
        assertEquals(8388, result.proxies[1].int("port"))
        assertEquals("2001:db8::3", result.proxies[2].str("server"))
        assertEquals(9000, result.proxies[2].int("port"))
    }

    @Test
    fun acceptsVlessTypeRawAsTcpWithVisionAndHttpHeader() {
        val visionLink = "vless://$validUuid@raw.example.com:443" +
            "?type=raw&flow=xtls-rprx-vision&security=reality&sni=sni.example.com&pbk=$validPbk#RawVision"
        val httpLink = "vless://$validUuid@raw2.example.com:80" +
            "?type=raw&headerType=http&host=a.example&path=/v&security=none#RawHttp"

        val result = Sub2ClashEngine.parseSubscription("$visionLink\n$httpLink")
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(2, result.stats.total)

        val p1 = result.proxies[0]
        assertEquals("xtls-rprx-vision", p1.str("flow"))
        assertNull(p1["network"])

        val p2 = result.proxies[1]
        assertEquals("http", p2.str("network"))
        val httpOpts = p2["http-opts"] as JsonObject
        assertEquals(listOf("/v"), (httpOpts["path"] as JsonArray).map { it.jsonPrimitive.content })
        val headers = httpOpts["headers"] as JsonObject
        assertEquals(listOf("a.example"), (headers["Host"] as JsonArray).map { it.jsonPrimitive.content })
    }

    @Test
    fun parsesSsV2rayPluginFlagTlsEscapesMuxAndShadowTlsAndRejectsUnknownPlugin() {
        val userB64 = Base64.getEncoder().encodeToString("aes-256-gcm:secret".toByteArray(StandardCharsets.UTF_8))
        val v2ray = "ss://$userB64@ss1.example.com:443" +
            "?plugin=v2ray-plugin;tls;mux=0;skip-cert-verify=1;host=ws.example.com;path=/ws\\;v\\=1#V2"
        val shadowTls = "ss://$userB64@ss2.example.com:443" +
            "?plugin=shadow-tls;host=st.example.com;password=pw;version=3#ST"
        val unknown = "ss://$userB64@ss3.example.com:8388?plugin=kcptun;mode=fast#Bad"

        val result = Sub2ClashEngine.parseSubscription("$v2ray\n$shadowTls\n$unknown")
        assertEquals(2, result.stats.total)
        assertEquals(1, result.errors.size)
        assertTrue(result.errors[0].reason.contains("kcptun"))

        val p1 = result.proxies[0]
        assertEquals("v2ray-plugin", p1.str("plugin"))
        val opts1 = p1["plugin-opts"] as JsonObject
        assertEquals("websocket", opts1.str("mode"))
        assertEquals("true", opts1["tls"]?.jsonPrimitive?.content)
        assertEquals("false", opts1["mux"]?.jsonPrimitive?.content)
        assertEquals("true", opts1["skip-cert-verify"]?.jsonPrimitive?.content)
        assertEquals("ws.example.com", opts1.str("host"))
        assertEquals("/ws;v=1", opts1.str("path"))

        val p2 = result.proxies[1]
        assertEquals("shadow-tls", p2.str("plugin"))
        val opts2 = p2["plugin-opts"] as JsonObject
        assertEquals("st.example.com", opts2.str("host"))
        assertEquals("pw", opts2.str("password"))
        assertEquals(3, opts2.int("version"))
    }

    @Test
    fun extractsWsEarlyDataFromEmbeddedPathQuery() {
        val link1 = "vless://$validUuid@ws1.example.com:443" +
            "?type=ws&path=%2Fws%3Fed%3D2048&security=tls&host=cdn.example.com#WS1"
        val link2 = "vless://$validUuid@ws2.example.com:443" +
            "?type=ws&path=%2Fws%3Ffoo%3Dbar%26ed%3D2560%26eh%3DX-ED&security=tls#WS2"

        val result = Sub2ClashEngine.parseSubscription("$link1\n$link2")
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())

        val ws1 = result.proxies[0]["ws-opts"] as JsonObject
        assertEquals("/ws", ws1.str("path"))
        assertEquals(2048, ws1.int("max-early-data"))
        assertEquals("Sec-WebSocket-Protocol", ws1.str("early-data-header-name"))

        val ws2 = result.proxies[1]["ws-opts"] as JsonObject
        assertEquals("/ws?foo=bar", ws2.str("path"))
        assertEquals(2560, ws2.int("max-early-data"))
        assertEquals("X-ED", ws2.str("early-data-header-name"))
    }

    @Test
    fun parsesVlessXhttpExtraJsonAndEchOptions() {
        val extraJson = """{"headers":{"User-Agent":"TestUA"},"noGRPCHeader":true,"noSSEHeader":false,"xPaddingBytes":"100-1000","scMaxEachPostBytes":"131072-262144","scMinPostsIntervalMs":30,"scMaxBufferedPosts":16,"xmux":{"maxConcurrency":"1-4","maxConnections":0,"cMaxReuseTimes":"0","hMaxRequestTimes":"600-900","hMaxReusableSecs":"1800-3000","hKeepAlivePeriod":30},"downloadSettings":{"address":"[2001:db8::9]","port":8443,"security":"tls","tlsSettings":{"serverName":"dl.example.com","alpn":["h2"],"fingerprint":"chrome","allowInsecure":true},"xhttpSettings":{"path":"/dl","host":"dl.example.com","mode":"stream-one"}}}"""
        val encodedExtra = URLEncoder.encode(extraJson, "UTF-8")
        val xhttpLink = "vless://$validUuid@x.example.com:443" +
            "?type=xhttp&mode=packet-up&host=x.example.com&path=/x&security=tls&extra=$encodedExtra#XH"
        val badExtra = "vless://$validUuid@x2.example.com:443?type=xhttp&security=tls&extra=%7Bbad#BadXH"
        val echDoh = "vless://$validUuid@e1.example.com:443" +
            "?security=tls&ech=cloudflare-ech.com%2Bhttps%3A%2F%2F1.1.1.1%2Fdns-query#EchDoh"
        val echB64 = "vless://$validUuid@e2.example.com:443?security=tls&ech=AEn%2BDQBFKwAgACAB#EchB64"
        val echFlag = "vless://$validUuid@e3.example.com:443?security=tls&ech=1#EchFlag"
        val echNone = "vless://$validUuid@e4.example.com:443?security=none&ech=1#EchBad"

        val result = Sub2ClashEngine.parseSubscription(
            listOf(xhttpLink, badExtra, echDoh, echB64, echFlag, echNone).joinToString("\n"),
        )
        assertEquals(4, result.stats.total)
        assertEquals(2, result.errors.size)

        val xh = result.proxies[0]["xhttp-opts"] as JsonObject
        assertEquals("/x", xh.str("path"))
        assertEquals("x.example.com", xh.str("host"))
        assertEquals("packet-up", xh.str("mode"))
        assertEquals("TestUA", (xh["headers"] as JsonObject).str("User-Agent"))
        assertEquals("true", xh["no-grpc-header"]?.jsonPrimitive?.content)
        assertEquals("false", xh["no-sse-header"]?.jsonPrimitive?.content)
        assertEquals("100-1000", xh.str("x-padding-bytes"))
        assertEquals("131072-262144", xh.str("sc-max-each-post-bytes"))
        assertEquals(30, xh.int("sc-min-posts-interval-ms"))
        assertEquals(16, xh.int("sc-max-buffered-posts"))

        val reuse = xh["reuse-settings"] as JsonObject
        assertEquals("1-4", reuse.str("max-concurrency"))
        assertEquals(0, reuse.int("max-connections"))
        assertEquals("0", reuse.str("c-max-reuse-times"))
        assertEquals("600-900", reuse.str("h-max-request-times"))
        assertEquals("1800-3000", reuse.str("h-max-reusable-secs"))
        assertEquals(30, reuse.int("h-keep-alive-period"))

        val dl = xh["download-settings"] as JsonObject
        assertEquals("2001:db8::9", dl.str("server"))
        assertEquals(8443, dl.int("port"))
        assertEquals("true", dl["tls"]?.jsonPrimitive?.content)
        assertEquals("dl.example.com", dl.str("servername"))
        assertEquals("chrome", dl.str("client-fingerprint"))
        assertEquals("true", dl["skip-cert-verify"]?.jsonPrimitive?.content)
        assertEquals(listOf("h2"), (dl["alpn"] as JsonArray).map { it.jsonPrimitive.content })
        assertEquals("/dl", dl.str("path"))
        assertEquals("dl.example.com", dl.str("host"))
        assertEquals("stream-one", dl.str("mode"))

        val eo1 = result.proxies[1]["ech-opts"] as JsonObject
        assertEquals("true", eo1["enable"]?.jsonPrimitive?.content)
        assertEquals("cloudflare-ech.com", eo1.str("query-server-name"))
        assertNull(eo1["config"])

        val eo2 = result.proxies[2]["ech-opts"] as JsonObject
        assertEquals("true", eo2["enable"]?.jsonPrimitive?.content)
        assertEquals("AEn+DQBFKwAgACAB", eo2.str("config"))

        val eo3 = result.proxies[3]["ech-opts"] as JsonObject
        assertEquals("true", eo3["enable"]?.jsonPrimitive?.content)
        assertNull(eo3["query-server-name"])
        assertNull(eo3["config"])
    }

    @Test
    fun fallsBackSniAcrossTlsTransportsAndHandlesGrpcMulti() {
        val h2 = "vless://$validUuid@h2.example.com:443?type=h2&security=tls&host=h2a.example.com,h2b.example.com#H2"
        val xh = "vless://$validUuid@xh.example.com:443?type=xhttp&security=tls&host=xh.example.com#XH"
        val grpc = "vless://$validUuid@g.example.com:443?type=grpc&security=tls&authority=grpc.example.com&serviceName=svc&mode=multi#GRPC"
        val plainWs = "vless://$validUuid@plain.example.com:80?type=ws&security=none&host=plain.example.com#WS"

        val result = Sub2ClashEngine.parseSubscription("$h2\n$xh\n$grpc\n$plainWs")
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(4, result.stats.total)

        assertEquals("h2a.example.com", result.proxies[0].str("servername"))
        assertEquals("xh.example.com", result.proxies[1].str("servername"))
        assertEquals("grpc.example.com", result.proxies[2].str("servername"))
        assertEquals("svc", (result.proxies[2]["grpc-opts"] as JsonObject).str("grpc-service-name"))
        assertNull(result.proxies[3]["servername"])

        assertEquals(1, result.unknown.size)
        assertEquals("GRPC", result.unknown[0].name)
        assertEquals(listOf("mode=multi"), result.unknown[0].upstream)
    }

    @Test
    fun dedupeDistinguishesNodesDifferingBySniShortIdGrpcServiceOrPlugin() {
        val sameBaseSni1 = "vless://$validUuid@a.example.com:443?security=tls&sni=one.example.com#Node"
        val sameBaseSni2 = "vless://$validUuid@a.example.com:443?security=tls&sni=two.example.com#Node"
        val reorderedDup = "vless://$validUuid@a.example.com:443?sni=one.example.com&security=tls#DupName"

        val sniRes = Sub2ClashEngine.parseSubscription("$sameBaseSni1\n$sameBaseSni2\n$reorderedDup")
        assertTrue("Unexpected errors: ${sniRes.errors}", sniRes.errors.isEmpty())
        assertEquals(2, sniRes.stats.total)
        assertEquals(1, sniRes.stats.duplicated)
        assertEquals(listOf("Node", "Node-2"), sniRes.proxies.map { it.str("name") })

        val sid1 = "vless://$validUuid@b.example.com:443?security=reality&pbk=$validPbk&sid=aa#R"
        val sid2 = "vless://$validUuid@b.example.com:443?security=reality&pbk=$validPbk&sid=bb#R"
        val sidRes = Sub2ClashEngine.parseSubscription("$sid1\n$sid2")
        assertEquals(2, sidRes.stats.total)
        assertEquals(0, sidRes.stats.duplicated)

        val grpc1 = "vless://$validUuid@c.example.com:443?security=tls&type=grpc&serviceName=s1#G"
        val grpc2 = "vless://$validUuid@c.example.com:443?security=tls&type=grpc&serviceName=s2#G"
        val grpcRes = Sub2ClashEngine.parseSubscription("$grpc1\n$grpc2")
        assertEquals(2, grpcRes.stats.total)
        assertEquals(0, grpcRes.stats.duplicated)

        val userB64 = Base64.getEncoder().encodeToString("aes-256-gcm:pw".toByteArray(StandardCharsets.UTF_8))
        val ss1 = "ss://$userB64@d.example.com:443?plugin=v2ray-plugin;tls;host=h1.example.com#S"
        val ss2 = "ss://$userB64@d.example.com:443?plugin=v2ray-plugin;tls;host=h2.example.com#S"
        val ssRes = Sub2ClashEngine.parseSubscription("$ss1\n$ss2")
        assertEquals(2, ssRes.stats.total)
        assertEquals(0, ssRes.stats.duplicated)
    }

    @Test
    fun failedLineDoesNotLeakUnknownParamsIntoResult() {
        val bad = "vless://$validUuid@bad.example.com:443?security=reality&foo=bar#BadNode"
        val good = "vless://$validUuid@good.example.com:443?security=tls&sni=good.example.com#GoodNode"
        val res = Sub2ClashEngine.parseSubscription("$bad\n$good")
        assertEquals(1, res.errors.size)
        assertEquals(1, res.stats.total)
        assertTrue("Expected no leaked unknown params, got ${res.unknown}", res.unknown.isEmpty())
    }

    @Test
    fun rejectsOutOfRangePortsAndMalformedVlessPort() {
        val userB64 = Base64.getEncoder().encodeToString("aes-256-gcm:pw".toByteArray(StandardCharsets.UTF_8))
        val legacyHighPort = Base64.getEncoder().encodeToString("aes-256-gcm:pw@a.example:70000".toByteArray(StandardCharsets.UTF_8))
        val res = Sub2ClashEngine.parseSubscription(
            listOf(
                "vless://$validUuid@a.example:70000?security=tls#High",
                "vless://$validUuid@a.example:abc?security=tls#BadPort",
                "ss://$userB64@a.example:70000#SsHigh",
                "ss://$legacyHighPort#SsLegacyHigh",
            ).joinToString("\n"),
        )
        assertEquals(0, res.stats.total)
        assertEquals(4, res.errors.size)
    }

    @Test
    fun rejectsFlowWithTcpHttpHeaderObfuscation() {
        val res = Sub2ClashEngine.parseSubscription(
            listOf(
                "vless://$validUuid@a.example:443?type=tcp&headerType=http&flow=xtls-rprx-vision&security=tls#TcpHttp",
                "vless://$validUuid@b.example:443?type=raw&headerType=http&flow=xtls-rprx-vision&security=tls#RawHttp",
            ).joinToString("\n"),
        )
        assertEquals(0, res.stats.total)
        assertEquals(2, res.errors.size)
    }

    @Test
    fun syncsUnknownParamsAfterDedupeAndRename() {
        val dup1 = "vless://$validUuid@a.example:443?security=tls&sni=a.example&xfoo=1#Dup"
        val dup2 = "vless://$validUuid@a.example:443?sni=a.example&security=tls&xfoo=1#DupCopy"
        val reserved = "vless://$validUuid@b.example:443?security=tls&sni=b.example&xbar=2#DIRECT"
        val same1 = "vless://$validUuid@c.example:443?security=tls&sni=c1.example&xbaz=3#HK"
        val same2 = "vless://$validUuid@c.example:443?security=tls&sni=c2.example&xbaz=3#HK"

        val res = Sub2ClashEngine.parseSubscription(listOf(dup1, dup2, reserved, same1, same2).joinToString("\n"))
        assertTrue("Unexpected errors: ${res.errors}", res.errors.isEmpty())
        assertEquals(4, res.stats.total)
        assertEquals(1, res.stats.duplicated)
        assertEquals(listOf("Dup", "Node - DIRECT", "HK", "HK-2"), res.unknown.map { it.name })
    }

    @Test
    fun downloadSettingsHandlesArrayEchValidatesRealityAndReportsUnknownKeys() {
        val validExtra = """{"xmux":{"maxConcurrency":2,"customXmux":1},"downloadSettings":{"address":"dl.example.com","port":8443,"network":"xhttp","security":"tls","tlsSettings":{"serverName":"dl.example.com","echConfigList":["cloudflare-ech.com+https://1.1.1.1/dns-query"]},"realitySettings":{"publicKey":"$validPbk=","shortId":"abcd"},"unknownDl":true}}"""
        val badPortExtra = """{"downloadSettings":{"address":"dl.example.com","port":70000}}"""
        val badPbkExtra = """{"downloadSettings":{"address":"dl.example.com","port":443,"realitySettings":{"publicKey":"too-short"}}}"""

        val res = Sub2ClashEngine.parseSubscription(
            listOf(
                "vless://$validUuid@x1.example:443?type=xhttp&security=tls&extra=${URLEncoder.encode(validExtra, "UTF-8")}#OK",
                "vless://$validUuid@x2.example:443?type=xhttp&security=tls&extra=${URLEncoder.encode(badPortExtra, "UTF-8")}#BadPort",
                "vless://$validUuid@x3.example:443?type=xhttp&security=tls&extra=${URLEncoder.encode(badPbkExtra, "UTF-8")}#BadPbk",
            ).joinToString("\n"),
        )
        assertEquals(1, res.stats.total)
        assertEquals(2, res.errors.size)

        val dl = (res.proxies[0]["xhttp-opts"] as JsonObject)["download-settings"] as JsonObject
        val echOpts = dl["ech-opts"] as JsonObject
        assertEquals("cloudflare-ech.com", echOpts.str("query-server-name"))
        val ro = dl["reality-opts"] as JsonObject
        assertEquals(validPbk, ro.str("public-key"))
        assertEquals("abcd", ro.str("short-id"))

        val allUnknown = res.unknown.flatMap { it.params }
        assertTrue("Expected extra.xmux.customXmux in $allUnknown", allUnknown.contains("extra.xmux.customXmux"))
        assertTrue("Expected extra.downloadSettings.unknownDl in $allUnknown", allUnknown.contains("extra.downloadSettings.unknownDl"))
        assertTrue("Bad lines must not leak unknown params: ${res.unknown}", res.unknown.all { it.name == "OK" })
    }

    @Test
    fun handlesSsTrailingSlashTypeRawShadowTlsAliasesAndUnknownPluginOpts() {
        val userB64 = Base64.getEncoder().encodeToString("aes-256-gcm:pw".toByteArray(StandardCharsets.UTF_8))
        val legacyRawB64 = Base64.getEncoder().encodeToString("aes-256-gcm:pw@l.example:8388".toByteArray(StandardCharsets.UTF_8))

        val res = Sub2ClashEngine.parseSubscription(
            listOf(
                "ss://$legacyRawB64/?plugin=obfs-local;obfs=http;obfs-host=bing.com#L",
                "ss://$userB64@r.example:8388?type=raw#R",
                "ss://$userB64@st.example:443?plugin=shadow-tls;sni=st.example.com;password=pw;version=v3#ST",
                "ss://$userB64@v2.example:443?plugin=v2ray-plugin;tls;fp=chrome;customOpt=1#V2",
            ).joinToString("\n"),
        )
        assertTrue("Unexpected errors: ${res.errors}", res.errors.isEmpty())
        assertEquals(4, res.stats.total)
        assertEquals("obfs", res.proxies[0].str("plugin"))
        assertEquals("r.example", res.proxies[1].str("server"))

        val stOpts = res.proxies[2]["plugin-opts"] as JsonObject
        assertEquals("st.example.com", stOpts.str("host"))
        assertEquals(3, stOpts.int("version"))

        val v2Opts = res.proxies[3]["plugin-opts"] as JsonObject
        assertEquals("chrome", v2Opts.str("fingerprint"))
        assertEquals(1, res.unknown.size)
        assertEquals("V2", res.unknown[0].name)
        assertEquals(listOf("plugin.customopt"), res.unknown[0].params)
    }

    @Test
    fun verifiesGeneratedYamlWithRealMihomoKernelWhenAvailable() {
        val realityPbk = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { (it + 1).toByte() })
        val ss2022Psk = Base64.getEncoder()
            .encodeToString(ByteArray(16) { (it + 1).toByte() })
        val ssUserB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("aes-256-gcm:secretpass".toByteArray(StandardCharsets.UTF_8))
        val ss2022UserB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("2022-blake3-aes-128-gcm:$ss2022Psk".toByteArray(StandardCharsets.UTF_8))
        val ssLegacyV6B64 = Base64.getEncoder()
            .encodeToString("aes-256-gcm:pw@[2001:db8::3]:9000".toByteArray(StandardCharsets.UTF_8))
        val extraJson = """{"headers":{"User-Agent":"TestUA"},"noGRPCHeader":true,"noSSEHeader":false,"xPaddingBytes":"100-1000","scMaxEachPostBytes":"131072-262144","scMinPostsIntervalMs":30,"scMaxBufferedPosts":16,"xmux":{"maxConcurrency":"1-4","maxConnections":0,"cMaxReuseTimes":"0","hMaxRequestTimes":"600-900","hMaxReusableSecs":"1800-3000","hKeepAlivePeriod":30},"downloadSettings":{"address":"[2001:db8::9]","port":8443,"security":"tls","tlsSettings":{"serverName":"dl.example.com","alpn":["h2"],"fingerprint":"chrome","allowInsecure":true},"xhttpSettings":{"path":"/dl","host":"dl.example.com","mode":"stream-one"}}}"""
        val encodedExtra = URLEncoder.encode(extraJson, "UTF-8")

        val goldenLinks = listOf(
            "vless://$validUuid@r1.example.com:443?encryption=none&flow=xtls-rprx-vision&security=reality&sni=sni.example.com&fp=chrome&alpn=h2,http/1.1&pbk=$realityPbk&sid=abcd12&type=tcp&support-x25519mlkem768=1#G01-Reality",
            "vless://$validUuid@r2.example.com:443?type=raw&flow=xtls-rprx-vision&security=reality&sni=sni.example.com&pbk=$realityPbk#G02-RawReality",
            "vless://$validUuid@ws.example.com:443?type=ws&path=%2Fws%3Fed%3D2048&security=tls&host=ws.example.com#G03-WS",
            "vless://$validUuid@up.example.com:443?type=httpupgrade&host=up.example.com&path=/up&ed=2048&security=tls#G04-HttpUpgrade",
            "vless://$validUuid@grpc.example.com:443?type=grpc&security=tls&authority=grpc.example.com&serviceName=svc&mode=multi#G05-GRPC",
            "vless://$validUuid@h2.example.com:443?type=h2&security=tls&host=h2a.example.com,h2b.example.com&path=/h2#G06-H2",
            "vless://$validUuid@http.example.com:80?type=raw&headerType=http&host=http.example.com&path=/v&security=none#G07-Http",
            "vless://$validUuid@xh.example.com:443?type=xhttp&mode=packet-up&host=xh.example.com&path=/xh&security=tls&extra=$encodedExtra#G08-XHTTP",
            "vless://$validUuid@e1.example.com:443?security=tls&ech=cloudflare-ech.com%2Bhttps%3A%2F%2F1.1.1.1%2Fdns-query#G09-EchDoh",
            "vless://$validUuid@e2.example.com:443?security=tls&ech=1#G10-EchFlag",
            "vless://$validUuid@[2001:db8::1]:443?security=tls&sni=v6.example.com#G11-IPv6",
            "ss://$ssUserB64@ss1.example.com:8388?plugin=obfs-local;obfs=http;obfs-host=bing.com&uot=1#G12-SSObfs",
            "ss://$ssUserB64@ss2.example.com:443?plugin=v2ray-plugin;tls;mux=0;skip-cert-verify=1;host=ssws.example.com;path=/ws#G13-SSV2ray",
            "ss://$ssUserB64@ss3.example.com:443?plugin=shadow-tls;host=st.example.com;password=stpass;version=3#G14-ShadowTLS",
            "ss://$ss2022UserB64@ss4.example.com:8388#G15-SS2022",
            "ss://$ssLegacyV6B64#G16-SSLegacyV6",
        ).joinToString("\n")

        val result = Sub2ClashEngine.parseSubscription(goldenLinks)
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(16, result.stats.total)

        val mihomoBin = System.getenv("MIHOMO_BIN")?.trim().orEmpty()
        if (mihomoBin.isEmpty()) return
        assertTrue("MIHOMO_BIN not found: $mihomoBin", File(mihomoBin).isFile)

        val tmpDir = Files.createTempDirectory("mihomo-verify").toFile()
        try {
            val configFile = File(tmpDir, "config.yaml")
            val indentedProxies = result.yamlLines.joinToString("\n") { "  $it" }
            val yamlConfig = buildString {
                appendLine("mixed-port: 7890")
                appendLine("mode: rule")
                appendLine("proxies:")
                appendLine(indentedProxies)
                appendLine("rules:")
                appendLine("  - MATCH,DIRECT")
            }
            configFile.writeText(yamlConfig, StandardCharsets.UTF_8)

            val process = ProcessBuilder(
                mihomoBin,
                "-t",
                "-d",
                tmpDir.absolutePath,
                "-f",
                configFile.absolutePath,
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val exitCode = process.waitFor()
            assertEquals(
                "mihomo -t failed (exit=$exitCode)\n--- output ---\n$output\n--- config ---\n$yamlConfig",
                0,
                exitCode,
            )
        } finally {
            tmpDir.deleteRecursively()
        }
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
