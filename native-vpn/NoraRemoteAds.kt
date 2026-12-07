package com.v2ray.ang.ui.main

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class NoraPromotion(
    val id: String,
    val title: String,
    val target: String?,
    val bitmap: Bitmap,
    val loadedRevision: String?
)

/**
 * Public, read-only first-party advertising. No third-party SDK, identifier or
 * profile information is sent. Never fetch a URL from manifest content: only a
 * validated filename under the pinned owner/repository's main branch.
 */
internal object NoraPromotionRepository {
    private const val ROOT =
        "https://raw.githubusercontent.com/hazhanhasani/noraproxy/main/assets/ads/"
    private const val CACHE_TTL_MS = 15_000L
    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val IMAGE_CACHE_BYTES = 24 * 1024 * 1024L
    private const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    private val safeName = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,72}\\.(?:webp|png|jpg|jpeg)$",
        RegexOption.IGNORE_CASE)
    private val safeRevision = Regex("^[a-fA-F0-9]{40}$")

    private fun storage(context: Context): File =
        File(context.cacheDir, "nora_promotions").apply { mkdirs() }

    private fun validFile(file: String): Boolean =
        safeName.matches(file) && !file.contains("..") && !file.contains("/")

    private fun validTarget(raw: String): String? = runCatching {
        val uri = Uri.parse(raw)
        raw.takeIf {
            uri.scheme.equals("https", ignoreCase = true) &&
                !uri.host.isNullOrBlank() &&
                uri.encodedUserInfo.isNullOrBlank() &&
                raw.length <= 2048
        }
    }.getOrNull()

    private fun readNetwork(url: String, maxBytes: Int): ByteArray? {
        // DNS failures and offline devices can throw before an HTTP connection exists.
        val connection = try {
            URL(url).openConnection() as? HttpsURLConnection ?: return null
        } catch (_: Exception) {
            return null
        }
        return try {
            connection.connectTimeout = 3500
            connection.readTimeout = 4500
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.setRequestProperty("Accept", "application/json,image/webp,image/png,image/jpeg")
            if (connection.responseCode != 200) return null
            if (connection.contentLengthLong > maxBytes) return null
            connection.inputStream.use { stream ->
                val buffer = ByteArray(8192)
                val result = ByteArrayOutputStream()
                while (true) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    if (result.size() + read > maxBytes) return null
                    result.write(buffer, 0, read)
                }
                result.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun decodeScaled(bytes: ByteArray): Bitmap? {
        if (bytes.size > MAX_IMAGE_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        }.isFailure) return null
        if (bounds.outWidth !in 64..4096 || bounds.outHeight !in 24..2048) return null
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 440) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()
    }

    enum class Kind { FEATURE, SPONSORED }

    data class Descriptor(
        val id: String,
        val file: String?,
        val title: String,
        val subtitle: String?,
        val target: String?,
        val revision: String?,
        val kind: Kind,
        val advertiser: String?,
        val symbol: String?
    )

    data class Catalog(
        val items: List<Descriptor> = emptyList(),
        val rotationSeconds: Int = 8
    )

    private fun parseKind(value: String): Kind =
        if (value.equals("sponsored", ignoreCase = true)) Kind.SPONSORED else Kind.FEATURE

    private fun parseCatalog(json: String): Catalog {
        val doc = JSONObject(json)
        require(doc.optInt("version", 0) == 1) { "Unsupported promotion catalog" }
        val interval = doc.optInt("rotationSeconds", 8).coerceIn(3, 30)
        if (!doc.optBoolean("enabled", true)) return Catalog(rotationSeconds = interval)

        val banners: JSONArray = doc.getJSONArray("banners")
        val imageItems = (0 until banners.length()).asSequence().mapNotNull { i ->
            val item = banners.optJSONObject(i) ?: return@mapNotNull null
            if (!item.optBoolean("enabled", true)) return@mapNotNull null
            val file = item.optString("file").trim()
            if (!validFile(file)) return@mapNotNull null
            val id = item.optString("id", file).take(70).ifBlank { file }
            val title = item.optString("title", "تبلیغات").take(80).ifBlank { "تبلیغات" }
            val kind = parseKind(item.optString("kind", "feature"))
            val target = validTarget(item.optString("target", ""))
            val advertiser = item.optString("advertiser").trim()
                .takeIf { it.isNotBlank() }?.take(50)
            // Commercial placements must identify the advertiser and have a safe HTTPS destination.
            if (kind == Kind.SPONSORED && (advertiser == null || target == null)) {
                return@mapNotNull null
            }
            val revision = item.optString("sha").takeIf { safeRevision.matches(it) }
            Descriptor(id, file, title, null, target, revision, kind, advertiser, null)
        }.distinctBy { it.id }.toList()

        val nativeJson = doc.optJSONArray("nativePromos") ?: JSONArray()
        val nativeItems = (0 until nativeJson.length()).asSequence().mapNotNull { i ->
            val item = nativeJson.optJSONObject(i) ?: return@mapNotNull null
            if (!item.optBoolean("enabled", true)) return@mapNotNull null
            if (parseKind(item.optString("kind", "feature")) != Kind.FEATURE) return@mapNotNull null
            val id = item.optString("id").trim().take(70)
            val title = item.optString("title").trim().take(80)
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            val subtitle = item.optString("subtitle").trim().take(100).ifBlank { null }
            val symbol = item.optString("symbol", "✦").trim().take(3).ifBlank { "✦" }
            val target = validTarget(item.optString("target", ""))
            Descriptor(id, null, title, subtitle, target, null, Kind.FEATURE, null, symbol)
        }.distinctBy { it.id }.toList()

        val features = (imageItems.filter { it.kind == Kind.FEATURE } + nativeItems)
            .distinctBy { it.id }
        val sponsors = imageItems.filter { it.kind == Kind.SPONSORED }
        // Keep the home strip useful: two Nora feature cards for each commercial placement.
        val mixed = mutableListOf<Descriptor>()
        var featureIndex = 0
        var sponsorIndex = 0
        while (featureIndex < features.size || sponsorIndex < sponsors.size) {
            repeat(2) {
                if (featureIndex < features.size) mixed += features[featureIndex++]
            }
            if (sponsorIndex < sponsors.size) mixed += sponsors[sponsorIndex++]
        }
        return Catalog(mixed, interval)
    }

    private fun discardImage(file: File) {
        runCatching { file.delete() }
        runCatching { File(file.parentFile, file.name + ".revision").delete() }
    }

    private fun enforceDiskBudget(cache: File, keep: File) {
        val images = cache.listFiles()?.filter { it.isFile && validFile(it.name) }.orEmpty()
        var bytes = images.sumOf { it.length() }
        if (bytes <= IMAGE_CACHE_BYTES) return
        for (file in images.sortedBy { it.lastModified() }) {
            if (file == keep) continue
            val size = file.length()
            discardImage(file)
            if (!file.exists()) bytes -= size
            if (bytes <= IMAGE_CACHE_BYTES) break
        }
    }

    /** Only the requested banner is downloaded and decoded, never an entire catalog. */
    fun loadOne(context: Context, item: Descriptor): NoraPromotion? {
        val fileName = item.file ?: return null
        val cache = storage(context)
        val local = File(cache, fileName)
        val revisionFile = File(cache, fileName + ".revision")
        val cachedRevision = runCatching { revisionFile.readText() }.getOrNull()
        val revisionChanged = item.revision != null && item.revision != cachedRevision
        fun cachedBitmap(): Bitmap? = runCatching {
            if (local.isFile && local.length() in 1L..MAX_IMAGE_BYTES.toLong())
                decodeScaled(local.readBytes()) else null
        }.getOrNull()

        var bitmap = if (revisionChanged) null else cachedBitmap()
        if (bitmap == null) {
            val url = ROOT + fileName + (item.revision?.let { "?v=" + it } ?: "")
            val bytes = readNetwork(url, MAX_IMAGE_BYTES)
            if (bytes != null) {
                val replacement = decodeScaled(bytes)
                if (replacement != null) {
                    runCatching {
                        local.writeBytes(bytes)
                        if (item.revision != null) revisionFile.writeText(item.revision)
                        else revisionFile.delete()
                        enforceDiskBudget(cache, local)
                    }
                    return NoraPromotion(item.id, item.title, item.target, replacement, item.revision)
                }
            }
            if (revisionChanged) bitmap = cachedBitmap()
        }
        runCatching { local.setLastModified(System.currentTimeMillis()) }
        val loadedRevision = runCatching { revisionFile.readText() }.getOrNull()
        return bitmap?.let { NoraPromotion(item.id, item.title, item.target, it, loadedRevision) }
    }

    fun cachedCatalog(context: Context): Catalog = runCatching {
        val manifest = File(storage(context), "manifest.json")
        if (manifest.isFile && manifest.length() in 1L..MAX_MANIFEST_BYTES.toLong())
            parseCatalog(manifest.readText(Charsets.UTF_8)) else Catalog()
    }.getOrDefault(Catalog())

    /** Poll metadata only. Images are fetched by the visible rotation. */
    fun refreshCatalog(context: Context, fallback: Catalog): Catalog {
        val prefs = context.getSharedPreferences("nora_ads", Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong("last_check", 0L)
        val now = SystemClock.elapsedRealtime()
        if (lastCheck in 1..now && now - lastCheck < CACHE_TTL_MS) return fallback
        val manifestUrl = ROOT + "manifest.json?refresh=" + (System.currentTimeMillis() / CACHE_TTL_MS)
        val bytes = readNetwork(manifestUrl, MAX_MANIFEST_BYTES) ?: return fallback
        val json = bytes.toString(Charsets.UTF_8)
        val catalog = runCatching { parseCatalog(json) }.getOrElse { return fallback }
        val dir = storage(context)
        val activeFiles = catalog.items.mapNotNull { it.file }.toHashSet()
        dir.listFiles()?.filter {
            it.isFile && validFile(it.name) && it.name !in activeFiles
        }?.forEach(::discardImage)
        runCatching { File(dir, "manifest.json").writeText(json, Charsets.UTF_8) }
        prefs.edit().putLong("last_check", now).apply()
        return catalog
    }
}

