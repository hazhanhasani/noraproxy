package com.v2ray.ang.ui.main

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.v2ray.ang.R

private val night = Color(0xFF031C29)
private val aurora = Color(0xFF35E7DA)
private val mist = Color(0xFFC0D6E4)

/** An explicitly opened editorial surface: no subscription, ping, tracking or background network work. */
@Composable
internal fun NoraCommunityInvite(onDismiss: () -> Unit) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.let {
                val controller = WindowCompat.getInsetsController(it, it.decorView)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
            onDispose { }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            BoxWithConstraints(Modifier.fillMaxSize().background(night).windowInsetsPadding(WindowInsets.safeDrawing),
                contentAlignment = Alignment.TopCenter) {
                val heroHeight = (maxHeight * .51f).coerceIn(220.dp, 520.dp)
                Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(heroHeight).clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))) {
                        // One finite entry transition; Compose honours the OS motion duration scale.
                        val zoom = remember { Animatable(1.045f) }
                        LaunchedEffect(zoom) { zoom.animateTo(1f, tween(1250)) }
                        Image(painterResource(R.drawable.nora_community_aurora), contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = zoom.value; scaleY = zoom.value
                            })
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                            night.copy(alpha = .38f), Color.Transparent, Color.Transparent, night))))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Image(painterResource(R.drawable.nora_brand), null,
                                    Modifier.size(43.dp).clip(RoundedCornerShape(12.dp)))
                                Spacer(Modifier.width(10.dp))
                                Text("NoraProxy", color = Color.White, style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)
                                    .clip(CircleShape).background(night.copy(alpha = .6f))
                                    .border(1.dp, mist.copy(alpha = .35f), CircleShape)
                                    .semantics { contentDescription = "بستن دعوت کانال" }) {
                                    Canvas(Modifier.size(18.dp)) {
                                        drawLine(Color.White, Offset.Zero, Offset(size.width, size.height),
                                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                        drawLine(Color.White, Offset(size.width, 0f), Offset(0f, size.height),
                                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                    }
                                }
                            }
                        }
                    }
                    val curve = RoundedCornerShape(topStart = 18.dp, topEnd = 64.dp)
                    Column(Modifier.fillMaxWidth().clip(curve).background(Brush.verticalGradient(listOf(
                        Color(0xFF0B303B), night))).padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("@noraproxy", Modifier.clip(CircleShape).border(1.dp, aurora.copy(alpha = .75f), CircleShape)
                            .background(night.copy(alpha = .58f)).padding(horizontal = 20.dp, vertical = 7.dp),
                            color = Color.White, style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr))
                        Text("با نورا همراه بمانید", color = Color.White, textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                        Text("از نسخه‌های تازه، آموزش‌ها و خبرهای مهم باخبر شوید.", color = mist,
                            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = {
                            val result = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://t.me/noraproxy"))) }
                            if (result.isSuccess) onDismiss()
                            else Toast.makeText(context, "امکان باز کردن کانال وجود ندارد", Toast.LENGTH_SHORT).show()
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            shape = RoundedCornerShape(22.dp), colors = ButtonDefaults.buttonColors(
                                containerColor = aurora, contentColor = night)) {
                            Text("مشاهدهٔ کانال رسمی", fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                        }
                        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = mist)) { Text("فعلاً نه") }
                        Text("عضویت اختیاری است.", color = mist, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
