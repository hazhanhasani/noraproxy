package com.v2ray.ang.ui.main

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraLegacyCustomConfigTest {
    private fun config(protocol: String, settings: String, extra: String = "") = """
        {"outbounds":[{"tag":"proxy","protocol":"$protocol","settings":$settings$extra},
        {"tag":"direct","protocol":"freedom","settings":{}}],
        "routing":{"rules":[{"type":"field","outboundTag":"proxy","network":"tcp"}]}}
    """.trimIndent()

    private fun ready(raw: String): NoraLegacyCustomConfig.Ready {
        val result = NoraLegacyCustomConfig.prepare(raw)
        assertTrue(result is NoraLegacyCustomConfig.Ready)
        return result as NoraLegacyCustomConfig.Ready
    }

    private fun settings(raw: String) = ready(raw).value.getAsJsonArray("outbounds")[0]
        .asJsonObject.getAsJsonObject("settings")

    private val id = "550e8400-e29b-41d4-a716-446655440000"

    @Test fun sixProtocolsFlattenOnlyEquivalentSingleEndpointAndUser() {
        val vless = """{"vnext":[{"address":"127.0.0.1","port":443,"users":[{"id":"$id","encryption":"none","flow":"","level":7,"email":"test@example.invalid"}]}]}"""
        val vmess = """{"vnext":[{"address":"127.0.0.1","port":443,"users":[{"id":"$id","security":"auto","alterId":0}]}]}"""
        val socks = """{"servers":[{"address":"127.0.0.1","port":1080,"users":[{"user":"fixture","pass":"test-only","level":4}]}]}"""
        val http = """{"servers":[{"address":"127.0.0.1","port":8080}],"headers":{"X-Test":"fixture"}}"""
        val ss = """{"servers":[{"address":"127.0.0.1","port":443,"method":"aes-128-gcm","password":"test-only"}]}"""
        val trojan = """{"servers":[{"address":"127.0.0.1","port":443,"password":"test-only","flow":""}]}"""
        for ((protocol, original) in listOf("vless" to vless,"vmess" to vmess,"socks" to socks,"http" to http,"shadowsocks" to ss,"trojan" to trojan)) {
            val raw = config(protocol, original)
            val snapshot = raw.toByteArray()
            val result = ready(raw)
            assertEquals(1, result.converted, protocol)
            val proxy = result.value.getAsJsonArray("outbounds")[0].asJsonObject
            assertEquals(protocol,proxy.get("protocol").asString)
            assertEquals("proxy",proxy.get("tag").asString)
            val flat = proxy.getAsJsonObject("settings")
            assertEquals("127.0.0.1",flat.get("address").asString)
            assertFalse(flat.has("vnext") || flat.has("servers") || flat.has("users"))
            assertEquals(JsonParser.parseString(raw).asJsonObject.get("routing"),result.value.get("routing"))
            assertEquals(JsonParser.parseString(raw).asJsonObject.getAsJsonArray("outbounds")[1],result.value.getAsJsonArray("outbounds")[1])
            assertArrayEquals(snapshot,raw.toByteArray())
            assertEquals(0,ready(result.value.toString()).converted)
        }
        assertEquals(id,settings(config("vless",vless)).get("id").asString)
        assertEquals(7,settings(config("vless",vless)).get("level").asInt)
        assertEquals("fixture",settings(config("socks",socks)).get("user").asString)
        assertEquals("test-only",settings(config("socks",socks)).get("pass").asString)
        assertFalse(settings(config("vmess",vmess)).has("alterId"))
        assertEquals("fixture",settings(config("http",http)).getAsJsonObject("headers").get("X-Test").asString)
        assertEquals("aes-128-gcm",settings(config("shadowsocks",ss)).get("method").asString)
        assertFalse(settings(config("trojan",trojan)).has("flow"))
    }

    @Test fun rejectsAmbiguityWithoutDroppingFieldsOrCredentials() {
        val one = """{"address":"127.0.0.1","port":1080}"""
        val bad = listOf(
            config("socks","""{"servers":[$one,$one]}"""),
            config("socks","""{"servers":[$one],"address":"127.0.0.2"}"""),
            config("socks","""{"servers":[{"address":"127.0.0.1","port":1080,"users":[{"user":"a"},{"user":"b"}]}]}"""),
            config("socks","""{"servers":[{"address":"127.0.0.1","port":1080,"users":[{"user":"","pass":"test-only"}]}]}"""),
            config("socks","""{"servers":[{"address":"127.0.0.1","port":1080,"newField":"test-only"}]}"""),
            config("socks","""{"servers":[{"address":"127.0.0.1","port":"1080"}]}"""),
            config("socks","""{"servers":[{"address":"127.0.0.1","port":1080,"port":1081}]}"""),
            config("socks","""{"servers":[{"address":"127.0.0.1","Port":1080,"port":1081}]}"""),
            config("vmess","""{"vnext":[{"address":"127.0.0.1","port":443,"users":[{"id":"$id","alterId":7}]}]}"""),
            config("trojan","""{"servers":[{"address":"127.0.0.1","port":443,"password":"test-only","flow":"xtls"}]}"""),
            config("vless","""{"vnext":[{"address":"127.0.0.1","port":443,"users":[{"id":"$id","encryption":"none","reverse":{"tag":"x"}}]}]}""")
        )
        for (raw in bad) {
            val result = NoraLegacyCustomConfig.prepare(raw)
            assertTrue(result is NoraLegacyCustomConfig.Review)
            assertFalse(result.toString().contains("test-only"))
        }
    }

    @Test fun removedSecurityAndMuxSettingsNeverSilentlyBecomeDirectOrOrdinaryConnections() {
        for (extra in listOf(
            """, "mux":{"enabled":true,"concurrency":8}""",
            """, "proxySettings":{"tag":"another"}""",
            """, "streamSettings":{"security":"tls","tlsSettings":{"allowInsecure":true}}""",
            """, "streamSettings":{"network":"quic"}""",
            """, "streamSettings":{"security":"xtls"}"""
        )) {
            assertTrue(NoraLegacyCustomConfig.prepare(config("socks","""{"address":"127.0.0.1","port":1080}""",extra))
                is NoraLegacyCustomConfig.Review)
        }
        val raw = config("socks","""{"address":"127.0.0.1","port":1080}""",
            """, "mux":{"enabled":false},"streamSettings":{"network":"tcp","security":"tls","tlsSettings":{"allowInsecure":false}}""")
        assertEquals(JsonParser.parseString(raw),ready(raw).value)
        assertTrue(NoraLegacyCustomConfig.prepare("""{"transport":{"tcpSettings":{}},"outbounds":[]}""")
            is NoraLegacyCustomConfig.Review)
        assertTrue(NoraLegacyCustomConfig.prepare("""{"reverse":{"bridges":[]},"outbounds":[]}""")
            is NoraLegacyCustomConfig.Review)
    }

    @Test fun standaloneOutboundAndTypedRoundTripNeverLoseOptions() {
        val raw = """{"tag":"legacy","protocol":"socks","settings":{"servers":[{"address":"127.0.0.1","port":1080,"users":[{"user":"fixture","pass":"test-only"}]}]}}"""
        val result = NoraLegacyCustomConfig.prepareOutbound(raw) as NoraLegacyCustomConfig.Ready
        assertEquals(1,result.converted)
        assertEquals("legacy",result.value.get("tag").asString)
        val missing = result.value.deepCopy()
        missing.getAsJsonObject("settings").remove("pass")
        assertFalse(NoraLegacyCustomConfig.retainsFields(result.value, missing))
        assertTrue(NoraLegacyCustomConfig.retainsFields(result.value,result.value.deepCopy()))
        assertTrue(NoraLegacyCustomConfig.prepareOutbound(raw+","+raw) is NoraLegacyCustomConfig.Review)
        assertTrue(NoraLegacyCustomConfig.prepareOutbound("""{"protocol":"socks","settings":{"servers":[]}}""")
            is NoraLegacyCustomConfig.Review)
    }

    @Test fun unchangedModernConfigAndMalformedJson() {
        val raw = config("vless","""{"address":"127.0.0.1","port":443,"id":"$id","encryption":"none","multiplex":{"maxInnerConns":8}}""")
        val prepared = ready(raw)
        assertEquals(0,prepared.converted)
        assertEquals(JsonParser.parseString(raw), prepared.value)
        assertTrue(NoraLegacyCustomConfig.prepare(raw+" {}") is NoraLegacyCustomConfig.Review)
        assertTrue(NoraLegacyCustomConfig.prepare("""{"outbounds":[1]}""") is NoraLegacyCustomConfig.Review)
    }
}
