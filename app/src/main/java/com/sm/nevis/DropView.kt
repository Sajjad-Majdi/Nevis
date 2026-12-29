package com.sm.nevis

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.view.Choreographer
import android.view.View
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The button: a drop of ink that hangs on the screen's edge. At rest half of it is inside the edge; a tap lets it swell
 * out and turn warm, and it moves with the voice; while it is dragged it lets go of the edge and is round.
 *
 * Everything that moves is a [Soft] value, and one frame loop moves them all; it runs only while something changes.
 */
@SuppressLint("ViewConstructor")
class DropView(context: Context, private val level: () -> Float, private val onSettled: () -> Unit) : View(context) {
    enum class Mode { REST, LIVE, BUSY, DONE }

    /** A value on a critically damped spring. */
    class Soft(var at: Float, private val speed: Float) {
        var to = at
        private var v = 0f
        val moving get() = abs(to - at) > 0.002f || abs(v) > 0.01f
        fun step(dt: Float) {
            val e = exp(-speed * dt)
            val d = at - to
            val k = (v + speed * d) * dt
            at = to + (d + k) * e
            v = (v - speed * k) * e
            if (!moving) { at = to; v = 0f }
        }
        fun jump(x: Float) { at = x; to = x; v = 0f }
    }

    private val dp = resources.displayMetrics.density
    /** Radius of the round drop. */
    var r = 23 * dp
        set(x) { field = x; invalidate() }

    private val shown = Soft(0f, 14f)
    private val out = Soft(0f, 16f)
    private val neck = Soft(1f, 18f)
    private val live = Soft(0f, 14f)
    private val busy = Soft(0f, 14f)
    private val done = Soft(0f, 12f)
    private val press = Soft(0f, 26f)
    private val softs = listOf(shown, out, neck, live, busy, done, press)
    private val bars = FloatArray(5) { 0.12f }
    private var clock = 0f
    private var voice = 0f

    /** Hangs on the right edge of its window, else on the left. */
    var right = true
        set(x) { field = x; invalidate() }

    var mode = Mode.REST
        set(m) {
            field = m
            live.to = if (m == Mode.LIVE) 1f else 0f
            busy.to = if (m == Mode.BUSY) 1f else 0f
            if (m == Mode.DONE) done.jump(0f)
            done.to = if (m == Mode.DONE) 1f else 0f
            aim()
        }
    var dragged = false
        set(x) { field = x; aim() }
    var held = false
        set(x) { field = x; press.to = if (x) 1f else 0f; wake() }
    val wanted get() = shown.to == 1f
    /** Nothing of the drop is on screen. */
    val gone get() = shown.to == 0f && !shown.moving
    /** Small and quiet on the edge: the window can be small too. */
    val resting get() = mode == Mode.REST && !dragged && !out.moving && !neck.moving && !live.moving && !done.moving && !busy.moving

    fun show(on: Boolean) { shown.to = if (on) 1f else 0f; wake() }

    private fun aim() {
        out.to = if (mode != Mode.REST || dragged) 1f else 0f
        neck.to = if (dragged) 0f else 1f
        wake()
    }

    /** From the edge to the drop's centre. */
    fun reach() = reach(out.at)
    private fun reach(o: Float) = r * (0.12f + 1.24f * o)
    val fullReach get() = reach(1f)
    fun small() = Pair((r * 1.12f + 13 * dp).toInt(), (r * 3.5f).toInt())
    fun big() = Pair((r * 3.3f).toInt(), (r * 4.4f).toInt())

