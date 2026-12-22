package com.v2ray.ang.ui.main

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import kotlinx.coroutines.delay
import kotlin.math.sin

/** Sparse draw-only animation. Phase is read in Canvas, never in the screen's composition. */
@Composable
internal fun NoraThemeParticles(ambient: NoraHomeAmbient, palette: NoraAmbientPalette, modifier: Modifier) {
    val layer = ambient.presentation.layer
    val weather = ambient.weather
    val kind = weather ?: layer.effect.takeUnless { it == "auto" } ?: when (ambient.scene.season) {
        NoraThemeSeason.SPRING -> "petals"
        NoraThemeSeason.AUTUMN -> "leaves"
        NoraThemeSeason.WINTER -> "snow"
        NoraThemeSeason.SUMMER -> if (palette.isNight) "stars" else "sunny"
    }
    val still = layer.effect == "still" || layer.intensity == 0
    var onScreen by remember { mutableStateOf(false) }
    val running = ambient.animate && !still && onScreen && kind !in listOf("sunny","stars","very-hot","very-cold")
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (running) while (true) {
            phase.floatValue = SystemClock.elapsedRealtime().rem(24000L) / 24000f
            delay(65L)
        }
    }
    val count = (when (kind) {
        "light-rain","light-snow" -> 12
        "heavy-rain","heavy-snow","blizzard","storm","thunder" -> 44
        "rain","sleet","snow","dust" -> 26
        else -> 9
    } * (.55f + layer.intensity / 90f)).toInt().coerceIn(3,56)
    Canvas(modifier.onGloballyPositioned { onScreen = !it.boundsInWindow().isEmpty }) {
        if (size.minDimension <= 0f || still) return@Canvas
        val t = phase.floatValue
        val u = size.minDimension / 160f
        val w = size.width
        val h = size.height
        val white = Color(0xFFD9EDFF)
        val sun = Color(0xFFFFCB79)
        val wind = kind == "wind" || kind == "storm" || kind == "blizzard"
        val drops = kind.endsWith("rain") || kind == "thunder" || kind == "sleet" || kind == "storm"
        if (kind == "sunny" && palette.isNight) return@Canvas
        if (kind in listOf("sunny","very-hot","very-cold","partly-cloudy","dust")) {
            val tint = when (kind) {
                "very-cold" -> white
                "very-hot" -> Color(0xFFFF8440)
                else -> sun
            }
            if (!palette.isNight || kind != "partly-cloudy")
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = .25f),Color.Transparent),
                    Offset(w*.17f,h*.18f),h*.65f),h*.65f,Offset(w*.17f,h*.18f))
            if (kind != "partly-cloudy" && kind != "dust") return@Canvas
        }
        if (kind in listOf("partly-cloudy","cloudy","fog","thunder","storm")) {
            repeat(if (kind=="partly-cloudy") 3 else 7) { i ->
                val y = if (kind == "fog") .27f + i*.1f else .08f + (i%3)*.06f
                val x = (.02f + .16f*i + sin((t+i)*6.283f)*.055f)
                drawOval(white.copy(alpha=if (kind=="fog") .05f else .09f),
                    Offset((x-.20f)*w, (y-.12f)*h),Size(w*.41f,h*.23f))
            }
            if (kind == "thunder") {
                val bolt = Path().apply {
                    moveTo(w*.16f,h*.13f); lineTo(w*.12f,h*.31f); lineTo(w*.15f,h*.30f)
                    lineTo(w*.13f,h*.46f); lineTo(w*.20f,h*.24f); lineTo(w*.17f,h*.25f); close()
                }
                drawPath(bolt,sun.copy(.52f))
            }
            if (!drops) return@Canvas
        }
        repeat(count) { i ->
            val depth = .55f + (i%4)*.15f
            val speed = if (drops) 14 else if (wind) 5 else 2
            val dy = (i*.618034f + t*(speed+i%2))%1f
            val dx = (i*.38197f + 1f + sin((t*2+i)*6.283f)*.042f + if (wind) t*3 else 0f)%1f
            val pt = Offset(dx*w,dy*h)
            val a = depth*(if (dx > .49f) .13f else .42f)
            val r = u*depth
            when {
                drops -> drawLine(white.copy(a),pt,pt+Offset(if (wind) 9*r else -2*r,if(kind=="heavy-rain") 14*r else 8*r),1.2f*r)
                kind=="wind" -> drawLine(white.copy(a),pt,pt+Offset(26*r,-5*r),1.15f*r)
                kind=="petals" || kind=="leaves" || kind=="seeds" -> rotate(i*62f+t*360f,pt) {
                    val tint = when(kind) { "petals" -> Color(0xFFFFD6DF); "leaves" -> sun; else -> Color(0xFFFF7184) }
                    drawOval(tint.copy(a),pt-Offset(2*r,4*r),Size(4*r,8*r))
                    drawLine(Color.White.copy(a),pt,pt+Offset(0f,3*r),.6f*r)
                }
                else -> drawCircle((if (kind in listOf("sparks","dust")) sun else white).copy(a),r*1.65f,pt)
            }
        }
    }
}
