package com.v2ray.ang.ui.main

import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.SSLException

internal class NoraReleaseHttpException(val status: Int) :
    IOException("ارتباط با سرور به‌روزرسانی برقرار نشد (HTTP $status).")

/** The mirror is the owner's existing official static Pages endpoint, not an anonymous API retry. */
internal object NoraReleaseFeed {
    const val MIRROR_URL = "https://hazhanhasani.github.io/noraproxy/android-release-catalog.json"
    enum class Source { API, MIRROR }
    data class Response(val bytes: ByteArray, val source: Source)

    /** Exact official static endpoint. Never follow redirects or send credentials. */
    fun readOfficialMirror(): ByteArray {
        val conn = (URL(MIRROR_URL).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 20000
            readTimeout = 45000
            setRequestProperty("User-Agent", "NoraProxy-Android")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode != 200) throw NoraReleaseHttpException(conn.responseCode)
            return readBoundedBody(conn, 2_097_152)
        } finally { conn.disconnect() }
    }

    fun readBoundedBody(conn: HttpURLConnection, limit: Int): ByteArray =
        conn.inputStream.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = stream.read(buffer)
                if (n == -1) break
                require(output.size() <= limit - n) { "پاسخ بیش از حد بزرگ است." }
                output.write(buffer, 0, n)
            }
            output.toByteArray()
        }

    /** Strict public metadata envelope; package selection/verification remains shared with the API. */
    fun parseMirror(bytes: ByteArray): String {
        require(bytes.size in 1..2_097_152) { "حجم فهرست پشتیبان معتبر نیست." }
        val catalog = JsonReader(StringReader(bytes.toString(Charsets.UTF_8))).use { reader ->
            reader.strictness = Strictness.STRICT
            val value = JsonParser.parseReader(reader)
            require(reader.peek() == JsonToken.END_DOCUMENT && value.isJsonObject)
            value.asJsonObject
        }
        val schema = catalog.get("schema")
        require(schema?.isJsonPrimitive == true && schema.asJsonPrimitive.isNumber && schema.asString == "1") {
            "قالب فهرست پشتیبان معتبر نیست."
        }
        val generated = catalog.get("generated_at")
        require(generated?.isJsonPrimitive == true && generated.asJsonPrimitive.isString &&
            Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z").matches(generated.asString)) {
            "تاریخ فهرست پشتیبان معتبر نیست."
        }
        val releases = catalog.getAsJsonArray("releases") ?: error("فهرست نسخه‌ها معتبر نیست.")
        require(releases.size() in 1..10)
        val seen = HashSet<String>()
        var hasStable = false
        for (item in releases) {
            require(item.isJsonObject)
            val release = item.asJsonObject
            val tag = release.get("tag_name")
            val draft = release.get("draft")
            val beta = release.get("prerelease")
            require(tag?.isJsonPrimitive == true && tag.asJsonPrimitive.isString &&
                draft?.isJsonPrimitive == true && draft.asJsonPrimitive.isBoolean && !draft.asBoolean &&
                beta?.isJsonPrimitive == true && beta.asJsonPrimitive.isBoolean)
            val identity = NoraReleasePolicy.ReleaseTag(tag.asString, beta.asBoolean, false)
            require(seen.add(identity.tag) &&
                NoraReleasePolicy.updateTags(listOf(identity), "0.0.0", true).size == 1)
            require(release.get("assets")?.isJsonArray == true)
            if (!identity.prerelease) hasStable = true
        }
        require(hasStable) { "نسخهٔ پایدار در فهرست پشتیبان نیست." }
        return releases.toString()
    }

    fun fetch(primary: () -> ByteArray, mirror: () -> ByteArray): Response {
        try {
            return Response(primary(), Source.API)
        } catch (failure: IOException) {
            // Authentication failures other than public API 403, missing resources,
            // TLS trust failures and invalid/oversize successful data must not be hidden.
            if (failure is SSLException ||
                (failure is NoraReleaseHttpException && failure.status !in setOf(403, 429) &&
                    failure.status !in 500..599)) throw failure
            return Response(mirror(), Source.MIRROR)
        }
    }
}
