package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraMuxMigrationPolicyTest {
    private fun decide(
        enabled: Boolean = true, tcp: String? = "8", udp: String? = "8",
        udp443: String? = "reject", protocol: String = "VLESS",
        transport: String = "tcp", vision: Boolean = false, explicit: Boolean = false,
    ) = NoraMuxMigrationPolicy.decide(enabled, tcp, udp, udp443, protocol, transport, vision, explicit)

    @Test fun neverOverwritesNewExplicitProfilesOrEnablesDisabledLegacyMux() {
        assertEquals(NoraMuxMigrationPolicy.Decision.Keep, decide(explicit = true))
        assertEquals(NoraMuxMigrationPolicy.Decision.Keep, decide(enabled = false))
        assertEquals(NoraMuxMigrationPolicy.Decision.Keep, decide(protocol = "TROJAN"))
        assertEquals(NoraMuxMigrationPolicy.Decision.Keep, decide(transport = "xhttp"))
    }

    @Test fun translatesEffectiveOldPoolSizesRatherThanRequestedNumbers() {
        val expected = NoraMuxMigrationPolicy.Decision.Mapped(128, 8, "reject", 1024, 1024)
        for (old in listOf("0", "1", "8", "128")) assertEquals(expected, decide(tcp = old))
        assertEquals(NoraMuxMigrationPolicy.Decision.Mapped(512, 0, "allow", 1024, 1024),
            decide(tcp = "512", udp = "0", udp443 = "allow", protocol = "VMESS"))
    }

    @Test fun explicitZeroTcpPoolMustNotBecomeDefaultEight() {
        assertEquals(NoraMuxMigrationPolicy.Decision.Mapped(0, 7, "skip", 1024, 1024),
            decide(tcp = "-1", udp = "7", udp443 = "skip"))
        assertEquals(NoraMuxMigrationPolicy.Decision.Mapped(0, 8, "reject", 1024, 1024),
            decide(tcp = "8", udp = "8", vision = true))
    }

    @Test fun cannotTurnOldUdpBypassIntoSharedTcpMuxSilently() {
        assertEquals(NoraMuxMigrationPolicy.Decision.Review(NoraMuxMigrationPolicy.Reason.UDP_BYPASS),
            decide(tcp = "8", udp = "-1"))
    }

    @Test fun oldRejectOnNoPoolsMustNotBecomeAnUnrestrictedConfiguration() {
        assertEquals(NoraMuxMigrationPolicy.Decision.Review(NoraMuxMigrationPolicy.Reason.UDP443_WITHOUT_POOL),
            decide(tcp = "-1", udp = "0"))
        assertEquals(NoraMuxMigrationPolicy.Decision.Review(NoraMuxMigrationPolicy.Reason.UDP443_WITHOUT_POOL),
            decide(tcp = "-1", udp = "-1"))
        assertEquals(NoraMuxMigrationPolicy.Decision.Off, decide(tcp = "-1", udp = "0", udp443 = "allow"))
        assertEquals(NoraMuxMigrationPolicy.Decision.Off, decide(tcp = "-1", udp = "-1", udp443 = "skip"))
    }

    @Test fun invalidLegacyValuesNeedReviewNotSilentDefaults() {
        for (value in listOf("", "garbage", "32768", "-32769", " 8 "))
            assertEquals(NoraMuxMigrationPolicy.Decision.Review(NoraMuxMigrationPolicy.Reason.INVALID_LEGACY),
                decide(tcp = value))
        assertEquals(NoraMuxMigrationPolicy.Decision.Review(NoraMuxMigrationPolicy.Reason.INVALID_LEGACY),
            decide(udp443 = "unknown"))
    }

    @Test fun xdrivePreservesForcedPoolsAndNeverAcceptsSkip() {
        assertEquals(NoraMuxMigrationPolicy.Decision.Xdrive(128, 8, "reject"),
            decide(enabled = false, tcp = "-1", udp = "-1", udp443 = "skip", transport = "xdrive"))
        assertEquals(NoraMuxMigrationPolicy.Decision.Xdrive(512, 0, "allow"),
            decide(tcp = "512", udp = "0", udp443 = "allow", transport = "xdrive"))
        assertEquals(NoraMuxMigrationPolicy.Decision.Keep,
            decide(transport = "xdrive", explicit = true))
    }
}
