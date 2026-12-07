package com.v2ray.ang.ui.main

import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraSubscriptionIdentityTest {
    private val base = "Abcdef1234567890Abcdef12"

    @Test fun providerIdsAreStableAndHostScoped() {
        val first = NoraSubscriptionIdentity.hwidForHost(base, "Panel.Example")
        assertEquals(32, first.length)
        assertTrue(first.matches(Regex("^[0-9a-f]{32}$")))
        assertEquals(first, NoraSubscriptionIdentity.hwidForHost(base, "panel.example"))
        assertNotEquals(first, NoraSubscriptionIdentity.hwidForHost(base, "other.example"))
    }

    @Test fun generatedSecretIsRandom() {
        val first = NoraSubscriptionIdentity.newHwid()
        assertEquals(24, first.length)
        assertTrue(first.matches(Regex("^[A-Za-z0-9]{24}$")))
        assertNotEquals(first, NoraSubscriptionIdentity.newHwid())
    }

    @Test fun addsHwidWithoutDroppingCustomHeaders() {
        val result = NoraSubscriptionIdentity.headersFor(
            "https://panel.example/sub", """{"Accept":"text/plain","X-Panel":"nora"}""",
            enabled = true, base = base
        )
        val headers = JsonUtil.parseHeadersToMap(result)
        assertEquals("text/plain", headers["Accept"])
        assertEquals("nora", headers["X-Panel"])
        assertEquals(NoraSubscriptionIdentity.hwidForHost(base, "panel.example"), headers["x-hwid"])
    }

    @Test fun explicitUserHwidTakesPrecedence() {
        val supplied = """{"X-HWID":"provider-compatible-id","Accept":"text/plain"}"""
        assertEquals(supplied, NoraSubscriptionIdentity.headersFor(
            "https://panel.example/sub", supplied, enabled = true, base = base
        ))
    }

    @Test fun disabledOrUnsafeTargetsDoNotReceiveAnIdentity() {
        val supplied = """{"Accept":"text/plain"}"""
        assertEquals(supplied, NoraSubscriptionIdentity.headersFor(
            "https://panel.example/sub", supplied, enabled = false, base = base
        ))
        for (url in listOf("http://panel.example/sub", "https://localhost/sub",
            "https://127.0.0.1/sub", "https://10.0.0.1/sub")) {
            assertEquals(supplied, NoraSubscriptionIdentity.headersFor(url, supplied, enabled = true, base = base))
        }
    }

    @Test fun malformedCustomHeadersArePreserved() {
        val supplied = "not-json"
        assertEquals(supplied, NoraSubscriptionIdentity.headersFor(
            "https://panel.example/sub", supplied, enabled = true, base = base
        ))
    }
}
