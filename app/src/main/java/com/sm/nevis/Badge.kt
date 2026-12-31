package com.sm.nevis

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView

/** The small mark over the button with the language that is heard now. It is there only when several are ready; a tap goes on to the next. */
@SuppressLint("ViewConstructor")
class Badge(private val c: Context, private val wm: WindowManager, next: () -> Unit) {
    private val dp = c.resources.displayMetrics.density
    private val text = TextView(c).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFF1F4FF.toInt())
        gravity = Gravity.CENTER
        includeFontPadding = false
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xF21D2750.toInt()); setStroke(dp.toInt().coerceAtLeast(1), 0x66FFFFFF) }
        role("Button")
        press(next)
        alpha = 0f
    }
    private val size = (44 * dp).toInt()
    private val frame = FrameLayout(c).apply { addView(text, FrameLayout.LayoutParams((32 * dp).toInt(), (32 * dp).toInt(), Gravity.CENTER)) }
    private val box = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply {
        title = "Nevis language"
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        windowAnimations = 0
    }
    private var on = false

    fun still(f: WindowManager.LayoutParams.() -> Unit) = box.f()

    /** Its middle on the screen. */
    fun move(x: Float, y: Float) {
        val l = (x - size / 2f).toInt(); val t = (y - size / 2f).toInt()
        if (box.x == l && box.y == t) return
        box.x = l; box.y = t
        if (frame.isAttachedToWindow) wm.updateViewLayout(frame, box)
    }

    fun show(g: Tongue?) {
        if (g != null) {
            text.contentDescription = g.name
            if (text.text.toString() != g.short) {
                if (on) text.animate().scaleX(0.6f).scaleY(0.6f).setDuration(80).withEndAction { text.text = g.short; pop() }.start() else text.text = g.short
            }
        }
        val want = g != null
        if (want == on) return
        on = want
        text.animate().cancel()
        if (want) {
            if (!frame.isAttachedToWindow) runCatching { wm.addView(frame, box) }
            text.scaleX = 0.5f; text.scaleY = 0.5f
            pop()
        } else text.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(150).withEndAction { if (!on) remove() }.start()
    }
    private fun pop() = text.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(1.8f)).withEndAction(null).start()

    fun remove() { on = false; text.animate().cancel(); text.alpha = 0f; if (frame.isAttachedToWindow) runCatching { wm.removeViewImmediate(frame) } }
}
