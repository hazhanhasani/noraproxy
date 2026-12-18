package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import com.v2ray.ang.ui.main.EmbeddedOpenTunPlan.Prefix

class EmbeddedOpenTunPlanTest {
    private val addresses = listOf(Prefix("10.0.0.9", 24), Prefix("2001:db8::9", 64))

    @Test fun nativeOptionsRequireRoutesAndBoundDns() {
        val options = OpenTunOptions()
        assertTrue(options.add(1, "10.0.0.7", 24))
        assertThrows(ProfileError::class.java) { options.plan() }
        assertTrue(options.add(2, "0.0.0.0", 0))
        assertThrows(ProfileError::class.java) { options.plan() }
        assertTrue(options.add(4, "10.0.0.53", 0))
        assertTrue(options.add(7, "", 0))
        assertTrue(options.add(4, "10.0.0.54", 0))
        assertTrue(options.add(6, "", 1400))
        assertEquals(listOf("10.0.0.54"), options.plan().dns)
        assertEquals(1400, options.plan().mtu)
        repeat(15) { assertTrue(options.add(4, "10.0.0.54", 0)) }
        assertFalse(options.add(4, "10.0.0.54", 0))
        assertThrows(ProfileError::class.java) { options.plan() }
    }

    @Test fun reportsOnlyTheRejectedStageForRoutesDnsAndMtu() {
        val options = OpenTunOptions()
        options.add(1, "10.0.0.7", 24)
        assertEquals(OpenTunDiagnostic.ROUTE,
            assertThrows(OpenTunRejected::class.java) { options.plan() }.diagnostic)
        options.add(2, "0.0.0.0", 0)
        assertEquals(OpenTunDiagnostic.DNS,
            assertThrows(OpenTunRejected::class.java) { options.plan() }.diagnostic)
        options.add(4, "10.0.0.54", 0)
        options.add(6, "", 500)
        val mtu = assertThrows(OpenTunRejected::class.java) { options.plan() }
        assertEquals(OpenTunDiagnostic.ESTABLISH, mtu.diagnostic)
        assertFalse(mtu.message.orEmpty().contains("10.0.0.54"))
        options.add(6, "", 1400)
        assertEquals(1400, options.plan().mtu)
    }

    @Test fun masksRoutesWithoutChangingInterfaceAddresses() {
        val plan = EmbeddedOpenTunPlan.validate(addresses,
            listOf(Prefix("10.0.0.7", 8), Prefix("10.0.0.0", 8), Prefix("2001:db8::7", 64)),
            listOf(Prefix("10.1.0.7", 16)),
            listOf("10.0.0.53", "2001:db8::53"), listOf("Example.Org.", "example.org"), 1400)
        assertEquals("10.0.0.9", plan.addresses.first().address)
        assertEquals(Prefix("10.0.0.0", 8), plan.routes.first())
        assertEquals(Prefix("10.1.0.0", 16), plan.excluded.single())
        assertEquals(2, plan.routes.size)
        assertEquals(2, plan.dns.size)
        assertEquals(listOf("example.org"), plan.searchDomains)
    }

    @Test fun rejectsScopedAndIpv4MappedIpv6Input() {
        for (invalid in listOf("fe80::1%1", "::ffff:192.0.2.1")) {
            assertThrows(ProfileError::class.java) {
                EmbeddedOpenTunPlan.validate(listOf(Prefix(invalid, 24)), emptyList(), emptyList(),
                    emptyList(), emptyList(), null)
            }
        }
    }

    @Test fun rejectsInvalidOrContradictoryConfiguration() {
        assertThrows(ProfileError::class.java) {
            EmbeddedOpenTunPlan.validate(addresses, listOf(Prefix("10.0.0.7", 8)),
                listOf(Prefix("10.0.0.0", 8)), emptyList(), emptyList(), null)
        }
        assertThrows(ProfileError::class.java) {
            EmbeddedOpenTunPlan.validate(addresses, emptyList(), emptyList(), listOf("dns.example.org"), emptyList(), null)
        }
        assertThrows(ProfileError::class.java) {
            EmbeddedOpenTunPlan.validate(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null)
        }
        assertThrows(ProfileError::class.java) {
            EmbeddedOpenTunPlan.validate(addresses, listOf(Prefix("2001:db8::", 129)),
                emptyList(), emptyList(), emptyList(), null)
        }
    }
}

class EmbeddedOpenTunCallbacksTest {
    @Test fun deniesUnprotectedDuplicateAndStaleCallbacks() {
        val gate = EmbeddedOpenTunCallbacks()
        val first = requireNotNull(gate.begin())
        assertNull(gate.begin())
        assertNull(gate.establish(first) { error("must not allocate TUN") })
        assertFalse(gate.protect(first, -1) { error("must not protect invalid fd") })
        assertFalse(gate.protect(first, 9) { false })
        assertNull(gate.establish(first) { error("protection was denied") })
        assertTrue(gate.protect(first, 9) { it == 9 })
        assertEquals(10, gate.establish(first) { 10 })
        assertNull(gate.establish(first) { error("duplicate TUN") })
        gate.end(first)
        val second = requireNotNull(gate.begin())
        gate.end(first)
        assertFalse(gate.protect(first, 9) { error("stale socket callback") })
        assertNull(gate.establish(first) { error("stale TUN callback") })
        assertNull(gate.establish(second) { error("protection must not carry over") })
        assertTrue(gate.protect(second, 11) { true })
        assertThrows(IllegalStateException::class.java) {
            gate.establish(second) { error("platform establishment failed") }
        }
        assertEquals(12, gate.establish(second) { 12 })
        gate.end(second)
        assertNull(gate.establish(second) { error("stopped session") })
    }
}
