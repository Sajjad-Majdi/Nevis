package com.sm.nevis

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView

/** A small line of text beside the button. It takes no touches, so the app under it stays usable. */
class Note(private val c: Context, private val wm: WindowManager) {
    private val dp = c.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val text = TextView(c).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(0xFFF1F4FF.toInt())
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = (230 * dp).toInt()
        setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
        background = GradientDrawable().apply { cornerRadius = 16 * dp; setColor(0xF21D2750.toInt()); setStroke(dp.toInt().coerceAtLeast(1), 0x40FFFFFF) }
        elevation = 4 * dp
        alpha = 0f
    }
    private val frame = FrameLayout(c).apply { clipChildren = false; clipToPadding = false }
    private val box = WindowManager.LayoutParams((250 * dp).toInt(), (120 * dp).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply {
        title = "Nevis note"
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        windowAnimations = 0
    }
    private var right = true
    private var on = false
    /** It shows the words of a turn that has no field to write in. */
    var live = false
        private set
    private val away = Runnable { hide() }

    init { frame.addView(text, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.RIGHT)) }

    fun move(right: Boolean, y: Float, x: Int) {
        this.right = right
        val side = if (right) Gravity.RIGHT else Gravity.LEFT
        box.gravity = Gravity.TOP or side
        box.x = x
        box.y = (y - box.height / 2f).toInt()
        (text.layoutParams as FrameLayout.LayoutParams).gravity = Gravity.CENTER_VERTICAL or side
        if (frame.isAttachedToWindow) wm.updateViewLayout(frame, box)
    }

    fun show(s: String, live: Boolean = false, dir: Int = Ui.dir) {
        text.textDirection = dir
        this.live = live
        // The newest words must be seen; Android itself cuts the start only of a single line.
        text.text = if (live && s.length > 84) "… " + s.takeLast(84).substringAfter(' ') else s
        main.removeCallbacks(away)
        if (!live) main.postDelayed(away, 2400)
        if (on) return
        on = true
        if (!frame.isAttachedToWindow) runCatching { wm.addView(frame, box) }
        text.animate().cancel()
        text.translationX = (if (right) 24 else -24) * dp
        text.scaleX = 0.85f
        text.scaleY = 0.85f
        text.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(1.1f)).withEndAction(null).start()
    }

    fun hide() {
        live = false
        main.removeCallbacks(away)
        if (!on) return
        on = false
        text.animate().alpha(0f).translationX((if (right) 16 else -16) * dp).setDuration(180).withEndAction { if (!on) remove() }.start()
    }

    fun remove() { on = false; live = false; main.removeCallbacks(away); text.animate().cancel(); if (frame.isAttachedToWindow) runCatching { wm.removeViewImmediate(frame) } }
}
