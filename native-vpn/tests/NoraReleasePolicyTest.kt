package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraReleasePolicyTest {
    @Test fun firstUpgradeAndAcknowledgement() {
        assertFalse(NoraReleasePolicy.shouldShow(null, "0.2.44", 100, 100))
        assertTrue(NoraReleasePolicy.shouldShow(null, "0.2.44", 100, 110))
        assertFalse(NoraReleasePolicy.shouldShow("0.2.44", "0.2.44", 100, 120))
        assertFalse(NoraReleasePolicy.shouldShow("0.2.45", "0.2.44", 100, 120))
        assertTrue(NoraReleasePolicy.shouldShow("0.2.44-dev", "0.2.44", 100, 120))
        assertTrue(NoraReleasePolicy.shouldShow("0.2.9", "0.2.10", 100, 120))
    }

    @Test fun skippedVersionsAreReadNewestFirst() {
        val all = listOf("0.2.10", "0.2.9", "0.2.11", "0.2.12", "future")
        assertEquals(listOf("0.2.11", "0.2.10"), NoraReleasePolicy.changes(all, "0.2.9", "0.2.11"))
        assertEquals(listOf("0.2.11"), NoraReleasePolicy.changes(all, null, "0.2.11-dev"))
        assertEquals(emptyList<String>(), NoraReleasePolicy.changes(all, "0.2.11", "0.2.11"))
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
