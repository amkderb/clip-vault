package com.ace.clipvault

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.sin

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

@Suppress("DEPRECATION")
fun hasBiometric(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < 28) return false
    return try {
        val fm = ctx.getSystemService(Context.FINGERPRINT_SERVICE) as? FingerprintManager ?: return false
        fm.isHardwareDetected && fm.hasEnrolledFingerprints()
    } catch (_: Throwable) {
        false
    }
}

@Composable
fun Modifier.clickScale(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 1100f),
        label = "pressScale"
    )
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled, onClick = onClick)
}

@Composable
fun BracketFrame(modifier: Modifier = Modifier, color: Color = C.Mint, len: Float = 12f) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val l = len.dp.toPx()
        val sw = 2.2.dp.toPx()
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(color, Offset(x, y), Offset(x + dx * l, y), sw, StrokeCap.Square)
            drawLine(color, Offset(x, y), Offset(x, y + dy * l), sw, StrokeCap.Square)
        }
        corner(0f, 0f, 1f, 1f)
        corner(w, 0f, -1f, 1f)
        corner(0f, h, 1f, -1f)
        corner(w, h, -1f, -1f)
    }
}

@Composable
fun KCard(modifier: Modifier = Modifier, accent: Color = C.Mint, content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier.fillMaxWidth().background(C.Card.copy(alpha = 0.92f), RoundedCornerShape(3.dp))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), content = content)
        BracketFrame(Modifier.matchParentSize().padding(1.dp), accent.copy(alpha = 0.85f), 10f)
    }
}

@Composable
fun SectionTitle(text: String, right: String = "", color: Color = C.Gold) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(14.dp).background(color, RoundedCornerShape(1.dp)))
        Spacer(Modifier.width(7.dp))
        Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.2.sp)
        if (right.isNotEmpty()) {
            Spacer(Modifier.weight(1f))
            Text(right, color = C.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
fun PButton(text: String, modifier: Modifier = Modifier, bg: Color = C.Emerald, fg: Color = C.Ink, onClick: () -> Unit) {
    val brush: Brush = if (bg == C.Emerald) Brush.horizontalGradient(listOf(C.Emerald, C.Mint)) else SolidColor(bg)
    Box(
        modifier.clip(RoundedCornerShape(4.dp)).background(brush).clickScale { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 0.8.sp)
    }
}

@Composable
fun PGhostButton(text: String, modifier: Modifier = Modifier, fg: Color = C.Text, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(4.dp)).background(C.Card2.copy(alpha = 0.8f))
            .border(1.dp, C.Border, RoundedCornerShape(4.dp)).clickScale { onClick() }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 0.5.sp)
    }
}

@Composable
fun PChip(text: String, selected: Boolean, color: Color = C.Mint, onClick: () -> Unit) {
    val bg by animateColorState(if (selected) color else C.Card2, 240)
    val fg by animateColorState(if (selected) C.Ink else C.Text, 240)
    Box(
        Modifier.padding(end = 8.dp).clip(RoundedCornerShape(3.dp))
            .background(bg)
            .border(1.dp, if (selected) color else C.Border, RoundedCornerShape(3.dp))
            .clickScale { onClick() }.padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    }
}

@Composable
fun animateColorState(target: Color, durationMs: Int): androidx.compose.runtime.State<Color> =
    androidx.compose.animation.animateColorAsState(targetValue = target, animationSpec = tween(durationMs), label = "col")

@Composable
fun SmallBtn(text: String, color: Color = C.Mint, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(3.dp)).background(C.Card2)
            .border(1.dp, C.Border, RoundedCornerShape(3.dp)).clickScale { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
fun KField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    desc: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    multiline: Boolean = false,
    numeric: Boolean = false,
    onIme: (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = !multiline,
        maxLines = if (multiline) 5 else 1,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            imeAction = if (onIme != null) ImeAction.Search else ImeAction.Default
        ),
        keyboardActions = KeyboardActions(onSearch = { onIme?.invoke() }),
        textStyle = TextStyle(color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = C.Mint,
            unfocusedBorderColor = C.Border,
            focusedTextColor = C.Text,
            unfocusedTextColor = C.Text,
            cursorColor = C.Mint,
            focusedLabelColor = C.Mint,
            unfocusedLabelColor = C.Muted,
            focusedContainerColor = C.Bg2,
            unfocusedContainerColor = C.Bg2
        ),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = desc }
    )
}