    /** Called on every frame, before it is drawn. */
    var onFrame: (() -> Unit)? = null
    private var looping = false
    private var last = 0L
    private val frame = Choreographer.FrameCallback { now -> tick(now) }
    private fun wake() { if (!looping && isAttachedToWindow) { looping = true; last = 0L; Choreographer.getInstance().postFrameCallback(frame) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); wake() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); looping = false; Choreographer.getInstance().removeFrameCallback(frame) }

    private fun tick(now: Long) {
        if (!looping) return
        val dt = if (last == 0L) 0.008f else min((now - last) / 1e9f, 0.032f)
        last = now
        val still = !ValueAnimator.areAnimatorsEnabled()
        for (s in softs) if (still) s.jump(s.to) else s.step(dt)
        clock += dt
        val l = if (mode == Mode.LIVE) level() else 0f
        voice += (l - voice) * 0.3f
        for (i in bars.indices) {
            val wave = 0.5f + 0.5f * sin(clock * (7.1f + i * 1.7f) + i * 1.9f)
            val goal = 0.14f + 0.06f * sin(clock * 3f + i) + voice * (0.35f + 0.6f * wave) * SHAPE[i]
            bars[i] += (goal - bars[i]) * 0.35f
        }
        onFrame?.invoke()
        invalidate()
        if (softs.any { it.moving } || mode == Mode.LIVE || mode == Mode.BUSY) Choreographer.getInstance().postFrameCallback(frame)
        else { looping = false; onSettled() }
    }

    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * dp; color = 0x66FFFFFF }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val box = RectF()
    private val tick = Path()
    private val cut = Path()
    private val measure = PathMeasure()
    private val calm = LinearGradient(0f, -1f, 0f, 1f, 0xFF4A6EEA.toInt(), 0xFF2340AE.toInt(), Shader.TileMode.CLAMP)
    private val warm = LinearGradient(0f, -1f, 0f, 1f, 0xFFFFB347.toInt(), 0xFFE8613C.toInt(), Shader.TileMode.CLAMP)
    private val matrix = Matrix()

    override fun onDraw(c: Canvas) {
        val a = shown.at.coerceIn(0f, 1f)
        if (a < 0.004f) return
        c.save()
        // Drawn as if the edge were on the left; the glyphs are put back upright below.
        if (right) { c.translate(width.toFloat(), 0f); c.scale(-1f, 1f) }
        val cy = height / 2f
        val rr = r * (1f - 0.08f * press.at) * (0.35f + 0.65f * a) * (1f + 0.07f * voice * live.at)
        val d = reach(out.at) - r * 1.25f * (1f - a)

        if (live.at > 0.01f) for (i in 0..1) {
            halo.color = 0xFFF08A45.toInt()
            halo.alpha = ((if (i == 0) 70 else 38) * live.at * a).toInt()
            c.drawCircle(d, cy, rr * (1.06f + voice * (0.32f + 0.3f * i) + 0.05f * sin(clock * 2.4f + i)), halo)
        }

        shape(d, cy, rr)
        val hot = maxOf(live.at, busy.at * 0.55f)
        matrix.setScale(1f, rr)
        matrix.postTranslate(0f, cy)
        calm.setLocalMatrix(matrix)
        warm.setLocalMatrix(matrix)
        body.shader = calm
        body.alpha = ((205 + 50 * maxOf(out.at, press.at)).coerceAtMost(255f) * a).toInt()
        body.setShadowLayer(5 * dp, 0f, 1.5f * dp, 0x55000000)
        c.drawPath(path, body)
        if (hot > 0.01f) {
            body.clearShadowLayer()
            body.shader = warm
            body.alpha = (255 * hot.coerceAtMost(1f) * a).toInt()
            c.drawPath(path, body)
        }
        rim.alpha = (95 * a).toInt()
        c.drawPath(path, rim)

        // The glyph sits in the middle of what can be seen.
        val seen = ((d - rr).coerceAtLeast(0f) + d + rr) / 2f
        if (right) { c.translate(seen, 0f); c.scale(-1f, 1f); c.translate(-seen, 0f) }
        val u = r * (0.8f + 0.2f * out.at)
        mic(c, seen, cy, u * 0.8f, a * (1f - maxOf(live.at, busy.at, tickAlpha())))
        waves(c, seen, cy, u, a * live.at)
        dots(c, seen, cy, u, a * busy.at)
        check(c, seen, cy, u)
        c.restore()
    }

    private fun tickAlpha() = if (mode == Mode.DONE) min(1f, done.at * 3f) else done.at

    /** The circle at [d] from the edge, and the neck of ink that joins it to the edge. */
    private fun shape(d: Float, cy: Float, r: Float) {
        path.rewind()
        val n = neck.at.coerceIn(0f, 1f)
        // Where the neck leaves the circle: on its far side while the drop is half inside, near the edge once it is out.
        val m = (-0.42f + 1.14f * out.at.coerceIn(0f, 1f)).let { it + (1f - it) * (1f - n) }
        val ny = sqrt((1f - m * m).coerceAtLeast(0f))
        val px = d - r * m
        val py = r * ny
        if (n > 0.01f && px > 0.2f) {
            val h = r * (1.5f - 0.55f * out.at) * n
            val k = px * 0.55f
            val v = (h - py).coerceAtLeast(0f) * 0.75f + r * 0.08f
            path.moveTo(-2f, cy - h)
            path.lineTo(0f, cy - h)
            path.cubicTo(0f, cy - h + v, px - k * ny, cy - py + k * m, px, cy - py)
            val sweep = Math.toDegrees(acos(-m.toDouble())).toFloat()
            box.set(d - r, cy - r, d + r, cy + r)
            path.arcTo(box, -sweep, 2 * sweep)
            path.cubicTo(px - k * ny, cy + py - k * m, 0f, cy + h - v, 0f, cy + h)
            path.lineTo(-2f, cy + h)
            path.close()
        } else path.addCircle(d, cy, r, Path.Direction.CW)
    }

    private fun paint(alpha: Float, stroke: Float) {
        ink.color = 0xFFFFFFFF.toInt()
        ink.alpha = (255 * alpha.coerceIn(0f, 1f)).toInt()
        ink.strokeWidth = stroke
    }

    private fun mic(c: Canvas, x: Float, y: Float, u: Float, alpha: Float) {
        if (alpha < 0.01f) return
        paint(alpha, u * 0.13f)
        ink.style = Paint.Style.FILL
        box.set(x - u * 0.2f, y - u * 0.62f, x + u * 0.2f, y + u * 0.12f)
        c.drawRoundRect(box, u * 0.2f, u * 0.2f, ink)
        ink.style = Paint.Style.STROKE
        box.set(x - u * 0.38f, y - u * 0.46f, x + u * 0.38f, y + u * 0.32f)
        c.drawArc(box, 12f, 156f, false, ink)
        c.drawLine(x, y + u * 0.33f, x, y + u * 0.58f, ink)
    }

    private fun waves(c: Canvas, x: Float, y: Float, u: Float, alpha: Float) {
        if (alpha < 0.01f) return
        paint(alpha, u * 0.13f)
        ink.style = Paint.Style.STROKE
        for (i in bars.indices) {
            val h = u * 0.62f * bars[i].coerceIn(0.05f, 1f)
            val bx = x + (i - 2) * u * 0.25f
            c.drawLine(bx, y - h, bx, y + h, ink)
        }
    }

    private fun dots(c: Canvas, x: Float, y: Float, u: Float, alpha: Float) {
        if (alpha < 0.01f) return
        ink.style = Paint.Style.FILL
        for (i in 0..2) {
            val w = 0.5f + 0.5f * sin(clock * 9f - i * 0.9f)
            paint(alpha * (0.5f + 0.5f * w), 0f)
            c.drawCircle(x + (i - 1) * u * 0.36f, y - u * 0.1f * w, u * (0.09f + 0.03f * w), ink)
        }
    }

    private fun check(c: Canvas, x: Float, y: Float, u: Float) {
        val a = tickAlpha()
        if (a < 0.01f) return
        paint(a, u * 0.16f)
        ink.style = Paint.Style.STROKE
        tick.rewind()
        tick.moveTo(x - u * 0.36f, y + u * 0.02f)
        tick.lineTo(x - u * 0.09f, y + u * 0.3f)
        tick.lineTo(x + u * 0.38f, y - u * 0.26f)
        measure.setPath(tick, false)
        cut.rewind()
        measure.getSegment(0f, measure.length * (if (mode == Mode.DONE) done.at else 1f).coerceIn(0f, 1f), cut, true)
        c.drawPath(cut, ink)
    }

    companion object {
        private val SHAPE = floatArrayOf(0.55f, 0.85f, 1f, 0.8f, 0.5f)
    }
}
