package com.v2ray.ang.ui.main

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.ThemeManager

// Static weights also work on API 24/25. No font provider or runtime download.
private val noraFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold)
)

private fun font(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = noraFamily, fontSize = size.sp, lineHeight = line.sp,
        fontWeight = weight, letterSpacing = 0.sp)

internal val noraTypography = Typography(
    displayLarge = font(48, 62, FontWeight.Bold), displayMedium = font(42, 54, FontWeight.Bold),
    displaySmall = font(36, 48, FontWeight.Bold), headlineLarge = font(30, 42, FontWeight.Bold),
    headlineMedium = font(26, 36, FontWeight.Bold), headlineSmall = font(22, 32, FontWeight.Bold),
    titleLarge = font(20, 30, FontWeight.Bold), titleMedium = font(16, 25, FontWeight.Bold),
    titleSmall = font(14, 22, FontWeight.Medium), bodyLarge = font(15, 23),
    bodyMedium = font(14, 22), bodySmall = font(12, 19),
    labelLarge = font(14, 22, FontWeight.Medium), labelMedium = font(12, 19, FontWeight.Medium),
    labelSmall = font(11, 17, FontWeight.Medium)
)

/** Decorative network illustration. Nodes are abstract and never stand in for a measured route. */
@Composable
internal fun NoraOrbit(
    accent: Color,
    modifier: Modifier,
    phase: NoraConnectionPhase,
    palette: NoraAmbientPalette,
    animate: Boolean,
    moon: NoraThemeMoonGlyph?
) {
    // A short connection pulse only when visible; Compose honors system motion scale.
    val signal = remember { Animatable(1f) }
    LaunchedEffect(phase, animate) {
        if (animate) {
            signal.snapTo(0f)
            signal.animateTo(1f, tween(if (phase.isBusy) 1200 else 880))
        } else {
            signal.snapTo(1f)
        }
    }
    val globe = ImageBitmap.imageResource(R.drawable.nora_globe)
    val context = LocalContext.current.applicationContext
    var onScreen by remember { mutableStateOf(false) }
    var heroPixels by remember { mutableIntStateOf(0) }
    val manager = remember(context) { context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager }
    // Leave low-RAM phones on the compact atlas; high-DPI phones get a
    // 240-pixel projection, not a 4K bitmap decoded into a tiny card.
    val highDetail = heroPixels >= 180 && !manager.isLowRamDevice && manager.memoryClass >= 256
    val rotationEnabled = animate && onScreen
    val atlas by produceState<List<ImageBitmap>?>(null, rotationEnabled, highDetail, context) {
        value = null
        if (rotationEnabled) {
            value = withContext(Dispatchers.IO) {
                fun load(id: Int, width: Int, height: Int): ImageBitmap? =
                    runCatching {
                        BitmapFactory.decodeResource(context.resources, id,
                            BitmapFactory.Options().apply { inScaled = false })
                            ?.takeIf { it.width == width && it.height == height }?.asImageBitmap()
                    }.getOrNull()
                val hd = if (highDetail) listOfNotNull(
                    load(R.drawable.nora_globe_hd_0,1920,1920),
                    load(R.drawable.nora_globe_hd_1,1920,1920),
                    load(R.drawable.nora_globe_hd_2,1920,1920)
                ).takeIf { it.size == 3 } else null
                hd ?: load(R.drawable.nora_globe_spin,2016,1872)?.let { listOf(it) }
            }
        }
    }
    val frame = remember { mutableIntStateOf(0) }
    LaunchedEffect(rotationEnabled, atlas) {
        frame.intValue = 0
        if (rotationEnabled && atlas != null) {
            val start = SystemClock.elapsedRealtime()
            while (true) {
                frame.intValue = (((SystemClock.elapsedRealtime() - start) * 15L / 1000L) % 360L).toInt()
                delay(67L)
            }
        }
    }
    Spacer(modifier.onGloballyPositioned {
        onScreen = !it.boundsInWindow().isEmpty
        heroPixels = (minOf(it.size.width,it.size.height)*.7f).roundToInt()
    }.drawWithCache {
        val unit = size.minDimension / 140f
        val radius = 49f * unit
        val center = Offset(size.width / 2, size.height / 2)
        val orbitRadius = 62f * unit
        val orbitTilt = -26.0 * Math.PI / 180
        val tiltCos = kotlin.math.cos(orbitTilt).toFloat()
        val tiltSin = kotlin.math.sin(orbitTilt).toFloat()
        fun p(x: Int, y: Int) = center + Offset(x * unit, y * unit)
        // Inclined circular orbit projected orthographically: the lower half
        // is closer to the camera. The globe itself occludes the farther half.
        fun onOrbit(angle: Float): Offset {
            val radians = angle * Math.PI / 180
            val x = kotlin.math.cos(radians).toFloat()
            val y = kotlin.math.sin(radians).toFloat() * .46f
            return center + Offset(x * tiltCos - y * tiltSin, x * tiltSin + y * tiltCos) * orbitRadius
        }
        fun arc(start: Int) = Path().apply {
            val first = onOrbit(start.toFloat())
            moveTo(first.x, first.y)
            for (step in 1..36) {
                val pt = onOrbit(start + step * 5f)
                lineTo(pt.x, pt.y)
            }
        }
        val frontOrbit = arc(0)
        val backOrbit = arc(180)
        fun isFront(angle: Float) = ((angle % 360f + 360f) % 360f) < 180f
        val atmosphere = Brush.radialGradient(listOf(
            palette.halo.copy(alpha = .14f), accent.copy(alpha = .11f), Color.Transparent
        ), center, 72f * unit)
        val diameter = (radius * 2).roundToInt().coerceAtLeast(1)
        val globeOrigin = IntOffset((center.x-radius).roundToInt(), (center.y-radius).roundToInt())
        val globeClip = Path().apply { addOval(Rect(center.x-radius,center.y-radius,center.x+radius,center.y+radius)) }
        // An approximate lit disc only; no moonrise/astronomical label. The normalized
        // lunar silhouette is cached with the other shapes and does not start frame loops.
        val moonCenter = p(-58, -35)
        val moonRadius = 5 * unit
        val moonFace = moon?.takeIf { palette.isNight && it.illuminationStep > 0 }?.let {
            val x = moonCenter.x
            val y = moonCenter.y
            val limb = moonRadius * if (it.waxing) 1 else -1
            val terminator = limb * (1f - 2f * it.illuminationStep / 24f)
            val h = .55228477f
            Path().apply {
                moveTo(x, y - moonRadius)
                cubicTo(x + h * limb, y - moonRadius, x + limb, y - h * moonRadius, x + limb, y)
                cubicTo(x + limb, y + h * moonRadius, x + h * limb, y + moonRadius, x, y + moonRadius)
                cubicTo(x + h * terminator, y + moonRadius, x + terminator, y + h * moonRadius, x + terminator, y)
                cubicTo(x + terminator, y - h * moonRadius, x + h * terminator, y - moonRadius, x, y - moonRadius)
                close()
            }
        }
        onDrawBehind {
            drawCircle(atmosphere, 74f * unit, center)
            if (palette.isNight && moon != null) {
                drawCircle(Color(0xFF6983AE).copy(alpha = .46f), moonRadius, moonCenter)
                moonFace?.let { drawPath(it, Color(0xFFF9E5BB).copy(alpha = .91f)) }
            }
            // The plane is stable; the light travels *around* it, behind and
            // in front of the sphere. A single tapered trail avoids a mesh.
            val head = 32f - if (rotationEnabled && atlas != null) frame.intValue.toFloat() else 0f
            val progress = signal.value
            val boost = if (progress in 0f..0.999f) .16f * (1f - progress) else 0f
            fun drawComet(front: Boolean) {
                for (j in 12 downTo 1) {
                    val a = head + (j - 1) * 4f
                    val b = head + j * 4f
                    if (isFront((a+b)/2) == front) {
                        val t = (13-j)/12f
                        val opacity = (.07f + .59f*t*t + boost) * (if (front) 1f else .62f)
                        drawLine(accent.copy(alpha = opacity*.22f), onOrbit(a), onOrbit(b), 4.3f*unit)
                        drawLine(accent.copy(alpha = opacity), onOrbit(a), onOrbit(b), (0.65f+.95f*t)*unit)
                    }
                }
                if (isFront(head) == front) {
                    val pt = onOrbit(head)
                    drawCircle(accent.copy(alpha = .14f + boost), 5f*unit, pt)
                    drawCircle(accent.copy(alpha = .72f), 2.4f*unit, pt)
                    drawCircle(Color.White.copy(alpha = .94f), 1.15f*unit, pt)
                }
            }
            drawPath(backOrbit, accent.copy(alpha = .22f), style = Stroke(.72f*unit))
            drawComet(false)
            val rotating = atlas
            if (rotationEnabled && rotating != null) {
                val i = frame.intValue % 180
                // Sequential projections rotate the real map around its polar axis, never the flat UI.
                val hd = rotating.size == 3
                val page = if (hd) rotating[i / 60] else rotating[0]
                val local = if (hd) i % 60 else i
                val cell = if (hd) 240 else 144
                val cols = if (hd) 8 else 14
                clipPath(globeClip) {
                    drawImage(page, srcOffset = IntOffset((local % cols)*cell,(local / cols)*cell),
                        srcSize = IntSize(cell,cell), dstOffset = globeOrigin, dstSize = IntSize(diameter,diameter))
                }
            } else drawImage(globe, dstOffset = globeOrigin, dstSize = IntSize(diameter, diameter))
            drawCircle(palette.globe.copy(alpha = .04f), radius, center)
            // Night adapts the illuminated sphere even with a fixed holiday image
            // and system animations disabled. The sea and coastline remain legible.
            if (palette.isNight) drawCircle(Color(0xFF07152E).copy(alpha = .18f), radius, center)
            drawCircle(accent.copy(alpha = .28f), radius, center, style = Stroke(.55f * unit))
            drawPath(frontOrbit, accent.copy(alpha = .38f), style = Stroke(.80f*unit))
            drawComet(true)
        }
    })
}

