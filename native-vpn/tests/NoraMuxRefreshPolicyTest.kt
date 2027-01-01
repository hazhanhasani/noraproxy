package com.v2ray.ang.ui.main

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraMuxRefreshPolicyTest {
    private fun row(password: String = "fixture-a", extra: String = "", added: Int = 1, raw: String? = null) =
        NoraMuxRefreshPolicy.Row("""{"configType":"VLESS","server":"127.0.0.1","serverPort":"443","password":"$password","remarks":"same label","addedTime":$added,$extra"subscriptionId":"qa"}""", raw)

    @Test fun exactReimportKeepsOldProfileOverridesAndReviewReasons() {
        val old = row(extra = "\"muxEnabled\":true,\"muxMaxInnerConns\":128,\"muxXudpMaxInnerConns\":8,")
        val fresh = row(added = 2)
        val out = NoraMuxRefreshPolicy.transfer(listOf(old), fresh) as NoraMuxRefreshPolicy.Result.Rewrite
        val json = JsonParser.parseString(out.json).asJsonObject
        assertEquals(2, json.get("addedTime").asInt)
        assertEquals(128, json.get("muxMaxInnerConns").asInt)
        val reviewed = row(extra = "\"noraLegacyMuxReview\":\"UDP_BYPASS\",")
        val reviewOut = NoraMuxRefreshPolicy.transfer(listOf(reviewed), fresh) as NoraMuxRefreshPolicy.Result.Rewrite
        assertEquals("UDP_BYPASS", JsonParser.parseString(reviewOut.json).asJsonObject.get("noraLegacyMuxReview").asString)
    }

    @Test fun matchingNameOrHostDoesNotTransferAcrossDifferentExactConfigs() {
        val old = row(extra = "\"muxEnabled\":false,")
        assertEquals(NoraMuxRefreshPolicy.Result.Keep, NoraMuxRefreshPolicy.transfer(listOf(old), row(password = "fixture-b")))
        assertEquals(NoraMuxRefreshPolicy.Result.Keep, NoraMuxRefreshPolicy.transfer(listOf(old.copy(rawPayload = "raw-a")), row(raw = "raw-b")))
    }

    @Test fun newExplicitPoolSettingsAreNeverOverwritten() {
        val old = row(extra = "\"muxEnabled\":true,\"muxMaxInnerConns\":128,")
        val fresh = row(extra = "\"muxEnabled\":false,")
        assertEquals(NoraMuxRefreshPolicy.Result.Keep, NoraMuxRefreshPolicy.transfer(listOf(old), fresh))
    }

    @Test fun ambiguousDuplicatesDoNotSilentlyChooseAnotherProfilesOptions() {
        val oldA = row(extra = "\"muxEnabled\":true,\"muxMaxInnerConns\":128,")
        val oldB = row(extra = "\"muxEnabled\":false,")
        val review = NoraMuxRefreshPolicy.transfer(listOf(oldA,oldB), row()) as NoraMuxRefreshPolicy.Result.Rewrite
        val json = JsonParser.parseString(review.json).asJsonObject
        assertFalse(json.has("muxEnabled"))
        assertEquals("AMBIGUOUS_REFRESH", json.get("noraLegacyMuxReview").asString)
        val same = NoraMuxRefreshPolicy.transfer(listOf(oldA,oldA.copy()), row()) as NoraMuxRefreshPolicy.Result.Rewrite
        assertEquals(128, JsonParser.parseString(same.json).asJsonObject.get("muxMaxInnerConns").asInt)
    }
}
