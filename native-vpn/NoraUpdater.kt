package com.v2ray.ang.ui.main

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

data class NoraUpdateState(
    val busy: Boolean = false,
    val installing: Boolean = false,
    val confirmationReady: Boolean = false,
    val installPending: Boolean = false,
    val installPresented: Boolean = false,
    val betaEnabled: Boolean = false,
    val betaCandidate: Boolean = false,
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
    private val preferences = context.getSharedPreferences(NoraBetaInstall.PREFERENCES, Context.MODE_PRIVATE)
    private val data = MutableStateFlow(NoraUpdateState(betaEnabled = preferences.getBoolean(NoraBetaInstall.OPT_IN, false)))
    val state = data.asStateFlow()
    private data class Release(val tag: NoraReleasePolicy.ReleaseTag, val notes: String, val url: String,
                               val sha: String, val size: Long, val abis: Set<String>) {
        val version get() = tag.tag.removePrefix("v")
        val compact get() = abis.size == 1
    }

    private data class ReleaseLookup(val release: Release?, val source: NoraReleaseFeed.Source)

    // All selection/ownership changes occur on Main. Stale IO completions cannot publish UI state.
    private var candidate: Release? = null
    private var downloaded: File? = null
    private var operation: Job? = null
    private var generation = 0

    init {
        NoraInstallBridge.reconcile(context)
        scope.launch {
            NoraInstallBridge.state.collectLatest { status ->
                if (status == NoraInstallSignal.Idle) return@collectLatest
                val message = when (status) {
                    NoraInstallSignal.Awaiting -> "منتظر آماده‌شدن تأیید نصب از طرف اندروید…"
                    NoraInstallSignal.Ready -> "فایل بررسی شد. ادامهٔ نصب را بزنید و در اندروید آن را تأیید کنید."
                    NoraInstallSignal.Presented, NoraInstallSignal.ExistingConfirmation ->
                        "درخواست نصب در اندروید باز است. همان‌جا تأیید یا لغوش کنید."
                    NoraInstallSignal.Restage -> "درخواست قبلی آمادهٔ تأیید نیست. برای تلاش دوباره نصب را بزنید."
                    NoraInstallSignal.Cancelled -> "نصب لغو شد. می‌توانید دوباره تلاش کنید."
                    NoraInstallSignal.Failed -> "اندروید نتوانست درخواست نصب را کامل کند. دوباره تلاش کنید."
                    NoraInstallSignal.Finished -> "اندروید فرایند نصب را پایان داد. نسخهٔ فعلی را در برنامه ببینید."
                    NoraInstallSignal.Idle -> error("already handled")
                }
                data.value = data.value.copy(
                    confirmationReady = status == NoraInstallSignal.Ready,
                    installPending = status == NoraInstallSignal.Awaiting,
                    installPresented = status == NoraInstallSignal.Presented ||
                        status == NoraInstallSignal.ExistingConfirmation,
                    message = message
                )
                if (status == NoraInstallSignal.Awaiting) {
                    delay(30_000)
                    if (NoraInstallBridge.state.value == NoraInstallSignal.Awaiting)
                        NoraInstallBridge.abandonUnpresented(context)
                }
            }
        }
    }

    fun continueInstallation(activity: Activity?) {
        if (activity == null || !NoraInstallBridge.continueFrom(activity)) {
            if (data.value.confirmationReady) data.value = data.value.copy(
                message = "برای ادامهٔ نصب، برنامه را باز نگه دارید و دوباره دکمه را بزنید."
            )
        }
    }

    fun cancelPendingInstallation() = NoraInstallBridge.abandonUnpresented(context)

    fun resumeInstallationState() = NoraInstallBridge.reconcile(context)

    fun dispose() {
        scope.cancel()
        clearCandidate()
    }

    private fun clearCandidate() {
        candidate = null
        downloaded?.delete()
        downloaded = null
    }

    fun setBetaEnabled(enabled: Boolean) {
        if (data.value.installing || data.value.installPresented || data.value.betaEnabled == enabled) return
        if (!preferences.edit().putBoolean(NoraBetaInstall.OPT_IN, enabled).commit()) {
            data.value = data.value.copy(message = "ذخیرهٔ انتخاب کانال به‌روزرسانی انجام نشد.")
            return
        }
        NoraInstallBridge.abandonUnpresented(context)
        if (!enabled) NoraBetaInstall.revoke(context)
        generation++
        operation?.cancel()
        clearCandidate()
        data.value = NoraUpdateState(betaEnabled = enabled)
        check()
    }

    @Suppress("DEPRECATION")
    private fun installedVersion() = context.packageManager
        .getPackageInfo(context.packageName, 0).versionName.orEmpty()

    private fun allowed(release: Release, betaEnabled: Boolean) =
        NoraReleasePolicy.updateTags(listOf(release.tag), installedVersion(), betaEnabled).isNotEmpty()

    fun check() {
        NoraInstallBridge.reconcile(context)
        if (data.value.busy || data.value.installPending || data.value.confirmationReady ||
            data.value.installPresented) return
        clearCandidate()
        val selected = data.value.betaEnabled
        val attempt = ++generation
        data.value = NoraUpdateState(busy = true, betaEnabled = selected, message = "بررسی نسخه جدید...")
        operation = scope.launch {
            try {
                val lookup = withContext(Dispatchers.IO) { fetchRelease(installedVersion(), selected) }
                val remote = lookup.release
                if (attempt != generation) return@launch
                candidate = remote
                data.value = NoraUpdateState(
                    betaEnabled = selected, betaCandidate = remote?.tag?.prerelease == true,
                    available = remote != null, version = remote?.version.orEmpty(),
                    notes = remote?.notes.orEmpty(), sizeBytes = remote?.size ?: 0L,
                    compact = remote?.compact == true,
                    message = when {
                        lookup.source == NoraReleaseFeed.Source.MIRROR && remote != null ->
                            "نسخه جدید از فهرست رسمی پشتیبان آماده دانلود است."
                        lookup.source == NoraReleaseFeed.Source.MIRROR ->
                            "نسخهٔ جدیدتری در فهرست رسمی پشتیبان یافت نشد؛ بررسی مستقیم GitHub ناموفق بود."
                        remote != null -> "نسخه جدید برای دانلود آماده است."
                        else -> "نسخهٔ جدیدتری در کانال انتخاب‌شده موجود نیست."
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == generation) data.value = NoraUpdateState(betaEnabled = selected,
                    message = "بررسی ناموفق: " + (e.message ?: "خطا").take(95))
            }
        }
    }

    fun download() {
        val release = candidate ?: return
        if (data.value.busy || data.value.installPending || data.value.confirmationReady ||
            data.value.installPresented || !allowed(release, data.value.betaEnabled)) return
        val attempt = generation
        data.value = data.value.copy(busy = true, progress = 0, message = "در حال دانلود درون برنامه...")
        operation = scope.launch {
            var file: File? = null
            try {
                val directory = File(context.cacheDir, "updates").apply { mkdirs() }
                val temporary = File.createTempFile("update-", ".apk", directory)
                file = temporary
                withContext(Dispatchers.IO) {
                    downloadAndVerify(release, temporary) { progress ->
                        withContext(Dispatchers.Main.immediate) {
                            if (generation == attempt) data.value = data.value.copy(progress = progress)
                        }
                    }
                }
                if (generation != attempt || !allowed(release, data.value.betaEnabled)) return@launch
                downloaded = temporary
                file = null // Ownership is transferred only after the current-channel check.
                data.value = data.value.copy(busy = false, downloaded = true, progress = 100,
                    message = "APK و امضای آن تأیید شد. آماده نصب.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == generation) data.value = data.value.copy(busy = false, downloaded = false,
                    message = "دانلود یا اعتبارسنجی ناموفق: " + (e.message ?: "خطا").take(85))
            } finally {
                file?.delete()
            }
        }
    }

    fun install() {
        val file = downloaded?.takeIf { it.isFile } ?: return
        val release = candidate ?: return
        if (data.value.busy || data.value.installPending || data.value.confirmationReady ||
            data.value.installPresented || !allowed(release, data.value.betaEnabled)) return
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

        // The channel cannot change while this explicit hand-off to Android is staged.
        data.value = data.value.copy(busy = true, installing = true, message = "در حال آماده‌سازی نصب امن...")
        operation = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    // Revalidate at the time of installation, not only after
                    // download. The APK is in application-private storage.
                    require(file.length() == release.size) { "حجم APK تغییر کرده است." }
                    val md = MessageDigest.getInstance("SHA-256")
                    file.inputStream().use { input ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            md.update(buffer, 0, count)
                        }
                    }
                    val hash = md.digest().joinToString("") { "%02x".format(it) }
                    require(hash == release.sha) { "فایل نصب تغییر کرده است." }
                    verifyPackage(file, release)
                    currentCoroutineContext().ensureActive()
                    stageInstall(file, release.tag.prerelease)
                }
                // The receiver/UI state owns the next message and may already have arrived.
                data.value = data.value.copy(busy = false, installing = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                data.value = data.value.copy(
                    busy = false, installing = false, downloaded = file.isFile,
                    message = "آماده‌سازی درخواست نصب انجام نشد. دوباره تلاش کنید."
                )
            }
        }
    }

    /**
     * Stream the verified APK into Android's PackageInstaller, instead of
     * passing MIUI a FileProvider content URI via ACTION_VIEW. This avoids
     * OEM "There was a problem parsing the package" URI hand-off failures.
     */
    private suspend fun stageInstall(file: File, beta: Boolean) {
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
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            target.write(buffer, 0, count)
                        }
                        session.fsync(target)
                    }
                }
                currentCoroutineContext().ensureActive()
                val callback = NoraInstallBridge.begin(context, sessionId, beta)
                // Android fills in status and its confirmation Intent. A broadcast
                // delivers the result without requesting a background Activity launch.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                        PendingIntent.FLAG_MUTABLE else 0
                val sender = PendingIntent.getBroadcast(context, sessionId, callback, flags).intentSender
                currentCoroutineContext().ensureActive()
                session.commit(sender)
                committed = true
            }
        } finally {
            if (!committed) {
                NoraInstallBridge.abortedBeforeCommit(context, sessionId)
                runCatching { installer.abandonSession(sessionId) }
            }
        }
    }

    private fun fetchRelease(installed: String, betaEnabled: Boolean): ReleaseLookup {
        val feed = NoraReleaseFeed.fetch(
            { readLimited("https://api.github.com/repos/hazhanhasani/noraproxy/releases?per_page=30", 2_097_152) },
            { NoraReleaseFeed.readOfficialMirror() },
        )
        val payload = feed.bytes.toString(Charsets.UTF_8)
        val releases = when (feed.source) {
            NoraReleaseFeed.Source.API -> JSONArray(payload)
            NoraReleaseFeed.Source.MIRROR -> JSONArray(NoraReleaseFeed.parseMirror(feed.bytes))
        }
        val entries = (0 until releases.length()).mapNotNull { i ->
            val entry = releases.optJSONObject(i) ?: return@mapNotNull null
            val draft = entry.opt("draft") as? Boolean ?: return@mapNotNull null
            val prerelease = entry.opt("prerelease") as? Boolean ?: return@mapNotNull null
            NoraReleasePolicy.ReleaseTag(entry.optString("tag_name"), prerelease, draft) to entry
        }.toMap()
        val choices = NoraReleasePolicy.updateTags(entries.keys.toList(), installed, betaEnabled)
        if (choices.isEmpty()) return ReleaseLookup(null, feed.source)
        val installedAbis = nativeAbis(context.applicationInfo.sourceDir)
        for (choice in choices) {
            val release = candidateAsset(entries.getValue(choice), choice, installedAbis)
            if (release != null) return ReleaseLookup(release, feed.source)
        }
        error("بستهٔ هم‌نوع با نصب فعلی و دارای اطلاعات اعتبارسنجی پیدا نشد.")
    }

    private fun nativeAbis(path: String): Set<String> = ZipFile(path).use { apk ->
        apk.entries().asSequence().filterNot { it.isDirectory }
            .mapNotNull { entry ->
                val segments = entry.name.split('/')
                segments.getOrNull(1)?.takeIf {
                    segments.size == 3 && segments[0] == "lib" && segments[2].endsWith(".so")
                }
            }.toSet()
    }

    private fun candidateAsset(response: JSONObject, choice: NoraReleasePolicy.ReleaseTag,
                               installedAbis: Set<String>): Release? {
        val version = choice.tag.removePrefix("v")
        val assets = response.optJSONArray("assets") ?: return null
        val tag = choice.tag
        val prefix = "https://github.com/hazhanhasani/noraproxy/releases/download/$tag/"
        val uploaded = (0 until assets.length()).map { assets.getJSONObject(it) }.filter {
            it.optString("state") == "uploaded" &&
                it.optString("browser_download_url") == prefix + it.optString("name")
        }.associateBy { it.getString("name") }
        val digest = Regex("[a-f0-9]{64}")
        val name = NoraReleasePolicy.updatePackageName(version, installedAbis) ?: return null
        val asset = uploaded[name] ?: return null
        val size = asset.optLong("size")
        if (size !in 1_000_000L..MAX_APK) return null
        val apiDigest = asset.optString("digest").removePrefix("sha256:").lowercase()
        val sha = if (apiDigest.matches(digest)) apiDigest else {
            val checksum = uploaded[name + ".sha256"] ?: return null
            val manifest = readLimited(checksum.getString("browser_download_url"), 4096)
                .toString(Charsets.UTF_8).trim().split(Regex("\\s+"))
            if (manifest.size != 2 || manifest[1].removePrefix("*") != name) return null
            manifest[0].lowercase()
        }
        if (!sha.matches(digest)) return null
        val url = asset.getString("browser_download_url")
        validateUrl(url)
        val notes = response.optString("body").lineSequence()
            .filter(TunnelKind.Companion::showReleaseLine).joinToString("\n").trim()
        return Release(choice, notes, url, sha, size, installedAbis)
    }

    private suspend fun downloadAndVerify(release: Release, file: File, progress: suspend (Int) -> Unit) {
        val conn = open(release.url)
        try {
            require(conn.responseCode == 200) { "خطای شبکه" }
            val length = conn.contentLengthLong
            require(length < 0 || length == release.size) { "حجم APK با اطلاعات به‌روزرسانی یکسان نیست." }
            val hash = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var shown = 0
            conn.inputStream.use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n == -1) break
                        total += n
                        require(total <= release.size) { "دانلود بیش از حد بزرگ است." }
                        hash.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        val percent = (total * 100 / release.size).toInt().coerceIn(0, 99)
                        if (percent > shown) {
                            progress(percent)
                            shown = percent
                        }
                    }
                    output.fd.sync()
                }
            }
            require(total == release.size) { "دانلود ناقص است." }
            val actual = hash.digest().joinToString("") { "%02x".format(it) }
            require(actual == release.sha) { "هش فایل یکسان نیست." }
            verifyPackage(file, release)
        } finally { conn.disconnect() }
    }

    private fun verifyPackage(file: File, release: Release) {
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
        require(nativeAbis(file.absolutePath) == release.abis &&
            nativeAbis(own.applicationInfo?.sourceDir ?: error("بستهٔ فعلی شناسایی نشد.")) == release.abis) {
            "نوع بسته یا معماری نسخهٔ جدید با نصب فعلی یکسان نیست."
        }
        require(apk.versionName == release.version) { "شمارهٔ نسخهٔ APK با نسخهٔ انتخاب‌شده یکسان نیست." }
        @Suppress("DEPRECATION")
        val oldCode = if (Build.VERSION.SDK_INT >= 28) own.longVersionCode else own.versionCode.toLong()
        @Suppress("DEPRECATION")
        val newCode = if (Build.VERSION.SDK_INT >= 28) apk.longVersionCode else apk.versionCode.toLong()
        require(newCode > oldCode) { "نسخه جدیدتر نیست." }
        @Suppress("DEPRECATION")
        fun certs(pkg: android.content.pm.PackageInfo): Set<String> {
            val list = if (Build.VERSION.SDK_INT >= 28)
                pkg.signingInfo?.apkContentsSigners else pkg.signatures
            return requireNotNull(list).also { require(it.isNotEmpty()) { "امضای APK پیدا نشد." } }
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
            if (conn.responseCode != 200) throw NoraReleaseHttpException(conn.responseCode)
            return NoraReleaseFeed.readBoundedBody(conn, limit)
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