@Composable
fun PToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    val off by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "tog")
    Box(
        Modifier.width(52.dp).height(30.dp).clip(RoundedCornerShape(4.dp))
            .background(if (checked) C.Emerald else C.Card2)
            .border(1.dp, if (checked) C.Mint else C.Border, RoundedCornerShape(4.dp))
            .clickable { onChange(!checked) }.padding(3.dp)
    ) {
        Box(
            Modifier.size(22.dp).align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .graphicsLayer { scaleX = 0.9f + 0.1f * off; scaleY = 0.9f + 0.1f * off }
                .clip(RoundedCornerShape(2.dp)).background(if (checked) C.Ink else C.Muted)
        )
    }
}

@Composable
fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
            if (sub.isNotEmpty()) Text(sub, color = C.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.width(8.dp))
        PToggle(checked, onChange)
    }
}

@Composable
fun PinDots(count: Int, total: Int = 6, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.Center) {
        for (i in 0 until total) {
            val on = i < count
            val scale by animateFloatAsState(if (on) 1.15f else 1f, spring(dampingRatio = 0.4f, stiffness = 900f), label = "dot")
            Box(
                Modifier.padding(6.dp).size(16.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (on) C.Gold else C.Card2)
                    .border(1.dp, if (on) C.Gold else C.Border, RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun PinKey(label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(6.dp).width(78.dp).height(60.dp).clip(RoundedCornerShape(4.dp))
            .background(C.Card).border(1.dp, C.Border, RoundedCornerShape(4.dp))
            .clickScale { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = C.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun PinPad(onDigit: (Char) -> Unit, onBack: () -> Unit, disabled: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        for (r in listOf("123", "456", "789")) {
            Row(horizontalArrangement = Arrangement.Center) {
                for (ch in r) {
                    PinKey(ch.toString()) { if (!disabled) onDigit(ch) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(6.dp).width(78.dp).height(60.dp))
            PinKey("0") { if (!disabled) onDigit('0') }
            Box(
                Modifier.padding(6.dp).width(78.dp).height(60.dp).clip(RoundedCornerShape(4.dp))
                    .background(C.Card2).border(1.dp, C.Border, RoundedCornerShape(4.dp))
                    .clickScale { if (!disabled) onBack() },
                contentAlignment = Alignment.Center
            ) {
                Text("DEL", color = C.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun VaultIcon(size: Int = 64, glow: Boolean = false, modifier: Modifier = Modifier) {
    val alpha: Float = if (glow) {
        val tr = rememberInfiniteTransition(label = "vaultglow")
        val a by tr.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
            label = "glow"
        )
        a
    } else 1f
    Canvas(modifier.size(size.dp)) {
        val w = this.size.width
        val h = this.size.height
        // system window
        drawRect(
            color = C.Mint.copy(alpha = 0.14f * alpha),
            topLeft = Offset(w * 0.10f, h * 0.16f),
            size = Size(w * 0.80f, h * 0.72f)
        )
        drawRect(
            color = C.Mint.copy(alpha = alpha),
            topLeft = Offset(w * 0.10f, h * 0.16f),
            size = Size(w * 0.80f, h * 0.72f),
            style = Stroke(width = w * 0.045f)
        )
        // header bar
        drawLine(C.Gold.copy(alpha = alpha), Offset(w * 0.10f, h * 0.30f), Offset(w * 0.90f, h * 0.30f), w * 0.035f)
        // clip lines
        drawLine(C.Cyan.copy(alpha = alpha), Offset(w * 0.22f, h * 0.42f), Offset(w * 0.68f, h * 0.42f), w * 0.05f, StrokeCap.Round)
        drawLine(C.Text.copy(alpha = alpha), Offset(w * 0.22f, h * 0.53f), Offset(w * 0.60f, h * 0.53f), w * 0.05f, StrokeCap.Round)
        // lock dial
        drawCircle(C.Bg, radius = w * 0.16f, center = Offset(w * 0.64f, h * 0.66f))
        drawCircle(C.Gold.copy(alpha = alpha), radius = w * 0.16f, center = Offset(w * 0.64f, h * 0.66f), style = Stroke(width = w * 0.045f))
        drawCircle(C.Gold.copy(alpha = alpha), radius = w * 0.045f, center = Offset(w * 0.64f, h * 0.655f))
        drawLine(C.Gold.copy(alpha = alpha), Offset(w * 0.64f, h * 0.68f), Offset(w * 0.64f, h * 0.74f), w * 0.04f, StrokeCap.Round)
    }
}

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)? = null, right: String = "", onRight: (() -> Unit)? = null, titleModifier: Modifier = Modifier) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(
                Modifier.clip(RoundedCornerShape(3.dp)).background(C.Card2)
                    .border(1.dp, C.Border, RoundedCornerShape(3.dp))
                    .clickScale { onBack() }.padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("← BACK", color = C.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
        }
        Text(
            title, color = C.Gold, fontFamily = C.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp,
            modifier = titleModifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (right.isNotEmpty()) {
            Box(
                Modifier.clip(RoundedCornerShape(3.dp)).background(C.Card2)
                    .border(1.dp, C.Border, RoundedCornerShape(3.dp))
                    .clickScale { onRight?.invoke() }.padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(right, color = C.Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun TypeBadge(type: ClipType, size: Int = 38) {
    val col = C.byIdx(type.colorIdx)
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(3.dp)).background(col.copy(alpha = 0.16f))
            .border(1.dp, col.copy(alpha = 0.7f), RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(type.glyph, color = col, fontWeight = FontWeight.Bold, fontSize = (size / 2.2f).sp)
    }
}

@Composable
fun RankBadge(rank: String, color: Color, size: Int = 24) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(2.dp)).background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.8f), RoundedCornerShape(2.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(rank, color = color, fontWeight = FontWeight.Black, fontSize = (size / 1.8f).sp)
    }
}

@Composable
fun BottomNav(tab: Int, onTab: (Int) -> Unit) {
    val tabs = listOf("CLIPS", "CATEGORIES", "ACTIVITY", "MORE")
    Row(
        Modifier.fillMaxWidth().background(C.Bg2)
            .border(1.dp, C.Border, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        for (i in tabs.indices) {
            val sel = tab == i
            val col by animateColorState(if (sel) C.Gold else C.Muted, 220)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(3.dp)).clickScale { onTab(i) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.width(22.dp).height(3.dp).clip(RoundedCornerShape(1.dp)).background(if (sel) C.Mint else Color.Transparent))
                Spacer(Modifier.height(5.dp))
                Text(tabs[i], color = col, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
            }
        }
    }
}

@Composable
fun Modifier.verticalScrollRemember(): Modifier = this.then(
    Modifier.verticalScroll(rememberScrollState())
)

@Composable
fun ConfettiOverlay(tick: Int) {
    if (tick <= 0) return
    val p = remember(tick) { Animatable(0f) }
    var playing by remember(tick) { androidx.compose.runtime.mutableStateOf(true) }
    LaunchedEffect(tick) {
        p.snapTo(0f)
        playing = true
        p.animateTo(1f, tween(1700, easing = FastOutSlowInEasing))
        playing = false
    }
    if (!playing) return
    val colors = listOf(C.Mint, C.Gold, C.Violet, C.Pink, C.Lime, C.Cyan)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        for (i in 0 until 42) {
            val fx = ((i * 37) % 100) / 100f
            val delay = ((i * 13) % 30) / 100f
            val t = ((p.value - delay).coerceIn(0f, 1f))
            if (t <= 0f) continue
            val x = w * fx + sin((i + t * 6f) * 1.3f) * 28f
            val y = h * t * 1.1f - 40f
            val s = 9f + (i % 4) * 3f
            drawRect(colors[i % colors.size].copy(alpha = 1f - t * 0.7f), Offset(x, y), Size(s, s * 1.6f))
        }
    }
}

@Composable
fun TypingDots(text: String) {
    Text(text, color = C.Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
}
