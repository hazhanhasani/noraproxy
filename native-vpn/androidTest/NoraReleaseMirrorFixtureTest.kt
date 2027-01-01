package com.v2ray.ang.ui.main

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real TLS to the owner's already-published metadata; only the primary 403 is a deliberate test fixture. */
@RunWith(AndroidJUnit4::class)
class NoraReleaseMirrorFixtureTest {
    @Test fun publicMirrorRepairsRateLimitedMetadataWithoutRelaxingSelection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("app.noraproxy", context.packageName)
        assertTrue(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val feed = NoraReleaseFeed.fetch({ throw NoraReleaseHttpException(403) }, NoraReleaseFeed::readOfficialMirror)
        assertEquals(NoraReleaseFeed.Source.MIRROR, feed.source)
        val releases = JSONArray(NoraReleaseFeed.parseMirror(feed.bytes))
        val tags = (0 until releases.length()).map { releases.getJSONObject(it) }.map {
            NoraReleasePolicy.ReleaseTag(it.getString("tag_name"), it.getBoolean("prerelease"), it.getBoolean("draft"))
        }
        // The current public beta is not a stable offer; an explicit opt-in selects it.
        assertTrue(NoraReleasePolicy.updateTags(tags, "0.4.0", false).isEmpty())
        assertEquals("v0.4.1-beta.1", NoraReleasePolicy.updateTags(tags, "0.4.0", true).first().tag)
        val beta = (0 until releases.length()).map { releases.getJSONObject(it) }.single {
            it.getString("tag_name") == "v0.4.1-beta.1"
        }
        val assets = beta.getJSONArray("assets")
        val actual = (0 until assets.length()).map { assets.getJSONObject(it) }
        val full = NoraReleasePolicy.updatePackageName("0.4.1-beta.1",
            setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64"))
        val lite = NoraReleasePolicy.updatePackageName("0.4.1-beta.1", setOf("x86_64"))
        assertEquals("sha256:cb4df73e7b04780b8c0c7337f6e1d938fefdcd5c865691cee280847b8f85d834",
            actual.single { it.getString("name") == full }.getString("digest"))
        assertEquals("sha256:58a2bc5ce102c5389ef60ec385351ce21fb0df9590aea8b481dbbf4c2fc2354b",
            actual.single { it.getString("name") == lite }.getString("digest"))
        // No APK download or install was attempted by this metadata-only fixture.
    }
}
