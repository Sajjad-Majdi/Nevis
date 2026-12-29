package com.sm.nevis

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Ink on blue paper: every surface is a step of one lapis tone; the warm colour means "listening" or "still to do". */
class Ink(val page: Color, val card: Color, val well: Color, val line: Color, val text: Color, val soft: Color,
          val accent: Color, val onAccent: Color, val warm: Color)

val LightInk = Ink(Color(0xFFDDE4F3), Color(0xFFEBF0FA), Color(0xFFD0D9EE), Color(0xFFBCC8E4), Color(0xFF18224A), Color(0xFF56628C),
    Color(0xFF2F4FC6), Color(0xFFF6F8FF), Color(0xFFC9552F))
val DarkInk = Ink(Color(0xFF111833), Color(0xFF1B2547), Color(0xFF0D1329), Color(0xFF33406D), Color(0xFFE6EBFB), Color(0xFFA0ACD3),
    Color(0xFF5C7DF2), Color(0xFFFBFCFF), Color(0xFFFFB05C))

val LocalInk = staticCompositionLocalOf { LightInk }

@Composable
fun moving(to: Ink): Ink {
    @Composable fun c(x: Color) = animateColorAsState(x, tween(320), label = "ink").value
    return Ink(c(to.page), c(to.card), c(to.well), c(to.line), c(to.text), c(to.soft), c(to.accent), c(to.onAccent), c(to.warm))
}

private fun cut(w: Int) = Font(R.font.vazirmatn, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Vazir = FontFamily(cut(400), cut(500), cut(700))

@Composable
fun Say(s: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, color: Color = LocalInk.current.text, weight: Int = 400,
        align: TextAlign = TextAlign.Right, lines: Int = Int.MAX_VALUE) {
    BasicText(s, modifier, TextStyle(color = color, fontSize = size, fontFamily = Vazir, fontWeight = FontWeight(weight), textAlign = align,
        textDirection = TextDirection.Rtl, lineHeight = size * 1.6f), maxLines = lines)
}

/** Pressed things give way a little. */
@Composable
fun Modifier.press(label: String? = null, role: Role = Role.Button, enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) 0.95f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
    return scale(s).clickable(source, null, enabled, label, role, onClick)
}

@Composable
fun Key(s: String, modifier: Modifier = Modifier, strong: Boolean = true, onClick: () -> Unit) {
    val ink = LocalInk.current
    val back by animateColorAsState(if (strong) ink.accent else ink.line, label = "key")
    val fore by animateColorAsState(if (strong) ink.onAccent else ink.text, label = "key text")
    Box(modifier.press(onClick = onClick).clip(RoundedCornerShape(14.dp)).background(back).padding(horizontal = 18.dp, vertical = 7.dp), Alignment.Center) {
        Say(s, size = 14.sp, color = fore, weight = 500, align = TextAlign.Center, lines = 1)
    }
}

/** A choice of a few words with a drop that glides under the chosen one. */
@Composable
fun Choice(words: List<String>, chosen: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val ink = LocalInk.current
    BoxWithConstraints(modifier.height(36.dp).clip(RoundedCornerShape(13.dp)).background(ink.well).padding(3.dp)) {
        val w = maxWidth / words.size
        val x by animateDpAsState(w * chosen, spring(0.78f, 420f), label = "choice")
        Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(ink.accent))
        Row {
            words.forEachIndexed { i, s ->
                val c by animateColorAsState(if (i == chosen) ink.onAccent else ink.soft, label = "word")
                Box(Modifier.width(w).fillMaxHeight().semantics { selected = i == chosen }.press(role = Role.RadioButton) { onPick(i) }, Alignment.Center) {
                    Say(s, size = 13.sp, color = c, weight = 500, align = TextAlign.Center, lines = 1)
                }
            }
        }
    }
}

@Composable
fun Toggle(on: Boolean) {
    val ink = LocalInk.current
    val f by animateFloatAsState(if (on) 1f else 0f, spring(0.7f, 500f), label = "toggle")
    val back by animateColorAsState(if (on) ink.accent else ink.well, label = "toggle back")
    val knob by animateColorAsState(if (on) ink.onAccent else ink.soft, label = "knob")
    Canvas(Modifier.size(46.dp, 27.dp)) {
        drawRoundRect(back, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
        val r = size.height * (0.3f + 0.07f * f)
        // The knob stretches while it moves, like a drop.
        val pull = size.height * 0.34f * (1f - kotlin.math.abs(2 * f.coerceIn(0f, 1f) - 1f))
        val x = size.height / 2 + (size.width - size.height) * f
        drawRoundRect(knob, Offset(x - r - pull / 2, size.height / 2 - r), Size(2 * r + pull, 2 * r), androidx.compose.ui.geometry.CornerRadius(r))
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, line: Color = LocalInk.current.line, content: @Composable () -> Unit) {
    val ink = LocalInk.current
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(ink.card).border(1.dp, line, RoundedCornerShape(20.dp))) { content() }
}

/** The mark of a step: its number while it waits, a check drawn by the pen when it is done. */
@Composable
fun Mark(n: String, done: Boolean) {
    val ink = LocalInk.current
    val f = remember { Animatable(if (done) 1f else 0f) }
    LaunchedEffect(done) { f.animateTo(if (done) 1f else 0f, tween(420)) }
    val back by animateColorAsState(if (done) ink.accent else ink.well, tween(320), label = "mark")
    Box(Modifier.size(30.dp).clip(CircleShape).background(back).semantics { stateDescription = if (done) "انجام شد" else "مانده" }, Alignment.Center) {
        Say(n, size = 14.sp, weight = 700, color = ink.warm.copy(alpha = 1f - f.value), align = TextAlign.Center)
        Canvas(Modifier.size(16.dp)) {
            if (f.value > 0.01f) {
                val p = Path().apply { moveTo(size.width * 0.12f, size.height * 0.52f); lineTo(size.width * 0.4f, size.height * 0.8f); lineTo(size.width * 0.9f, size.height * 0.22f) }
                val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(p, false) }
                val part = Path().also { m.getSegment(0f, m.length * f.value, it, true) }
                drawPath(part, ink.onAccent, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** The app's mark: the drop that hangs on an edge. */
@Composable
fun Logo(modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    Canvas(modifier.semantics { contentDescription = "نویس"; role = Role.Image }) {
        val u = size.height
        val p = Path().apply {
            moveTo(0f, 0f)
            cubicTo(0f, u * 0.2f, u * 0.1f, u * 0.16f, u * 0.3f, u * 0.16f)
            cubicTo(u * 0.8f, u * 0.16f, u * 0.8f, u * 0.84f, u * 0.3f, u * 0.84f)
            cubicTo(u * 0.1f, u * 0.84f, 0f, u * 0.8f, 0f, u)
            close()
        }
        drawPath(p, Brush.verticalGradient(listOf(Color(0xFF5C7DF2), ink.accent)))
        for (i in 0..2) {
            val h = u * floatArrayOf(0.09f, 0.17f, 0.11f)[i]
            val x = u * (0.2f + i * 0.13f)
            drawLine(Color.White, Offset(x, u / 2 - h), Offset(x, u / 2 + h), u * 0.055f, StrokeCap.Round)
        }
    }
}
