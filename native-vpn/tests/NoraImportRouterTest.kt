package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraImportRouterTest {
    @Test fun panelLinksAreExplicitAndRestricted() {
        val input = NoraImportRouter.classify("matelink://import?url=https%3A%2F%2Fexample.org%2Fprefix%2Fapi%2Fsub%2Fdemo")
        assertEquals("https://example.org/prefix/api/sub/demo/subscription?format=json", (input as NoraImportPayload.Panel).endpoint)
        for (link in listOf("http://example.org/sub/t", "https://127.0.0.1/sub/t", "https://example.org/sub/settings",
            "https://example.org/../sub/t", "https://example.org/sub/t&url=https://example.com/sub/t"))
            assertTrue(NoraImportRouter.classify("matelink://import?url=$link") is NoraImportPayload.Invalid)
        val panel = """{"data":{"configs":[{"protocol":"wireguard","config":"abc","remark":"NL"},{"protocol":"amneziawg","config":"other"}]}}"""
        assertEquals(listOf("abc" to "NL"), NoraProfileFormats.panelConfigs(panel))
    }

    @Test fun oneSubscriptionCreatesOneAutomaticGroupInput() {
        val input = NoraImportRouter.classify("https://sub.example.com/a?token=123")
        assertTrue(input is NoraImportPayload.Subscriptions)
        assertEquals(listOf("https://sub.example.com/a?token=123"),
            (input as NoraImportPayload.Subscriptions).urls)
    }

    @Test fun multipleSubscriptionLinksCreateIndependentGroupInputs() {
        val input = NoraImportRouter.classify(
            "https://sub.example.com/one\nhttps://sub.example.com/two"
        )
        assertTrue(input is NoraImportPayload.Subscriptions)
        assertEquals(2, (input as NoraImportPayload.Subscriptions).urls.size)
    }

    @Test fun duplicateUrlsAreDeduplicatedBeforeGroupCreation() {
        val input = NoraImportRouter.classify(
            "https://example.com/one\nhttps://example.com/one"
        ) as NoraImportPayload.Subscriptions
        assertEquals(1, input.urls.size)
    }

    @Test fun rawNodesRequireNoSelectedGroup() {
        val nodes = "vless://uuid@example.com:443#DE\n" +
            "trojan://secret@example.com:443#NL\nss://example"
        val input = NoraImportRouter.classify(nodes)
        assertTrue(input is NoraImportPayload.Raw)
        assertEquals(nodes, (input as NoraImportPayload.Raw).text)
    }

    @Test fun pastedUrisNormalizeOnlySchemeAndEdgeControls() {
        val raw = NoraImportRouter.classify(
            "\uFEFF\u2067VLESS://Account@Example.com:443#Name\u2069\r\n" +
                "vless://Account@Example.com:443#Name\n SOCKS5://Example.com:1080 "
        ) as NoraImportPayload.Raw
        assertEquals("vless://Account@Example.com:443#Name\nsocks5://Example.com:1080", raw.text)
        val subscription = NoraImportRouter.classify("\u200FHTTPS://Example.com/aB?token=Xy")
            as NoraImportPayload.Subscriptions
        assertEquals(listOf("https://Example.com/aB?token=Xy"), subscription.urls)
    }

    @Test fun recognizesMasqueShareScheme() {
        val result = NoraImportRouter.classify("MASQUE://example.net:443") as NoraImportPayload.Raw
        assertEquals("masque://example.net:443", result.text)
    }

    @Test fun rejectsBareSchemeAndReportsUnsupportedTuic() {
        assertTrue(NoraImportRouter.classify("vless://") is NoraImportPayload.Invalid)
        val result = NoraImportRouter.classify("tuic://id@example.com") as NoraImportPayload.Invalid
        assertTrue(result.reason.contains("TUIC"))
    }

    @Test fun mixedUrlsAndRawConfigsAreRejected() {
        assertTrue(NoraImportRouter.classify(
            "https://sub.example.com/user\nvless://uuid@example.com:443"
        ) is NoraImportPayload.Invalid)
    }

    @Test fun insecureAndLoopbackSubscriptionsAreRejected() {
        for (url in listOf(
            "http://example.com/sub", "https://127.0.0.1/sub",
            "https://localhost/sub", "https://user:pass@example.com/sub",
            "https://example.local/sub"
        )) {
            assertTrue(NoraImportRouter.classify(url) is NoraImportPayload.Invalid, "Should reject $url")
        }
    }

    @Test fun rejectsInvalidAndEmptyInputs() {
        assertTrue(NoraImportRouter.classify("not a config") is NoraImportPayload.Invalid)
        assertTrue(NoraImportRouter.classify("") is NoraImportPayload.Invalid)
    }

    @Test fun maximumTwentySubscriptionLinksPerImport() {
        val urls = (1..21).joinToString("\n") { "https://sub.example.com/$it" }
        assertTrue(NoraImportRouter.classify(urls) is NoraImportPayload.Invalid)
    }
}