@Composable
internal fun NoraIconTile(@DrawableRes icon: Int, tint: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.size(40.dp).clip(shape).background(Brush.linearGradient(
        listOf(tint.copy(alpha = .19f), tint.copy(alpha = .06f))))
        .border(1.dp, tint.copy(alpha = .16f), shape),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(21.dp))
    }
}

@Composable
internal fun NoraActionRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().heightIn(min = 70.dp)
        .clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 13.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        NoraIconTile(icon, tint)
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
            if (subtitle.isNotBlank()) Text(subtitle, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        NoraDirectionMark(colors.onSurfaceVariant, Modifier.size(17.dp))
    }
}

@Composable
internal fun NoraSearch(value: String, hint: String, onChange: (String) -> Unit) {
    val palette = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.take(80)) },
        modifier = Modifier.fillMaxWidth(), placeholder = { Text(hint, fontSize = 13.sp) },
        shape = RoundedCornerShape(18.dp), singleLine = true,
        leadingIcon = { Icon(painterResource(R.drawable.ic_search_24dp), null) },
        trailingIcon = if (value.isEmpty()) null else {
            { TextButton(onClick = { onChange("") }) { Text("پاک کن", fontSize = 12.sp) } }
        },
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = palette.surface, focusedContainerColor = palette.surface,
            unfocusedBorderColor = palette.outlineVariant.copy(alpha = .6f)
        )
    )
}

