package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import com.v2ray.ang.ui.main.EmbeddedOpenTunPlan.Prefix

class EmbeddedOpenTunPlanTest {
    private val addresses = listOf(Prefix("10.0.0.9", 24), Prefix("2001:db8::9", 64))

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
