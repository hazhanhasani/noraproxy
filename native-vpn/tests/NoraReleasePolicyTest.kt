package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraReleasePolicyTest {
    @Test fun betaNotesFollowUpgradeOrderAndRemainSearchable() {
        val beta = "0.3.5-beta.1"
        val history = listOf("0.3.4", beta, "0.3.5", "0.3.6")
        assertTrue(NoraReleasePolicy.shouldShow("0.3.4", beta, 100, 120))
        assertFalse(NoraReleasePolicy.shouldShow(beta, beta, 100, 120))
        assertTrue(NoraReleasePolicy.shouldShow(beta, "0.3.5", 100, 120))
        assertEquals(listOf(beta), NoraReleasePolicy.changes(history, "0.3.4", beta))
        assertEquals(listOf(beta), NoraReleasePolicy.changes(history, null, "$beta-dev"))
        assertEquals(listOf("0.3.5"), NoraReleasePolicy.changes(history, beta, "0.3.5"))
        assertTrue(NoraReleasePolicy.matches(beta, beta, "v$beta"))
        assertFalse(NoraReleasePolicy.matches(beta, beta, "0.3.5"))
    }

    @Test fun firstUpgradeAndAcknowledgement() {
        assertFalse(NoraReleasePolicy.shouldShow(null, "0.2.44", 100, 100))
        assertTrue(NoraReleasePolicy.shouldShow(null, "0.2.44", 100, 110))
        assertFalse(NoraReleasePolicy.shouldShow("0.2.44", "0.2.44", 100, 120))
        assertFalse(NoraReleasePolicy.shouldShow("0.2.45", "0.2.44", 100, 120))
        assertTrue(NoraReleasePolicy.shouldShow("0.2.44-dev", "0.2.44", 100, 120))
        assertTrue(NoraReleasePolicy.shouldShow("0.2.9", "0.2.10", 100, 120))
    }

    @Test fun skippedVersionsShowOnlyTheInstalledRelease() {
        val all = listOf("0.2.10", "0.2.9", "0.2.11", "0.2.12", "future")
        assertEquals(listOf("0.2.11"), NoraReleasePolicy.changes(all, "0.2.9", "0.2.11"))
        assertEquals(listOf("0.2.11"), NoraReleasePolicy.changes(all, null, "0.2.11-dev"))
        assertEquals(emptyList<String>(), NoraReleasePolicy.changes(all, "0.2.11", "0.2.11"))
        assertEquals(emptyList<String>(), NoraReleasePolicy.changes(all, "0.2.11-dev", "0.2.11-dev"))
        assertEquals(listOf("0.2.11"), NoraReleasePolicy.changes(all, "0.2.11-dev", "0.2.11"))
        assertEquals(emptyList<String>(), NoraReleasePolicy.changes(all, "0.2.12", "0.2.11"))
        // Missing exact notes must never fall back to another release.
        assertEquals(emptyList<String>(), NoraReleasePolicy.changes(all, "0.2.9", "0.2.15"))
        val beta = listOf("0.4.0", "0.4.1-beta.1", "0.4.1-beta.2", "0.4.1-beta.3", "0.4.1")
        assertEquals(listOf("0.4.1-beta.3"), NoraReleasePolicy.changes(beta, "0.4.0", "0.4.1-beta.3"))
        assertEquals(listOf("0.4.1"), NoraReleasePolicy.changes(beta, "0.4.1-beta.1", "0.4.1"))
        assertEquals(listOf("0.4.1-beta.3"), NoraReleasePolicy.changes(beta, "0.4.0", "0.4.1-beta.3-dev"))
    }

    @Test fun explicitHistoryStillContainsOlderReleasesWithoutFutureVersions() {
        val all = listOf("0.4.0", "0.4.1-beta.1", "0.4.1-beta.2", "0.4.1", "0.4.2", "unknown", "0.4.0")
        assertEquals(listOf("0.4.1-beta.2", "0.4.1-beta.1", "0.4.0"),
            NoraReleasePolicy.history(all, "0.4.1-beta.2-dev"))
        assertEquals(listOf("0.4.1", "0.4.1-beta.2", "0.4.1-beta.1", "0.4.0"),
            NoraReleasePolicy.history(all, "0.4.1"))
        assertTrue(NoraReleasePolicy.history(all, "invalid").isEmpty())
    }

    @Test fun findVersionOrFeatureFromEitherKeyboard() {
        val notes = NoraReleasePolicy.searchKey("v0.2.44 به‌روزرسانی کانفیگ DNS")
        fun search(query: String) = NoraReleasePolicy.matches("0.2.44", notes, NoraReleasePolicy.searchKey(query))
        assertTrue(search("۰٫۲٫۴۴"))
        assertTrue(search("v٠.٢.٤٤"))
        assertFalse(search("0.2.4"))
        assertTrue(search("به روز رسانی"))
        assertTrue(search("كانفيگ"))
        assertTrue(search("dns"))
    }

    @Test fun betaOptInOnlyRanksCanonicalNewerReleaseTags() {
        val tags = listOf(
            NoraReleasePolicy.ReleaseTag("v0.4.0-beta.2", true),
            NoraReleasePolicy.ReleaseTag("v0.4.0-beta.10", true),
            NoraReleasePolicy.ReleaseTag("v0.3.2", false),
            NoraReleasePolicy.ReleaseTag("v0.3.1", false),
            NoraReleasePolicy.ReleaseTag("v0.3.0", false),
            NoraReleasePolicy.ReleaseTag("v0.3.3-beta.1", false),
            NoraReleasePolicy.ReleaseTag("v1.0.0", true),
            NoraReleasePolicy.ReleaseTag("v2.0.0", false, draft = true),
            NoraReleasePolicy.ReleaseTag("v0.5.0-beta.0", true),
            NoraReleasePolicy.ReleaseTag("v0.5.0-beta.01", true),
            NoraReleasePolicy.ReleaseTag("v00.5.0", false),
            NoraReleasePolicy.ReleaseTag("0.5.0", false),
            NoraReleasePolicy.ReleaseTag("windows-v1.2.3", false),
            NoraReleasePolicy.ReleaseTag("v1.0.0-dev", true),
            NoraReleasePolicy.ReleaseTag("v1.0.0-rc.1", true),
            NoraReleasePolicy.ReleaseTag("v1.0.0-beta.9999999999999999", true),
        )
        fun ranked(beta: Boolean) = NoraReleasePolicy.updateTags(tags, "0.3.1", beta).map { it.tag }
        assertEquals(listOf("v0.3.2"), ranked(false))
        assertEquals(listOf("v0.4.0-beta.10", "v0.4.0-beta.2", "v0.3.2"), ranked(true))
        assertEquals(listOf("NoraLite-0.4.0-beta.2-arm64-v8a.apk", "NoraProxy-0.4.0-beta.2.apk"),
            NoraReleasePolicy.packageNames("0.4.0-beta.2", listOf("arm64-v8a")))
    }

    @Test fun stableSiblingBeatsBetaAndSwitchingOffDoesNotDowngrade() {
        val tags = listOf(
            NoraReleasePolicy.ReleaseTag("v0.4.0-beta.2", true),
            NoraReleasePolicy.ReleaseTag("v0.4.0-beta.1", true),
            NoraReleasePolicy.ReleaseTag("v0.4.0", false),
            NoraReleasePolicy.ReleaseTag("v0.3.9", false),
        )
        fun names(installed: String, beta: Boolean) =
            NoraReleasePolicy.updateTags(tags, installed, beta).map { it.tag }
        assertEquals(listOf("v0.4.0"), names("0.4.0-beta.1", false))
        assertEquals(listOf("v0.4.0", "v0.4.0-beta.2"), names("0.4.0-beta.1", true))
        assertEquals(emptyList<String>(), names("0.4.0", true))
        assertEquals(emptyList<String>(), names("0.5.0-beta.1", false))
        assertEquals(emptyList<String>(), names("not-a-version", true))
        assertEquals(listOf("v0.4.0", "v0.4.0-beta.2", "v0.4.0-beta.1"), names("0.4.0-dev", true))
    }

    @Test fun updatePreservesInstalledFullOrExactLiteVariant() {
        val version = "0.3.4-beta.2"
        val all = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        assertEquals("NoraProxy-$version.apk", NoraReleasePolicy.updatePackageName(version, all))
        for (abi in all) {
            assertEquals("NoraLite-$version-$abi.apk", NoraReleasePolicy.updatePackageName(version, setOf(abi)))
        }
        assertNull(NoraReleasePolicy.updatePackageName(version, emptySet()))
        assertNull(NoraReleasePolicy.updatePackageName(version, setOf("mips")))
        assertNull(NoraReleasePolicy.updatePackageName(version, setOf("arm64-v8a", "x86_64")))
    }

    @Test fun preferNativeButRetainLegacyFallback() {
        val full = "NoraProxy-0.2.44.apk"
        for (abi in listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")) {
            assertEquals(listOf("NoraLite-0.2.44-$abi.apk", full),
                NoraReleasePolicy.packageNames("0.2.44", listOf(abi, "x86")))
        }
        assertEquals(listOf(full), NoraReleasePolicy.packageNames("0.2.44", listOf("unknown", "x86")))
        assertEquals(listOf(full), NoraReleasePolicy.packageNames("0.2.44", emptyList()))
    }
}
