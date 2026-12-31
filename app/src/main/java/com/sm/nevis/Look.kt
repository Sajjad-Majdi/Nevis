package com.sm.nevis

import android.animation.ArgbEvaluator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max

/**
 * The look of the page: ink on blue paper. Every surface is a step of one lapis tone; the warm colour means "still to
 * do". A change of the theme moves [now] from one set to the other, and everything that has a [skin] follows it.
 */
object Ink {
    const val PAGE = 0; const val CARD = 1; const val WELL = 2; const val LINE = 3; const val TEXT = 4
    const val SOFT = 5; const val ACCENT = 6; const val ON = 7; const val WARM = 8
    val LIGHT = intArrayOf(0xFFDDE4F3.toInt(), 0xFFEBF0FA.toInt(), 0xFFD0D9EE.toInt(), 0xFFBCC8E4.toInt(), 0xFF18224A.toInt(),
        0xFF56628C.toInt(), 0xFF2F4FC6.toInt(), 0xFFF6F8FF.toInt(), 0xFFB84A26.toInt())
    val DARK = intArrayOf(0xFF111833.toInt(), 0xFF1B2547.toInt(), 0xFF0D1329.toInt(), 0xFF33406D.toInt(), 0xFFE6EBFB.toInt(),
        0xFFA0ACD3.toInt(), 0xFF5C7DF2.toInt(), 0xFFFBFCFF.toInt(), 0xFFFFB05C.toInt())
    val now = LIGHT.copyOf()
    private val skins = ArrayList<Pair<View, () -> Unit>>()
    private var run: ValueAnimator? = null

    /** Paints [v] now and on every step of a change. */
    fun skin(v: View, paint: () -> Unit) { skins += v to paint; paint() }
    /** Views that left the page need no paint. */
    fun forget(root: View) { skins.removeAll { (v, _) -> generateSequence(v) { it.parent as? View }.any { it === root } } }
    fun forget(c: Context) { skins.removeAll { (v, _) -> v.context === c } }
    fun clear() { run?.cancel(); skins.clear() }

    fun go(dark: Boolean, soft: Boolean) {
        val to = if (dark) DARK else LIGHT
        run?.cancel()
        if (!soft || to.contentEquals(now)) { to.copyInto(now); skins.forEach { it.second() }; return }
        val from = now.copyOf()
        run = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            addUpdateListener { a -> for (i in now.indices) now[i] = mix(from[i], to[i], a.animatedFraction); skins.forEach { it.second() } }
            start()
        }
    }

    private val blend = ArgbEvaluator()
    fun mix(a: Int, b: Int, f: Float) = blend.evaluate(f.coerceIn(0f, 1f), a, b) as Int
}

val Context.dp get() = resources.displayMetrics.density
fun View.px(x: Float) = (x * context.dp + 0.5f).toInt()

/** A number that glides to its goal and redraws its view. */
class Glide(private val v: View, var at: Float = 0f, private val ms: Long = 300, private val bounce: Float = 0f) {
    private var run: ValueAnimator? = null
    var goal = at
        private set
    fun to(x: Float, soft: Boolean = true) {
        if (x == goal) return
        goal = x
        run?.cancel()
        if (!soft || !v.isAttachedToWindow) { at = x; v.invalidate(); return }
        run = ValueAnimator.ofFloat(at, x).apply {
            duration = ms
            interpolator = if (bounce > 0) OvershootInterpolator(bounce) else DecelerateInterpolator(1.6f)
            addUpdateListener { at = it.animatedValue as Float; v.invalidate() }
            start()
        }
    }
}

/** Pressed things give way a little and spring back. */
fun <T : View> T.press(click: () -> Unit): T {
    fun scale(s: Float, ms: Long) = ObjectAnimator.ofPropertyValuesHolder(this,
        PropertyValuesHolder.ofFloat(View.SCALE_X, s), PropertyValuesHolder.ofFloat(View.SCALE_Y, s)).setDuration(ms)
    stateListAnimator = StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), scale(0.94f, 80))
        addState(intArrayOf(), scale(1f, 260).apply { interpolator = OvershootInterpolator(2.4f) })
    }
    isFocusable = true
    setOnClickListener { click() }
    return this
}

