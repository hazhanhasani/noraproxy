package com.v2ray.ang.ui.main

import java.io.IOException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraReleaseFeedTest {
    @Test fun directSuccessNeverRequestsMirror() {
        val result = NoraReleaseFeed.fetch({ "api".toByteArray() }, { error("unexpected mirror") })
        assertEquals(NoraReleaseFeed.Source.API, result.source)
        assertArrayEquals("api".toByteArray(), result.bytes)
    }

    @Test fun transientAndRateLimitedApiUseExactlyOneOfficialMirror() {
        for (error in listOf(NoraReleaseHttpException(403), NoraReleaseHttpException(429),
            NoraReleaseHttpException(503), IOException("network unavailable"))) {
            var calls = 0
            val result = NoraReleaseFeed.fetch({ throw error }, { calls++; "mirror".toByteArray() })
            assertEquals(1, calls)
            assertEquals(NoraReleaseFeed.Source.MIRROR, result.source)
            assertArrayEquals("mirror".toByteArray(), result.bytes)
        }
    }

    @Test fun deniedOrMissingEndpointAndInvalidSuccessfulDataNeverFallback() {
        for (error in listOf(NoraReleaseHttpException(401), NoraReleaseHttpException(404),
            IllegalArgumentException("Invalid bounded response"), javax.net.ssl.SSLHandshakeException("Untrusted TLS"))) {
            val actual = assertThrows(Exception::class.java) {
                NoraReleaseFeed.fetch({ throw error }, { fail("Unexpected mirror request") })
            }
            assertSame(error, actual)
        }
    }

    @Test fun mirrorSchemaCannotCoerceDraftOrTrackOrAcceptDuplicateTags() {
        val stable = """{"tag_name":"v0.4.0","draft":false,"prerelease":false,"assets":[],"body":""}"""
        val beta = """{"tag_name":"v0.4.1-beta.1","draft":false,"prerelease":true,"assets":[],"body":""}"""
        fun payload(releases: String, schema: String = "1") =
            """{"schema":$schema,"generated_at":"2027-01-01T12:00:00Z","releases":[$releases]}""".toByteArray()
        val accepted = NoraReleaseFeed.parseMirror(payload("$stable,$beta"))
        assertTrue(accepted.contains("v0.4.0"))
        assertTrue(accepted.contains("v0.4.1-beta.1"))
        for (invalid in listOf(
            payload(stable, "\"1\""), payload(stable, "2"), payload("$stable,$stable"),
            payload(beta), payload(stable.replace("\"draft\":false", "\"draft\":true")),
            payload(stable.replace("\"draft\":false", "\"draft\":\"false\"")),
            payload(stable.replace("\"prerelease\":false", "\"prerelease\":true")),
            payload("$stable," + beta.replace("\"prerelease\":true", "\"prerelease\":false")),
            payload(stable.replace("v0.4.0", "v0.4.0-dev")),
        )) assertThrows(Exception::class.java) { NoraReleaseFeed.parseMirror(invalid) }
    }

    @Test fun fallbackFailureRemainsFailure() {
        assertThrows(IOException::class.java) {
            NoraReleaseFeed.fetch({ throw NoraReleaseHttpException(403) }, { throw IOException("Mirror failed") })
        }
    }
}
