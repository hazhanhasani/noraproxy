package com.v2ray.ang.ui.main

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

data class NoraUpdateState(
    val busy: Boolean = false,
    val progress: Int = 0,
    val available: Boolean = false,
    val downloaded: Boolean = false,
    val version: String = "",
    val notes: String = "",
    val sizeBytes: Long = 0,
    val compact: Boolean = false,
    val message: String = "بررسی نسخه جدید"
)

/** Full download stays in NoraProxy. Only the final OS installation requires consent. */
class NoraUpdater(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val data = MutableStateFlow(NoraUpdateState())
    val state = data.asStateFlow()
    private data class Release(val version: String, val notes: String, val url: String, val sha: String, val size: Long, val compact: Boolean)
    private var candidate: Release? = null
    private var downloaded: File? = null

    fun dispose() = scope.cancel()

    fun check() {
        if (data.value.busy) return
        scope.launch {
            data.value = NoraUpdateState(busy = true, message = "بررسی نسخه جدید...")
            try {
                val remote = withContext(Dispatchers.IO) { fetchRelease() }
                candidate = if (isNewer(remote.version)) remote else null
                downloaded = null
                data.value = NoraUpdateState(
                    available = candidate != null, version = candidate?.version.orEmpty(),
                    notes = candidate?.notes.orEmpty(),
                    sizeBytes = candidate?.size ?: 0L,
                    compact = candidate?.compact == true,
                    message = if (candidate != null) "نسخه جدید برای دانلود آماده است."
                    else "NoraProxy به‌روز است."
                )
            } catch (e: Exception) {
                data.value = NoraUpdateState(message = "بررسی ناموفق: " + (e.message ?: "خطا").take(95))
            }
        }
    }

    fun download() {
        val release = candidate ?: return
        if (data.value.busy) return
        scope.launch {
            data.value = data.value.copy(busy = true, progress = 0, message = "در حال دانلود درون برنامه...")
            try {
                downloaded = withContext(Dispatchers.IO) { downloadAndVerify(release) }
                data.value = data.value.copy(busy = false, downloaded = true, progress = 100,
                    message = "APK و امضای آن تأیید شد. آماده نصب.")
            } catch (e: Exception) {
                downloaded = null
                data.value = data.value.copy(busy = false, downloaded = false,
                    message = "دانلود یا اعتبارسنجی ناموفق: " + (e.message ?: "خطا").take(85))
            }
        }
    }

    fun install() {
        val file = downloaded?.takeIf { it.isFile } ?: return
        val release = candidate ?: return
        if (data.value.busy) return
        try {
            // Require explicit Android installation permission. The final
            // confirmation UI is always displayed by the operating system.
            if (Build.VERSION.SDK_INT >= 26 &&
                !context.packageManager.canRequestPackageInstalls()) {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + context.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                data.value = data.value.copy(message =
                    "اجازه نصب را به NoraProxy بدهید و دوباره دکمه نصب را لمس کنید.")
                return
            }
        } catch (e: Exception) {
            data.value = data.value.copy(message =
                "اجازه نصب قابل دریافت نیست: " + (e.message ?: "خطا").take(80))
            return
        }

        scope.launch {
            data.value = data.value.copy(busy = true, message = "در حال آماده‌سازی نصب امن...")
            try {
                withContext(Dispatchers.IO) {
                    // Revalidate at the time of installation, not only after
                    // download. The APK is in application-private storage.
                    require(file.length() == release.size) { "حجم APK تغییر کرده است." }
                    val md = MessageDigest.getInstance("SHA-256")
                    file.inputStream().use { input ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            md.update(buffer, 0, count)
                        }
                    }
                    val hash = md.digest().joinToString("") { "%02x".format(it) }
                    require(hash == release.sha) { "فایل نصب تغییر کرده است." }
                    verifyPackage(file)
                    stageInstall(file)
                }
                data.value = data.value.copy(
                    busy = false,
                    message = "فایل به نصب‌کننده اندروید منتقل شد؛ نصب را تأیید کنید."
                )
            } catch (e: Exception) {
                data.value = data.value.copy(
                    busy = false, downloaded = true,
                    message = "خطای آماده‌سازی نصب: " + (e.message ?: "خطا").take(110)
                )
            }
        }
    }

    /**
     * Stream the verified APK into Android's PackageInstaller, instead of
     * passing MIUI a FileProvider content URI via ACTION_VIEW. This avoids
     * OEM "There was a problem parsing the package" URI hand-off failures.
     */
    private fun stageInstall(file: File) {
        val installer = context.packageManager.packageInstaller
        val parameters = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        ).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }
        val sessionId = installer.createSession(parameters)
        var committed = false
        try {
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { source ->
                    session.openWrite("base.apk", 0, file.length()).use { target ->
                        source.copyTo(target, 1024 * 1024)
                        session.fsync(target)
                    }
                }
                val callback = Intent(context, NoraInstallResultActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // Must be mutable so Android can attach install status and
                // its user-confirmation Intent (Android 12+ requirement).
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                        PendingIntent.FLAG_MUTABLE else 0
                val sender = PendingIntent.getActivity(
                    context, sessionId, callback, flags
                ).intentSender
                session.commit(sender)
                committed = true
            }
        } finally {
            if (!committed) {
                runCatching { installer.abandonSession(sessionId) }
            }
        }
    }

    private fun fetchRelease(): Release {
        val response = JSONObject(readLimited(
            "https://api.github.com/repos/hazhanhasani/noraproxy/releases/latest", 524288
        ).toString(Charsets.UTF_8))
        require(!response.optBoolean("draft") && !response.optBoolean("prerelease"))
        val version = response.getString("tag_name").removePrefix("v")
        require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "نسخه نامعتبر است." }
        val assets = response.getJSONArray("assets")
        val tag = response.getString("tag_name")
        val prefix = "https://github.com/hazhanhasani/noraproxy/releases/download/$tag/"
        val uploaded = (0 until assets.length()).map { assets.getJSONObject(it) }.filter {
            it.optString("state") == "uploaded" &&
                it.optString("browser_download_url") == prefix + it.optString("name")
        }.associateBy { it.getString("name") }
        val digest = Regex("[a-f0-9]{64}")
        for (name in NoraReleasePolicy.packageNames(version, Build.SUPPORTED_ABIS.toList())) {
            val asset = uploaded[name] ?: continue
            val size = asset.optLong("size")
            if (size !in 1_000_000L..MAX_APK) continue
            val apiDigest = asset.optString("digest").removePrefix("sha256:").lowercase()
            val sha = if (apiDigest.matches(digest)) apiDigest else {
                val checksum = uploaded[name + ".sha256"] ?: continue
                val manifest = readLimited(checksum.getString("browser_download_url"), 4096)
                    .toString(Charsets.UTF_8).trim().split(Regex("\\s+"))
                if (manifest.size != 2 || manifest[1].removePrefix("*") != name) continue
                manifest[0].lowercase()
            }
            if (!sha.matches(digest)) continue
            val url = asset.getString("browser_download_url")
            validateUrl(url)
            val notes = response.optString("body").lineSequence()
                .filter(TunnelKind.Companion::showReleaseLine).joinToString("\n").trim()
            return Release(version, notes, url, sha, size, name.startsWith("NoraLite-"))
        }
        error("بستهٔ سازگار با امضا و اطلاعات بررسی فایل پیدا نشد.")
    }

    private fun isNewer(remote: String): Boolean {
        val currentVersion = context.packageManager
            .getPackageInfo(context.packageName, 0).versionName.orEmpty()
            .removePrefix("v")
        fun numeric(version: String): List<Int>? {
            val match = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-dev)?$""")
                .matchEntire(version) ?: return null
            return (1..3).map { match.groupValues[it].toInt() }
        }
        val installed = numeric(currentVersion) ?: return false
        val candidate = numeric(remote) ?: return false
        for (index in 0..2) {
            if (installed[index] != candidate[index]) {
                return candidate[index] > installed[index]
            }
        }
        // The signed -dev build is one versionCode behind its stable sibling.
        return currentVersion.endsWith("-dev") && !remote.endsWith("-dev")
    }

    private fun downloadAndVerify(release: Release): File {
        val dir = File(context.filesDir, "updates").apply { mkdirs() }
        val part = File(dir, "nora-upgrade.part.apk")
        val target = File(dir, "nora-upgrade.apk")
        part.delete()
        target.delete()
        try {
            val conn = open(release.url)
            try {
                require(conn.responseCode == 200) { "خطای شبکه" }
                val length = conn.contentLengthLong
                require(length < 0 || length <= MAX_APK) { "فایل بیش از حد بزرگ است." }
                val hash = MessageDigest.getInstance("SHA-256")
                var total = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(part).use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            val n = input.read(buffer)
                            if (n == -1) break
                            total += n
                            require(total <= MAX_APK) { "دانلود بیش از حد بزرگ است." }
                            hash.update(buffer, 0, n)
                            output.write(buffer, 0, n)
                            data.value = data.value.copy(progress =
                                (total * 100 / release.size).toInt().coerceIn(0, 99))
                        }
                        output.fd.sync()
                    }
                }
                require(total == release.size) { "دانلود ناقص است." }
                val actual = hash.digest().joinToString("") { "%02x".format(it) }
                require(actual == release.sha) { "هش فایل یکسان نیست." }
                verifyPackage(part)
                require(part.renameTo(target)) { "خطا در ذخیره APK" }
                return target
            } finally { conn.disconnect() }
        } catch (e: Exception) {
            part.delete()
            target.delete()
            throw e
        }
    }

    private fun verifyPackage(file: File) {
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        @Suppress("DEPRECATION")
        val apk = requireNotNull(manager.getPackageArchiveInfo(file.absolutePath, flags)) {
            "فایل APK قابل شناسایی نیست."
        }
        @Suppress("DEPRECATION")
        val own = manager.getPackageInfo(context.packageName, flags)
        require(apk.packageName == own.packageName) { "پکیج اشتباه است." }
        @Suppress("DEPRECATION")
        val oldCode = if (Build.VERSION.SDK_INT >= 28) own.longVersionCode else own.versionCode.toLong()
        @Suppress("DEPRECATION")
        val newCode = if (Build.VERSION.SDK_INT >= 28) apk.longVersionCode else apk.versionCode.toLong()
        require(newCode > oldCode) { "نسخه جدیدتر نیست." }
        @Suppress("DEPRECATION")
        fun certs(pkg: android.content.pm.PackageInfo): Set<String> {
            val list = if (Build.VERSION.SDK_INT >= 28)
                pkg.signingInfo?.apkContentsSigners else pkg.signatures
            return requireNotNull(list) { "امضای APK پیدا نشد." }
                .map { sig ->
                    MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                        .joinToString("") { "%02x".format(it) }
                }.toSet()
        }
        require(certs(own) == certs(apk)) { "امضای برنامه تغییر کرده است." }
    }

    private fun readLimited(url: String, limit: Int): ByteArray {
        val conn = open(url)
        try {
            if (conn.responseCode == 404) {
                error("هنوز نسخه رسمی در GitHub Releases منتشر نشده است.")
            }
            require(conn.responseCode == 200) {
                "ارتباط با سرور به‌روزرسانی برقرار نشد (HTTP " + conn.responseCode + ")."
            }
            conn.inputStream.use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = stream.read(buffer)
                    if (n == -1) break
                    output.write(buffer, 0, n)
                    require(output.size() <= limit) { "پاسخ بیش از حد بزرگ است." }
                }
                return output.toByteArray()
            }
        } finally { conn.disconnect() }
    }

    private fun open(raw: String): HttpURLConnection {
        var next = raw
        repeat(6) {
            validateUrl(next)
            val conn = (URL(next).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20000
                readTimeout = 45000
                setRequestProperty("User-Agent", "NoraProxy-Android")
                setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
            }
            if (conn.responseCode in 300..399) {
                val redirect = conn.getHeaderField("Location")
                    ?: error("آدرس دانلود معتبر نیست.")
                conn.disconnect()
                next = URI(next).resolve(redirect).toString()
            } else return conn
        }
        error("تغییرمسیر بیش از حد است.")
    }

    private fun validateUrl(raw: String) {
        val uri = URI(raw)
        require(uri.scheme == "https" && uri.userInfo == null) {
            "لینک HTTPS معتبر نیست."
        }
        require(uri.host.orEmpty().lowercase() in setOf(
            "api.github.com", "github.com",
            "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )) { "دامنه دانلود مجاز نیست." }
    }

    private companion object {
        const val MAX_APK = 200L * 1024L * 1024L
    }
}
