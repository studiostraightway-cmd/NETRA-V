package com.example.configuration

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClashRuntimeConfigBuilderTest {

    private fun build(
        raw: String,
        routingMode: String = "RULE_BASED",
        ipv6Enabled: Boolean = false,
        tlsClientFingerprint: String = "AUTO"
    ): ClashRuntimeConfigBuilder.Result =
        ClashRuntimeConfigBuilder.build(
            rawProxyBlock = raw,
            nodeName = "NETRA Test Node",
            dnsPrimary = "1.1.1.1",
            dnsSecondary = "8.8.8.8",
            ipv6Enabled = ipv6Enabled,
            routingMode = routingMode,
            tlsClientFingerprint = tlsClientFingerprint
        )

    private fun proxy(result: ClashRuntimeConfigBuilder.Result): JSONObject {
        assertTrue("Expected a converted profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val profile = JSONObject((result as ClashRuntimeConfigBuilder.Result.Success).profileYaml)
        return profile.getJSONArray("proxies").getJSONObject(0)
    }

    @Test
    fun convertsVlessRealityGrpcUriWithoutDroppingTransportParameters() {
        val uri = "vless://123e4567-e89b-12d3-a456-426614174000@node.example:443" +
            "?encryption=none&security=reality&sni=cdn.example&fp=chrome&pbk=public-key&sid=1234" +
            "&type=grpc&serviceName=netra-rpc#DE%20Reality"

        val proxy = proxy(build(uri))
        assertEquals("vless", proxy.getString("type"))
        assertEquals("node.example", proxy.getString("server"))
        assertEquals("123e4567-e89b-12d3-a456-426614174000", proxy.getString("uuid"))
        assertEquals(true, proxy.getBoolean("tls"))
        assertEquals("cdn.example", proxy.getString("servername"))
        assertEquals("public-key", proxy.getJSONObject("reality-opts").getString("public-key"))
        assertEquals("1234", proxy.getJSONObject("reality-opts").getString("short-id"))
        assertEquals("netra-rpc", proxy.getJSONObject("grpc-opts").getString("grpc-service-name"))
    }

    @Test
    fun convertsBase64VmessWebSocketUri() {
        val vmess = JSONObject()
            .put("add", "vmess.example")
            .put("port", "443")
            .put("id", "123e4567-e89b-12d3-a456-426614174000")
            .put("aid", "0")
            .put("scy", "auto")
            .put("net", "ws")
            .put("tls", "tls")
            .put("sni", "sni.example")
            .put("host", "cdn.example")
            .put("path", "/edge")
        val encoded = Base64.getEncoder().encodeToString(vmess.toString().toByteArray(Charsets.UTF_8))

        val proxy = proxy(build("vmess://$encoded"))
        assertEquals("vmess", proxy.getString("type"))
        assertEquals("vmess.example", proxy.getString("server"))
        assertEquals(true, proxy.getBoolean("tls"))
        assertEquals("/edge", proxy.getJSONObject("ws-opts").getString("path"))
        assertEquals("cdn.example", proxy.getJSONObject("ws-opts").getJSONObject("headers").getString("Host"))
    }

    @Test
    fun convertsSingBoxVlessRealityGrpcOutbound() {
        val raw = """
            {
              "type": "vless",
              "tag": "VLESS Reality",
              "server": "sg.example",
              "server_port": 443,
              "uuid": "123e4567-e89b-12d3-a456-426614174000",
              "flow": "xtls-rprx-vision",
              "tls": {
                "enabled": true,
                "server_name": "sni.example",
                "utls": {"enabled": true, "fingerprint": "chrome"},
                "reality": {"enabled": true, "public_key": "reality-public-key", "short_id": "beef"}
              },
              "transport": {"type": "grpc", "service_name": "netra"}
            }
        """.trimIndent()

        val proxy = proxy(build(raw, tlsClientFingerprint = "CHROME120"))
        assertEquals("vless", proxy.getString("type"))
        assertEquals(443, proxy.getInt("port"))
        assertEquals("xtls-rprx-vision", proxy.getString("flow"))
        assertEquals("chrome", proxy.getString("client-fingerprint"))
        assertEquals("reality-public-key", proxy.getJSONObject("reality-opts").getString("public-key"))
        assertEquals("netra", proxy.getJSONObject("grpc-opts").getString("grpc-service-name"))
    }

    @Test
    fun convertsVlessXhttpUriAndAppliesTlsClientFingerprint() {
        val uri = "vless://123e4567-e89b-12d3-a456-426614174000@node.example:443" +
            "?security=tls&sni=cdn.example&type=xhttp&path=%2Fedge&host=cdn.example&mode=packet-up"
        val result = build(uri, tlsClientFingerprint = "CHROME120")
        assertTrue("Expected XHTTP profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val profile = JSONObject((result as ClashRuntimeConfigBuilder.Result.Success).profileYaml)
        val proxy = profile.getJSONArray("proxies").getJSONObject(0)
        assertEquals("xhttp", proxy.getString("network"))
        assertEquals("/edge", proxy.getJSONObject("xhttp-opts").getString("path"))
        assertEquals("packet-up", proxy.getJSONObject("xhttp-opts").getString("mode"))
        assertEquals("chrome120", proxy.getString("client-fingerprint"))
    }

    @Test
    fun convertsClashYamlRecordWithStandardFourSpaceIndentation() {
        // This is the parser's stored form: first line is trimmed, later YAML lines
        // retain their original four-space indentation.
        val raw = "  - name: Original node\n" +
            "    type: vless\n" +
            "    server: edge.example\n" +
            "    port: 443\n" +
            "    uuid: 123e4567-e89b-12d3-a456-426614174000\n" +
            "    tls: true\n" +
            "    servername: sni.example\n" +
            "    network: ws\n" +
            "    ws-opts:\n" +
            "      path: /tunnel\n" +
            "      headers:\n" +
            "        Host: cdn.example"

        val result = build(raw)
        assertTrue("Expected a converted YAML profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val yaml = (result as ClashRuntimeConfigBuilder.Result.Success).profileYaml
        assertTrue(yaml.contains("  - name: \"NETRA Test Node\""))
        assertTrue(yaml.contains("    type: vless"))
        assertTrue(yaml.contains("    server: edge.example"))
        assertTrue(yaml.contains("      path: /tunnel"))
        assertTrue(yaml.contains("        Host: cdn.example"))
    }

    @Test
    fun convertsInlineClashYamlProxyRecord() {
        val raw = """- {name: "Original, node", type: trojan, server: edge.example, port: 443, password: secret, sni: edge.example}"""
        val result = build(raw)
        assertTrue("Expected a converted YAML profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val yaml = (result as ClashRuntimeConfigBuilder.Result.Success).profileYaml
        assertTrue(yaml.contains("  - name: \"NETRA Test Node\""))
        assertTrue(yaml.contains("    type: trojan"))
        assertTrue(yaml.contains("    server: edge.example"))
        assertTrue(yaml.contains("    password: secret"))
    }

    @Test
    fun globalRoutingModeUsesGlobalGroupInJsonProfile() {
        val raw = JSONObject()
            .put("type", "ss")
            .put("server", "edge.example")
            .put("port", 443)
            .put("cipher", "aes-128-gcm")
            .put("password", "test-secret")
            .toString()
        val result = build(raw, routingMode = "GLOBAL")
        assertTrue("Expected a JSON profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val profile = JSONObject((result as ClashRuntimeConfigBuilder.Result.Success).profileYaml)
        assertEquals("global", profile.getString("mode"))
        assertEquals("GLOBAL", profile.getJSONArray("proxy-groups").getJSONObject(0).getString("name"))
        assertFalse(profile.has("rules"))
    }

    @Test
    fun bypassLanModeAddsPrivateNetworkDirectRulesBeforeProxyFallback() {
        val raw = "- name: Original node\n" +
            "  type: trojan\n" +
            "  server: edge.example\n" +
            "  port: 443\n" +
            "  password: test-secret\n" +
            "  sni: edge.example"
        val result = build(raw, routingMode = "BYPASS_LAN", ipv6Enabled = true)
        assertTrue("Expected a converted YAML profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val yaml = (result as ClashRuntimeConfigBuilder.Result.Success).profileYaml
        val lanRule = yaml.indexOf("IP-CIDR,192.168.0.0/16,DIRECT,no-resolve")
        val ipv6Rule = yaml.indexOf("IP-CIDR6,fc00::/7,DIRECT,no-resolve")
        val fallbackRule = yaml.indexOf("MATCH,NETRA-PRIMARY")
        assertTrue(lanRule >= 0)
        assertTrue(ipv6Rule > lanRule)
        assertTrue(fallbackRule > ipv6Rule)
        assertTrue(yaml.contains("DOMAIN-SUFFIX,local,DIRECT"))
    }

    @Test
    fun convertsTuicUriWithUdpRelayAndTlsServerName() {
        val uri = "tuic://123e4567-e89b-12d3-a456-426614174000:tuic-secret@edge.example:443" +
            "?congestion_control=bbr&udp_relay_mode=native&sni=cdn.example&alpn=h3#TUIC%20Fallback"
        val result = build(uri)
        assertTrue("Expected a converted TUIC profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val profile = JSONObject((result as ClashRuntimeConfigBuilder.Result.Success).profileYaml)
        val proxy = profile.getJSONArray("proxies").getJSONObject(0)
        assertEquals("tuic", proxy.getString("type"))
        assertEquals("123e4567-e89b-12d3-a456-426614174000", proxy.getString("uuid"))
        assertEquals("tuic-secret", proxy.getString("password"))
        assertEquals("bbr", proxy.getString("congestion-control"))
        assertEquals("native", proxy.getString("udp-relay-mode"))
        assertEquals("cdn.example", proxy.getString("servername"))
        assertEquals("h3", proxy.getJSONArray("alpn").getString(0))
    }

    @Test
    fun rejectsVlessRealityOverWebSocketUri() {
        val uri = "vless://123e4567-e89b-12d3-a456-426614174000@node.example:443" +
            "?encryption=none&security=reality&sni=cdn.example&fp=chrome&pbk=public-key&type=ws&path=%2Fedge"
        val result = build(uri)
        assertFalse(result is ClashRuntimeConfigBuilder.Result.Success)
        assertNotNull((result as ClashRuntimeConfigBuilder.Result.Failure).reason)
    }

    @Test
    fun rejectsSingBoxVlessRealityOverWebSocket() {
        val raw = """
            {
              "type": "vless",
              "server": "edge.example",
              "server_port": 443,
              "uuid": "123e4567-e89b-12d3-a456-426614174000",
              "tls": {
                "enabled": true,
                "server_name": "cdn.example",
                "reality": {
                  "enabled": true,
                  "public_key": "reality-public-key"
                }
              },
              "transport": {
                "type": "ws",
                "path": "/edge"
              }
            }
        """.trimIndent()
        val result = build(raw)
        assertFalse(result is ClashRuntimeConfigBuilder.Result.Success)
        assertNotNull((result as ClashRuntimeConfigBuilder.Result.Failure).reason)
    }

    @Test
    fun rejectsClashYamlVlessRealityOverWebSocket() {
        val raw = "- name: Original node\n" +
            "  type: vless\n" +
            "  server: edge.example\n" +
            "  port: 443\n" +
            "  uuid: 123e4567-e89b-12d3-a456-426614174000\n" +
            "  tls: true\n" +
            "  network: ws\n" +
            "  reality-opts:\n" +
            "    public-key: reality-public-key\n" +
            "  ws-opts:\n" +
            "    path: /edge"
        val result = build(raw)
        assertFalse(result is ClashRuntimeConfigBuilder.Result.Success)
        assertNotNull((result as ClashRuntimeConfigBuilder.Result.Failure).reason)
    }
    @Test
    fun preservesClashXhttpOptionsAndAddsSelectedFingerprint() {
        val raw = "- name: Original node\n" +
            "  type: vless\n" +
            "  server: edge.example\n" +
            "  port: 443\n" +
            "  uuid: 123e4567-e89b-12d3-a456-426614174000\n" +
            "  tls: true\n" +
            "  network: xhttp\n" +
            "  xhttp-opts:\n" +
            "    path: /edge\n" +
            "    mode: packet-up\n" +
            "    x-padding-bytes: 100-500"
        val result = build(raw, tlsClientFingerprint = "CHROME")
        assertTrue("Expected XHTTP profile, got $result", result is ClashRuntimeConfigBuilder.Result.Success)
        val yaml = (result as ClashRuntimeConfigBuilder.Result.Success).profileYaml
        assertTrue(yaml.contains("network: xhttp"))
        assertTrue(yaml.contains("path: /edge"))
        assertTrue(yaml.contains("mode: packet-up"))
        assertTrue(yaml.contains("x-padding-bytes: 100-500"))
        assertTrue(yaml.contains("client-fingerprint: chrome"))
    }


}
