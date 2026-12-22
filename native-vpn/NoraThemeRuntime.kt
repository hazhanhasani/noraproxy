package com.v2ray.ang.ui.main

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val coarsePermission = Manifest.permission.ACCESS_COARSE_LOCATION
private const val rationale = "نورا برای هماهنگ کردن ظاهر برنامه با آب‌وهوا و مناسبت‌های منطقهٔ شما، به موقعیت تقریبی دستگاه نیاز دارد."
private const val transfer = "فقط هنگام استفاده، محدودهٔ ۰٫۲۵ درجه‌ای از طریق سرویس نورا در Cloudflare به MET Norway می‌رسد. نام شهر روی دستگاه تشخیص داده می‌شود. نورا تاریخچهٔ مکان نمی‌سازد. رد مجوز روی اتصال اثری ندارد."

@Composable
internal fun NoraThemePermissionCard(visible: Boolean, consent: Int, onDecision: (Int) -> Unit) {
    val context = LocalContext.current.applicationContext
    val launch = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        // The system grant is checked on every read. This state records only
        // the user's explicit choice in Nora's disclosure, not OS permission.
        onDecision(NoraThemeConsent.REQUESTED)
    }
    if (!visible || consent != NoraThemeConsent.INTRO) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("آب‌وهوای محلی", style = MaterialTheme.typography.titleMedium)
            Text(rationale, style = MaterialTheme.typography.bodyMedium)
            Text(transfer, style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = {
                    context.getSharedPreferences("nora-ambient", 0).edit().putBoolean("asked", true).putBoolean("requested", true).apply()
                    onDecision(NoraThemeConsent.DECLINED) // Do not sample while the OS dialog is pending.
                    launch.launch(coarsePermission)
                }) { Text("بررسی مجوز") }
                TextButton(onClick = {
                    context.getSharedPreferences("nora-ambient", 0).edit().putBoolean("asked", true).putBoolean("requested", false).apply()
                    onDecision(NoraThemeConsent.DECLINED)
                }) { Text("بدون موقعیت") }
            }
        }
    }
}

internal fun Context.hasThemePermission() =
    ContextCompat.checkSelfPermission(this, coarsePermission) == PackageManager.PERMISSION_GRANTED

internal class NoraThemeLocationService(private val context: Context) {
    private val map by lazy { NoraBoundaryMap(context.assets.open("nora-theme/areas.gz")) }

    fun available(): Boolean = context.hasThemePermission() &&
        context.getSystemService(LocationManager::class.java)?.let { LocationManagerCompat.isLocationEnabled(it) } == true

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    suspend fun read(): NoraThemeForegroundFix? {
        if (!available()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null
        val loc = withTimeoutOrNull(9000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = androidx.core.os.CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) {
                    if (cont.isActive) cont.resume(it)
                }
            }
        } ?: return null
        if (!available() || !loc.hasAccuracy()) return null
        val at = loc.elapsedRealtimeNanos / 1_000_000L
        val lat = NoraThemeGeography.rounded(loc.latitude)
        val lon = NoraThemeGeography.rounded(loc.longitude)
        val fix = NoraThemeForegroundFix(lat, lon, loc.accuracy.toDouble(), at, map.locate(lat,lon,at))
        return fix.takeIf { NoraThemeGeography.isUsable(it, SystemClock.elapsedRealtime()) }
    }
}

internal class NoraThemeWeather(val effect: String?, val until: Long)
private val themeHttp by lazy {
    OkHttpClient.Builder().callTimeout(9, TimeUnit.SECONDS).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).cookieJar(CookieJar.NO_COOKIES).build()
}
private val syncGate = Mutex()
private var nextManifestCheck = 0L

