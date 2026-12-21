package com.v2ray.ang.ui.main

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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
    Spacer(modifier.drawWithCache {
        val unit = size.minDimension / 140f
        val radius = 49f * unit
        val center = Offset(size.width / 2, size.height / 2)
        val grid = Stroke(width = .75f * unit)
        fun p(x: Int, y: Int) = center + Offset(x * unit, y * unit)
        val atmosphere = Brush.radialGradient(listOf(
            accent.copy(alpha = .38f), palette.halo.copy(alpha = .16f), Color.Transparent
        ), center, 74f * unit)
        val sea = Brush.radialGradient(listOf(
            accent.copy(alpha = .60f), palette.globe, Color(0xFF0B204D)
        ), p(-34, -35), 86f * unit)
        val band = Path().apply {
            moveTo(p(-48, -9).x, p(-48, -9).y)
            cubicTo(p(-85, 32).x, p(-85, 32).y, p(-43, 69).x, p(-43, 69).y, center.x, p(0, 29).y)
            cubicTo(p(46, -3).x, p(46, -3).y, p(85, -66).x, p(85, -66).y, p(34, -35).x, p(34, -35).y)
        }
        val nodes = listOf(p(-38, 6), p(-5, -24), p(23, 12), p(-8, 36), p(41, -16))
        val links = Path().apply {
            moveTo(nodes[0].x, nodes[0].y)
            quadraticTo(p(-30, -22).x, p(-30, -22).y, nodes[1].x, nodes[1].y)
            quadraticTo(p(15, -20).x, p(15, -20).y, nodes[2].x, nodes[2].y)
            quadraticTo(p(16, 31).x, p(16, 31).y, nodes[3].x, nodes[3].y)
            moveTo(nodes[0].x, nodes[0].y)
            quadraticTo(p(-9, 17).x, p(-9, 17).y, nodes[2].x, nodes[2].y)
            quadraticTo(p(39, 2).x, p(39, 2).y, nodes[4].x, nodes[4].y)
        }
        // Scatter a bounded, cached decorative pattern (abstract, not route markers).
        val motif = Path().apply {
            if (palette.isNight) {
                listOf(p(-61, -31), p(-42, -57), p(17, -60), p(61, -24), p(59, 29)).forEach { pt ->
                    moveTo(pt.x - unit, pt.y)
                    lineTo(pt.x + unit, pt.y)
                    moveTo(pt.x, pt.y - unit)
                    lineTo(pt.x, pt.y + unit)
                }
            }
            listOf(p(-60, -13), p(-54, 37), p(47, -50), p(64, 8)).forEach { pt ->
                val x = pt.x
                val y = pt.y
                when (palette.motif) {
                    NoraThemeMotif.PETALS, NoraThemeMotif.SEEDS -> {
                        moveTo(x - 3 * unit, y)
                        quadraticTo(x, y - 5 * unit, x + 4 * unit, y - 2 * unit)
                        quadraticTo(x + 2 * unit, y + 3 * unit, x - 3 * unit, y)
                    }
                    NoraThemeMotif.LEAVES -> {
                        moveTo(x - 3 * unit, y + 3 * unit)
                        quadraticTo(x - 4 * unit, y - 3 * unit, x + 4 * unit, y - 4 * unit)
                        quadraticTo(x + 3 * unit, y + 3 * unit, x - 3 * unit, y + 3 * unit)
                    }
                    NoraThemeMotif.SNOW, NoraThemeMotif.STARS, NoraThemeMotif.SUN -> {
                        moveTo(x - 3 * unit, y)
                        lineTo(x + 3 * unit, y)
                        moveTo(x, y - 3 * unit)
                        lineTo(x, y + 3 * unit)
                        if (palette.motif == NoraThemeMotif.SNOW) {
                            moveTo(x - 2 * unit, y - 2 * unit)
                            lineTo(x + 2 * unit, y + 2 * unit)
                            moveTo(x + 2 * unit, y - 2 * unit)
                            lineTo(x - 2 * unit, y + 2 * unit)
                        }
                    }
                }
            }
        }
        // An approximate lit disc only; no moonrise/astronomical label. The normalized
        // lunar silhouette is cached with the other shapes and does not start frame loops.
        val moonCenter = p(-58, -54)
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
            drawPath(motif, palette.halo.copy(alpha = .56f), style = Stroke(unit * .85f))
            drawCircle(accent.copy(alpha = .16f), 63f * unit, center, style = grid)
            drawCircle(sea, radius, center)
            rotate(-18f, center) {
                val line = accent.copy(alpha = .36f)
                for (i in 1..3) {
                    val half = radius * kotlin.math.sin(i * Math.PI / 8).toFloat()
                    drawOval(line, center - Offset(half, radius), Size(half * 2, radius * 2), style = grid)
                }
                drawLine(line, p(0, -49), p(0, 49), unit * .8f)
                for (i in -3..3) {
                    val y = i * 13f * unit
                    val half = kotlin.math.sqrt(radius * radius - y * y)
                    drawLine(line, center + Offset(-half, y), center + Offset(half, y), unit * .75f)
                }
            }
            drawCircle(accent.copy(alpha = .85f), radius, center, style = Stroke(unit))
            drawPath(band, accent.copy(alpha = .70f), style = Stroke(unit * 1.3f))
            drawPath(links, Color.White.copy(alpha = .82f), style = Stroke(unit * 1.3f))
            nodes.forEachIndexed { index, pt ->
                drawCircle(accent.copy(alpha = .26f), unit * 7.5f, pt)
                drawCircle(accent, unit * 4f, pt)
                drawCircle(Color.White, unit * if (index == 2) 3.2f else 2f, pt)
            }
            val progress = signal.value
            if (progress in 0f..0.999f) {
                val angle = (progress * 300 - 140) * Math.PI / 180
                val point = center + Offset(kotlin.math.cos(angle).toFloat(),
                    kotlin.math.sin(angle).toFloat()) * (63 * unit)
                drawCircle(accent.copy(alpha = .24f), unit * 7f, point)
                drawCircle(Color.White, unit * 2.4f, point)
                drawCircle(accent.copy(alpha = .85f * (1f - progress)),
                    (8f + 36f * progress) * unit, nodes[2], style = Stroke(unit * 1.4f))
            }
            drawCircle(Color.White, unit * 2f, p(-51, -37))
            drawCircle(accent, unit * 2f, p(49, 40))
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