@Composable
internal fun <T> NoraSegments(options: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().clip(RoundedCornerShape(18.dp))
        .background(colors.surfaceVariant).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEach { option ->
            val active = option == selected
            val background by animateColorAsState(if (active) colors.surface else Color.Transparent,
                label = "segment")
            val ink by animateColorAsState(if (active) colors.primary else colors.onSurfaceVariant,
                label = "segment text")
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(background)
                .selectable(selected = active, role = Role.Tab, onClick = { onSelect(option) })
                .heightIn(min = 48.dp).padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center) {
                Text(title(option), color = ink,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun NoraAppearance() {
    val mode by ThemeManager.themeMode.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("ظاهر برنامه", color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() })
        NoraSegments(listOf("0", "1", "2"), mode,
            { when (it) { "1" -> "روشن"; "2" -> "تاریک"; else -> "دستگاه" } },
            ThemeManager::setThemeMode)
    }
}


// Motion is draw-only. Navigation, taps and state never wait for a transition.
// Compose respects the system animator duration scale (including zero).
@Composable
internal fun Modifier.noraEntrance(destination: Any?): Modifier {
    val progress = remember(destination) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(260)) }
    return graphicsLayer {
        alpha = .35f + .65f * progress.value
        translationY = 12.dp.toPx() * (1f - progress.value)
    }
}

@Composable
internal fun NoraSectionTitle(icon: Int, title: String, tint: Color = MaterialTheme.colorScheme.primary) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        NoraIconTile(icon, tint)
        Text(title, Modifier.weight(1f).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
    }
}