@Composable
internal fun NoraPromotionsStrip(modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    var foreground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var catalog by remember(context) { mutableStateOf(NoraPromotionRepository.Catalog()) }
    var shown by remember(context) {
        mutableStateOf<Pair<NoraPromotionRepository.Descriptor, NoraPromotion?>?>(null)
    }
    var page by remember { mutableIntStateOf(0) }
    LaunchedEffect(context, foreground) {
        if (!foreground) return@LaunchedEffect
        if (catalog.items.isEmpty()) {
            catalog = withContext(Dispatchers.IO) { NoraPromotionRepository.cachedCatalog(context) }
        }
        while (true) {
            val updated = withContext(Dispatchers.IO) {
                NoraPromotionRepository.refreshCatalog(context, catalog)
            }
            if (updated != catalog) catalog = updated
            delay(15_000L)
        }
    }
    LaunchedEffect(context, foreground, catalog) {
        if (!foreground) return@LaunchedEffect
        val items = catalog.items
        val rotationSeconds = catalog.rotationSeconds
        var next = items.indexOfFirst { it.id == shown?.first?.id }
        if (next < 0) {
            shown = null
            page = 0
            next = 0
        }
        var failures = 0
        while (items.isNotEmpty()) {
            val item = items[next]
            val previous = shown
            val loaded = if (item.file == null) {
                null
            } else {
                previous?.takeIf {
                    it.first.id == item.id && it.second?.loadedRevision == item.revision
                }?.second ?: withContext(Dispatchers.IO) {
                    NoraPromotionRepository.loadOne(context, item)
                }
            }
            if (item.file == null || loaded != null) {
                shown = item to loaded
                page = next
                failures = 0
                delay(rotationSeconds * 1000L)
            } else {
                // A missing image shouldn't leave the previous slide blank or hammer the network.
                failures = (failures + 1).coerceAtMost(5)
                delay(failures * 1000L)
            }
            next = (next + 1) % items.size
        }
    }
    val selected = shown?.takeIf { current -> catalog.items.any { it.id == current.first.id } }
    val banners = catalog.items
    val radius = RoundedCornerShape(18.dp)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(3.75f)
                .clip(radius)
                .background(Color(0xFF151B2C))
                .border(1.dp, Color(0xFF282E40), radius)
                .clickable(enabled = selected?.first?.target != null) {
                    selected?.first?.target?.let { destination ->
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(destination)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    addCategory(Intent.CATEGORY_BROWSABLE)
                                }
                            )
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (selected != null) {
                val image = selected.second
                if (image != null) {
                    Image(bitmap = remember(image.bitmap) { image.bitmap.asImageBitmap() },
                        contentDescription = selected.first.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize())
                } else {
                    NoraNativePromotionCard(selected.first)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("✦", fontSize = 22.sp, color = Color(0xFF6F90FF))
                    Column {
                        Text("اطلاع‌رسانی و پیشنهادها", fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, color = Color(0xFFF5F6FA))
                        Text("در این بخش پیشنهادهای جدید نمایش داده می‌شوند",
                            fontSize = 10.sp, color = Color(0xFF9498AB),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (selected != null) {
                val disclosure = if (selected.first.kind == NoraPromotionRepository.Kind.SPONSORED) {
                    "تبلیغ • " + (selected.first.advertiser ?: "حامی")
                } else {
                    "ویژه نورا"
                }
                Text(disclosure, color = Color.White.copy(alpha = .94f), fontSize = 9.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = .68f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp))
            }
        }
        if (banners.size in 2..8) {
            Row(modifier = Modifier.align(Alignment.CenterHorizontally),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(banners.size) { index ->
                    Box(Modifier.size(5.dp).clip(CircleShape).background(
                        if (index == page) Color(0xFF6F90FF) else Color(0xFF424655)))
                }
            }
        } else if (banners.size > 8 && selected != null) {
            Text(
                "${page + 1} / ${banners.size}",
                modifier = Modifier.align(Alignment.CenterHorizontally),
                color = Color(0xFF9498AB),
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun NoraNativePromotionCard(item: NoraPromotionRepository.Descriptor) {
    val accent = when {
        item.id.contains("quick", ignoreCase = true) -> Color(0xFF63D6C6)
        item.id.contains("smart", ignoreCase = true) -> Color(0xFF83A7FF)
        item.id.contains("widget", ignoreCase = true) -> Color(0xFFFFC56D)
        else -> Color(0xFFB6A1FF)
    }
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF17223A), Color(0xFF101725))))
    ) {
        Box(
            modifier = Modifier.align(Alignment.CenterStart).size(136.dp)
                .clip(CircleShape).background(accent.copy(alpha = .10f))
        )
        Box(
            modifier = Modifier.align(Alignment.TopEnd).size(76.dp)
                .clip(CircleShape).background(Color(0xFF6F90FF).copy(alpha = .08f))
        )
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("NORA  •  امکانات برنامه", color = accent,
                    fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                Text(item.title, color = Color(0xFFF5F6FA),
                    fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End)
                item.subtitle?.let {
                    Text(it, color = Color(0xFFB7C0D4),
                        fontSize = 10.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
                }
            }
            Box(
                modifier = Modifier.size(58.dp).clip(CircleShape)
                    .background(accent.copy(alpha = .15f))
                    .border(1.dp, accent.copy(alpha = .48f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(item.symbol ?: "✦", color = accent,
                    fontSize = 27.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
