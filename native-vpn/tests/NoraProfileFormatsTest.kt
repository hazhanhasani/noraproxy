package com.v2ray.ang.ui.main

import java.net.URI
import kotlin.io.encoding.Base64
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraProfileFormatsTest {
    @Test fun importLinksRetainPathAndQueryCase() {
        val url = "https://sub.example.com/aB?k=Ab+X&n=2"
        for (link in listOf("hiddify://import/$url#name",
            "v2rayng://install-sub?url=https%3A%2F%2Fsub.example.com%2FaB%3Fk%3DAb%2BX%26n%3D2&name=test")) {
            assertEquals(listOf(url), (NoraImportRouter.classify(link) as NoraImportPayload.Subscriptions).urls)
        }
        for (bad in listOf("hiddify://import/https://localhost./test", "hiddify://import/http://example.org",
            "v2rayng://install-sub?url=https%3A%2F%2Fexample.com%0Aabc", "hiddify://import/https%3A%ZZ"))
            assertTrue(NoraImportRouter.classify(bad) is NoraImportPayload.Invalid)
    }

    @Test fun base64WrappedAndMixedInput() {
        val list = "trojan://abc@example.com:443#DE\nvless://abc@example.org:443#NL"
        val encoded = Base64.UrlSafe.encode(list.encodeToByteArray()).trimEnd('=').chunked(15).joinToString("\n")
        assertEquals(list, (NoraImportRouter.classify(encoded) as NoraImportPayload.Raw).text)
        assertTrue(NoraImportRouter.classify(Base64.Default.encode(
            (list + "\nhttps://sub.example.com").encodeToByteArray())) is NoraImportPayload.Invalid)
    }

    private val vless = """{"type":"vless","tag":"Test 1","server":"node.example.org","server_port":443,"uuid":"abc","tls":{"enabled":true,"server_name":"s.example.org"},"transport":{"type":"ws","path":"/path?a=2&b=3","headers":{"Host":"ws.example.org"}}}"""

    @Test fun singBoxTransportRetainsSpecialCharacters() {
        val body = """{"outbounds":[$vless]}"""
        val uri = URI(requireNotNull(NoraProfileFormats.convert(body)))
        assertEquals("node.example.org", uri.host)
        assertEquals("Test 1", uri.fragment)
        assertTrue(uri.rawQuery.contains("path=%2Fpath%3Fa%3D2%26b%3D3"))
        assertTrue(uri.query.contains("security=tls"))
        assertTrue(uri.query.contains("host=ws.example.org"))
        assertEquals(uri.toString(), NoraProfileFormats.subscriptionBody(body))
    }

    @Test fun clashAndSingBoxRejectIncompleteConversion() {
        val original = """{"outbounds":[{"protocol":"vless"}]}"""
        assertEquals(original, NoraProfileFormats.subscriptionBody(original))
        assertNull(NoraProfileFormats.subscriptionBody("""{"outbounds":[$vless,{"type":"tuic"}]}"""))
        assertNull(NoraProfileFormats.convert("""{"dns":{},"outbounds":[$vless]}"""))
        assertNull(NoraProfileFormats.convert("""{"outbounds":[$vless]}""".replace("enabled", "insecure")))
        val flat = "proxies:\n  - name: A\n    type: trojan\n    server: node.example.org\n    port: 443\n    password: 'a@b:x'"
        val result = requireNotNull(NoraProfileFormats.subscriptionBody(flat))
        assertEquals("a@b:x", URI(result).userInfo)
        assertNull(NoraProfileFormats.convert(flat + "\n    skip-cert-verify: true"))
        assertNull(NoraProfileFormats.convert(flat + "\n    port: 80"))
        assertNull(NoraProfileFormats.convert(flat + "\n    plugin: unsupported"))
        assertNull(NoraProfileFormats.convert(flat.replace("443", "65536")))
    }
}