/** Tells a screen reader what a drawn control is. */
fun View.role(kind: String, checked: (() -> Boolean)? = null) {
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, i: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, i)
            i.className = "android.widget.$kind"
            if (checked != null) { i.isCheckable = true; @Suppress("DEPRECATION") i.setChecked(checked()) }
        }
    }
}

/** Appears or leaves with a fade and a small change of size; it keeps its place until it is gone. */
fun View.appear(on: Boolean, gone: Int = View.INVISIBLE) {
    if (on == (tag != false && visibility == View.VISIBLE)) return
    tag = on
    animate().cancel()
    if (on) {
        if (visibility != View.VISIBLE) { alpha = 0f; scaleX = 0.7f; scaleY = 0.7f; visibility = View.VISIBLE }
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(1.4f)).withEndAction(null).start()
    } else animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(160).withEndAction { visibility = gone }.start()
}

@SuppressLint("ViewConstructor")
open class Say(c: Context, s: String, size: Float = 15f, weight: Int = 400, tone: Int? = Ink.TEXT, side: Int = Ui.side) : TextView(c) {
    init {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        textDirection = Ui.dir
        gravity = side or Gravity.CENTER_VERTICAL
        setLineSpacing(0f, 1.08f)
        if (tone != null) Ink.skin(this) { setTextColor(Ink.now[tone]) }
    }

    private var next: String? = null
    /** Sets new words at once, stopping any fade in flight. */
    fun snap(s: String) { animate().cancel(); alpha = 1f; next = null; if (text.toString() != s) text = s }
    /** New words push the old ones away with a short fade. */
    fun change(s: String) {
        // Asked again and again while a number runs: a fade that is on its way goes on.
        if (s == (next ?: text.toString())) return
        if (!isLaidOut) { next = null; text = s; return }
        next = s
        animate().alpha(0f).setDuration(90).withEndAction { text = s; next = null; animate().alpha(1f).setDuration(160).start() }.start()
    }
}

fun round(v: View, radius: Float, fill: Int, line: Int? = null) {
    val d = GradientDrawable().apply { cornerRadius = radius * v.context.dp }
    v.background = d
    Ink.skin(v) { d.setColor(Ink.now[fill]); if (line != null) d.setStroke(v.px(1f), Ink.now[line]) }
}

@SuppressLint("ViewConstructor")
class Key(c: Context, s: String, strong: Boolean = true, click: () -> Unit) : Say(c, s, 14f, 500, null, Gravity.CENTER_HORIZONTAL) {
    private val back = GradientDrawable().apply { cornerRadius = 14 * c.dp }
    private val on = Glide(this, if (strong) 1f else 0f)
    var strong
        get() = on.goal == 1f
        set(x) = on.to(if (x) 1f else 0f)

    init {
        background = back
        setPadding(px(18f), px(9f), px(18f), px(9f))
        maxLines = 1
        role("Button")
        Ink.skin(this) { invalidate() }
        press(click)
    }

    override fun onDraw(c: Canvas) {
        back.setColor(Ink.mix(Ink.now[Ink.LINE], Ink.now[Ink.ACCENT], on.at))
        val t = Ink.mix(Ink.now[Ink.TEXT], Ink.now[Ink.ON], on.at)
        if (t != currentTextColor) setTextColor(t)
        super.onDraw(c)
    }
}