/** Only public fixed paths or signed digests. Requests use no VPN, diagnostic or user identifiers. */
internal class NoraRemoteThemeManager(private val context: Context) {
    private val config by lazy { context.assets.open("nora-theme/service.txt").bufferedReader().use { it.readLines() } }
    private val validator by lazy {
        val key = KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(Base64.decode(config[2], Base64.DEFAULT))) as ECPublicKey
        NoraThemeManifestValidator(mapOf(config[1] to key))
    }
    private val repository by lazy {
        NoraThemeManifestRepository(validator, NoraAtomicManifestJournal.inAppStorage(context))
    }
    private val folder by lazy { File(context.noBackupFilesDir,"nora-art").apply { mkdirs() } }

    private suspend fun bytes(path: String, cap: Int, cell: String? = null): ByteArray? {
        val builder = Request.Builder().url(config[0] + path).header("Cache-Control", "no-store")
        if (cell != null) builder.post("""{"cell":"$cell"}""".toRequestBody("application/json".toMediaType()))
        return suspendCancellableCoroutine { cont ->
            val call = themeHttp.newCall(builder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resume(null)
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use {
                        val body = it.body ?: return@use null
                        if (it.code != 200 || body.contentLength() > cap) return@use null
                        val stream = body.byteStream()
                        val buf = ByteArray(4096)
                        val out = ByteArrayOutputStream()
                        while (true) {
                            val count = stream.read(buf)
                            if (count < 0) break
                            if (count + out.size() > cap) return@use null
                            out.write(buf,0,count)
                        }
                        out.toByteArray()
                    } }.getOrNull()
                    cont.resume(result)
                }
            })
        }
    }

    suspend fun weather(cell: String): NoraThemeWeather? {
        val raw = bytes("/v1/weather",2048,cell) ?: return null
        val data = JSONObject(String(raw, Charsets.UTF_8))
        val until = data.getLong("validUntilMs")
        val delta = until - System.currentTimeMillis()
        if (data.getInt("schemaVersion") != 1 || data.getString("provider") != "met-no" || delta !in 1..3600000L) return null
        val w = data.getJSONObject("weather")
        fun token(k: String) = w.opt(k) as? String
        return NoraThemeWeather(NoraWeatherPolicy.effect(token("condition"), token("precipitation"),
            token("wind"), token("temperature")), until)
    }

    private fun decode(data: ByteArray, hash: String): ImageBitmap? {
        if (data.size !in 57..262144 || MessageDigest.getInstance("SHA-256").digest(data)
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') } != hash) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data,0,data.size,options)
        if (options.outMimeType != "image/png" || options.outWidth !in 1..1024 || options.outHeight !in 1..1024) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = if (maxOf(options.outWidth,options.outHeight)>512) 2 else 1
        return BitmapFactory.decodeByteArray(data,0,data.size,options)?.asImageBitmap()
    }

    fun image(hash: String): ImageBitmap? {
        val f = File(folder,hash)
        return if (f.length() in 57..262144L) decode(f.readBytes(),hash) else null
    }

    fun cached() = repository.current(System.currentTimeMillis())

    suspend fun refresh(): NoraThemeManifest? = syncGate.withLock {
        val now = SystemClock.elapsedRealtime()
        if (now < nextManifestCheck) return@withLock cached()
        nextManifestCheck = now + 300_000 + kotlin.random.Random.nextLong(60_000)
        val raw = bytes("/v1/themes/manifest.json",66000) ?: return@withLock cached()
        val accepted = cached()
        val target = validator.verify(raw,System.currentTimeMillis()) ?: return@withLock accepted
        if (accepted != null && target.revision < accepted.revision) return@withLock accepted
        val needed = target.rules.mapNotNull { it.asset }.toSet()
        if (needed.size > 4) return@withLock accepted
        val keep = needed + accepted?.rules.orEmpty().mapNotNull { it.asset }
        folder.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        // Fetch all assets in identical order regardless of the locally matched city.
        for (hash in needed) {
            if (image(hash) != null) continue
            val data = bytes("/v1/themes/assets/$hash.png",262144) ?: return@withLock accepted
            if (decode(data,hash) == null) return@withLock accepted
            val temp = File(folder,"pending")
            temp.writeBytes(data)
            if (!temp.renameTo(File(folder,hash))) return@withLock accepted
        }
        repository.accept(raw,System.currentTimeMillis())
        cached()
    }
}
