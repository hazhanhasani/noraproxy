package com.v2ray.ang.ui.main

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraMuxProfileMigrationTest {
    private val legacy = NoraMuxProfileMigration.Legacy(true, "8", "8", "reject")
    private fun profile(extra: String = "") = """{"configType":"VLESS","network":"tcp","remarks":"QA","server":"127.0.0.1","future":{"keep":[1,2]},$extra"subscriptionId":"group"}"""

    @Test fun exactMigrationPreservesUnknownAndUnrelatedFields() {
        val raw = profile()
        val out = NoraMuxProfileMigration.plan(raw, legacy) as NoraMuxProfileMigration.Result.Rewrite
        val before = JsonParser.parseString(raw).asJsonObject
        val after = JsonParser.parseString(out.json).asJsonObject
        assertTrue(after.get("muxEnabled").asBoolean)
        assertEquals(128, after.get("muxMaxInnerConns").asInt)
        assertEquals(8, after.get("muxXudpMaxInnerConns").asInt)
        assertEquals("reject", after.get("muxXudpProxyUDP443").asString)
        assertEquals(1024, after.get("muxMaxReuseTimes").asInt)
        assertEquals(1024, after.get("muxXudpMaxReuseTimes").asInt)
        assertNull(out.review)
        for ((key, value) in before.entrySet()) assertEquals(value, after.get(key), key)
        assertEquals(NoraMuxProfileMigration.Result.Keep, NoraMuxProfileMigration.plan(out.json, legacy))
    }

    @Test fun explicitNewPresetIsNeverOverwritten() {
        val raw = profile("\"muxEnabled\":false,\"muxMaxInnerConns\":0,")
        assertEquals(NoraMuxProfileMigration.Result.Keep, NoraMuxProfileMigration.plan(raw, legacy))
    }

    @Test fun incompatibleCaseIsMarkedNotSilentlyChangedAndIsIdempotent() {
        val raw = profile()
        val incompatible = legacy.copy(udp = "-1")
        val out = NoraMuxProfileMigration.plan(raw, incompatible) as NoraMuxProfileMigration.Result.Rewrite
        val json = JsonParser.parseString(out.json).asJsonObject
        assertEquals("UDP_BYPASS", json.get("noraLegacyMuxReview").asString)
        assertFalse(json.has("muxEnabled"))
        assertEquals(NoraMuxMigrationPolicy.Reason.UDP_BYPASS, out.review)
        assertEquals(NoraMuxProfileMigration.Result.Keep, NoraMuxProfileMigration.plan(out.json, incompatible))
    }

    @Test fun disabledMuxDoesNotRewriteOrdinaryProfiles() {
        assertEquals(NoraMuxProfileMigration.Result.Keep, NoraMuxProfileMigration.plan(profile(), legacy.copy(enabled = false)))
    }

    @Test fun malformedJsonIsNotReplacedByAnEmptyProfile() {
        for (raw in listOf("", "not json", "[]", "null", """{"configType":123}""", """{"name":"old"}"""))
            assertEquals(NoraMuxProfileMigration.Result.Invalid, NoraMuxProfileMigration.plan(raw, legacy))
    }

    @Test fun flowVisionAndXdriveUsePinnedEngineSemantics() {
        val vision = profile("\"flow\":\"xtls-rprx-vision\",")
        val visionOut = NoraMuxProfileMigration.plan(vision, legacy) as NoraMuxProfileMigration.Result.Rewrite
        assertEquals(0, JsonParser.parseString(visionOut.json).asJsonObject.get("muxMaxInnerConns").asInt)
        val xdrive = profile().replace("\"tcp\"", "\"xdrive\"")
        val xdriveOut = NoraMuxProfileMigration.plan(xdrive, legacy.copy(enabled = false, udp443 = "skip")) as NoraMuxProfileMigration.Result.Rewrite
        val json = JsonParser.parseString(xdriveOut.json).asJsonObject
        assertEquals(128, json.get("muxMaxInnerConns").asInt)
        assertEquals("reject", json.get("muxXudpProxyUDP443").asString)
        assertFalse(json.has("muxMaxReuseTimes"))
    }
}