/** A choice of a few words with a drop that glides under the chosen one and stretches on its way. */
@SuppressLint("ViewConstructor")
class Choice(c: Context, words: List<String>, private var chosen: Int, pick: (Int) -> Unit) : LinearLayout(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val at = Glide(this, chosen.toFloat(), 340, 1.1f)

    init {
        setWillNotDraw(false)
        val e = px(3f)
        setPadding(e, e, e, e)
        words.forEachIndexed { i, s ->
            addView(Say(c, s, 13f, 500, null, Gravity.CENTER_HORIZONTAL).apply {
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP)
                role("RadioButton") { chosen == i }
                press { chosen = i; at.to(i.toFloat()); pick(i) }
            }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        Ink.skin(this) { invalidate() }
    }

    override fun onDraw(c: Canvas) {
        val d = context.dp
        val h = height.toFloat()
        paint.color = Ink.now[Ink.WELL]
        c.drawRoundRect(0f, 0f, width.toFloat(), h, 13 * d, 13 * d, paint)
        val w = (width - 6 * d) / childCount
        val pull = minOf(abs(at.goal - at.at), 1f) * 0.12f * w
        val x = 3 * d + w * at.at
        paint.color = Ink.now[Ink.ACCENT]
        c.drawRoundRect(max(3 * d, x - pull), 3 * d + pull * 0.12f, minOf(width - 3 * d, x + w + pull), h - 3 * d - pull * 0.12f, 10 * d, 10 * d, paint)
        for (i in 0 until childCount) (getChildAt(i) as TextView).run {
            val t = Ink.mix(Ink.now[Ink.SOFT], Ink.now[Ink.ON], 1f - abs(at.at - i))
            if (t != currentTextColor) setTextColor(t)
        }
    }
}

/** A switch whose knob is a drop: it stretches while it moves. */
@SuppressLint("ViewConstructor")
class Toggle(c: Context, on: Boolean) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val f = Glide(this, if (on) 1f else 0f, 320, 1.2f)
    var on
        get() = f.goal == 1f
        set(x) = f.to(if (x) 1f else 0f)

    init { Ink.skin(this) { invalidate() } }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val w = width.toFloat()
        val t = f.at.coerceIn(0f, 1f)
        paint.color = Ink.mix(Ink.now[Ink.WELL], Ink.now[Ink.ACCENT], t)
        c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
        val r = h * (0.3f + 0.07f * t)
        val pull = h * 0.17f * (1f - abs(2 * t - 1f))
        val x = h / 2 + (w - h) * f.at.coerceIn(-0.05f, 1.05f)
        paint.color = Ink.mix(Ink.now[Ink.SOFT], Ink.now[Ink.ON], t)
        c.drawRoundRect(x - r - pull, h / 2 - r, x + r + pull, h / 2 + r, r, r, paint)
    }
}

/** The mark of a step: its number while it waits, a check drawn by the pen when it is done. */
@SuppressLint("ViewConstructor")
class Mark(c: Context, private val n: String, done: Boolean, private val base: Int = Ink.WELL) : View(c) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val f = Glide(this, if (done) 1f else 0f, 460)
    private val path = Path()
    private val part = Path()
    private val measure = PathMeasure()
    var done
        get() = f.goal == 1f
        set(x) { f.to(if (x) 1f else 0f); contentDescription = t(if (x) R.string.done else R.string.left_to_do) }

    init { contentDescription = t(if (done) R.string.done else R.string.left_to_do); Ink.skin(this) { invalidate() } }

    override fun onDraw(c: Canvas) {
        val s = width.toFloat()
        val pop = 1f + 0.12f * (1f - abs(2 * f.at - 1f))
        c.scale(pop, pop, s / 2, s / 2)
        fill.color = Ink.mix(Ink.now[base], Ink.now[Ink.ACCENT], f.at)
        c.drawCircle(s / 2, s / 2, s * 0.45f, fill)
        word.color = Ink.now[Ink.WARM]
        word.alpha = (255 * (1f - f.at)).toInt()
        word.textSize = s * 0.46f
        c.drawText(n, s / 2, s / 2 - (word.ascent() + word.descent()) / 2, word)
        if (f.at < 0.02f) return
        path.rewind()
        path.moveTo(s * 0.3f, s * 0.52f); path.lineTo(s * 0.45f, s * 0.66f); path.lineTo(s * 0.71f, s * 0.36f)
        measure.setPath(path, false)
        part.rewind()
        measure.getSegment(0f, measure.length * f.at, part, true)
        pen.color = Ink.now[Ink.ON]
        pen.strokeWidth = s * 0.085f
        c.drawPath(part, pen)
    }
}

/** The download as ink that runs along a groove; a light passes over it while bytes come. */
class Flow(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val part = Glide(this, 0f, 400)
    private val lit = Glide(this, 0f, 260)

    init { Ink.skin(this) { invalidate() } }

    fun show(f: Float, runs: Boolean) { part.to(f); lit.to(if (runs) 1f else 0f) }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val y = h / 2
        val w = width - h
        paint.strokeWidth = h
        paint.color = Ink.now[Ink.WELL]
        c.drawLine(y, y, y + w, y, paint)
        if (part.at <= 0f) return
        val end = y + w * part.at
        paint.color = Ink.mix(Ink.now[Ink.SOFT], Ink.now[Ink.ACCENT], lit.at)
        c.drawLine(y, y, end, y, paint)
        if (lit.at > 0f && isShown) {
            val t = (System.nanoTime() / 1_000_000 % 1500) / 1500f
            val x = y + (end - y) * t
            paint.color = Ink.now[Ink.ON]
            paint.alpha = (110 * lit.at * (1f - abs(2 * t - 1f))).toInt()
            c.drawLine(x, y, minOf(x + h * 3, end), y, paint)
            postInvalidateOnAnimation()
        }
    }
}

/** The app's mark: the drop that hangs on the edge. Its waves rise once when the page opens. */
class Logo(c: Context) : View(c) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; color = -1 }
    private val path = Path()
    private val up = Glide(this, 0f, 900, 2.2f)

    init {
        contentDescription = t(R.string.app_name)
        Ink.skin(this) { shade(); invalidate() }
        press { up.at = 0f; up.to(0f, false); up.to(1f) }
        isFocusable = false
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); postDelayed({ up.to(1f) }, 150) }
    override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { shade() }
    private fun shade() { if (height > 0) fill.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0xFF5C7DF2.toInt(), Ink.now[Ink.ACCENT], Shader.TileMode.CLAMP) }

    override fun onDraw(c: Canvas) {
        val u = height.toFloat()
        path.rewind()
        path.cubicTo(0f, u * 0.2f, u * 0.1f, u * 0.16f, u * 0.3f, u * 0.16f)
        path.cubicTo(u * 0.8f, u * 0.16f, u * 0.8f, u * 0.84f, u * 0.3f, u * 0.84f)
        path.cubicTo(u * 0.1f, u * 0.84f, 0f, u * 0.8f, 0f, u)
        path.close()
        c.drawPath(path, fill)
        bar.strokeWidth = u * 0.055f
        for (i in 0..2) {
            val h = u * TALL[i] * (0.15f + 0.85f * up.at)
            val x = u * (0.19f + i * 0.125f)
            c.drawLine(x, u / 2 - h, x, u / 2 + h, bar)
        }
    }
    private companion object { val TALL = floatArrayOf(0.09f, 0.17f, 0.11f) }
}

/** The cross of a clear key. */
class Cross(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    init { Ink.skin(this) { invalidate() } }
    override fun onDraw(c: Canvas) {
        val s = width.toFloat()
        p.color = Ink.now[Ink.WELL]
        c.drawCircle(s / 2, s / 2, s / 2, p)
        p.color = Ink.now[Ink.TEXT]
        p.strokeWidth = s * 0.06f
        c.drawLine(s * 0.35f, s * 0.35f, s * 0.65f, s * 0.65f, p)
        c.drawLine(s * 0.65f, s * 0.35f, s * 0.35f, s * 0.65f, p)
    }
}

/** Keeps the page readable on a wide screen: never wider than 560 dp, in the middle. */
class Narrow(c: Context) : FrameLayout(c) {
    override fun onMeasure(w: Int, h: Int) {
        val side = max(0, (MeasureSpec.getSize(w) - px(560f)) / 2)
        if (side != paddingLeft) setPadding(side, 0, side, 0)
        super.onMeasure(w, h)
    }
}

// --- short words for building a page --------------------------------------------------------------------------------

const val FILL = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.column(build: LinearLayout.() -> Unit) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; build() }
fun Context.row(build: LinearLayout.() -> Unit) = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; build() }

/** Adds [v]; sizes and margins in dp, [part] = its share of the space that is left. */
fun <T : View> LinearLayout.put(v: T, w: Int = WRAP, h: Int = WRAP, part: Float = 0f, left: Float = 0f, top: Float = 0f, right: Float = 0f, bottom: Float = 0f): T {
    fun s(x: Int) = if (x > 0) px(x.toFloat()) else x
    addView(v, LinearLayout.LayoutParams(if (part > 0 && orientation == LinearLayout.HORIZONTAL) 0 else s(w), s(h), part).apply { setMargins(px(left), px(top), px(right), px(bottom)) })
    return v
}

fun View.pad(x: Float, y: Float) = setPadding(px(x), px(y), px(x), px(y))

/** The way to the privacy policy: Google Play wants it inside the app too. */
fun LinearLayout.policy() = put(Say(context, t(R.string.policy), 13f, 500, Ink.ACCENT).apply {
    gravity = Gravity.CENTER
    minHeight = px(44f)
    role("Button")
    press { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://sajjad-majdi.github.io/nevis/privacy.html#" + if (Ui.fa) "fa" else "en"))) } }
}, FILL)
