package com.sm.nevis

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import kotlin.math.abs

/**
 * Holds the button over every app and runs a turn: tap, speak, the text appears in the field, tap again. As an
 * accessibility service it needs no overlay permission, may use the microphone beside the open app, and can write.
 */
class NevisService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var ear: Ear
    private lateinit var pen: Pen
    private lateinit var drop: DropView
    private lateinit var note: Note
    private lateinit var badge: Badge
    private var up = false

    // --- life ---------------------------------------------------------------------------------------------------

    override fun onServiceConnected() {
        live = this
        if (allowed) wake()
    }

    /** The yes in the app counts, not the switch alone: before it nothing is read and no button is there. */
    private val allowed get() = Prefs.agreed
    val awake get() = up

    fun wake() {
        if (up || !allowed) return
        wm = getSystemService(WindowManager::class.java)
        ear = Ear(this)
        pen = Pen(this)
        drop = DropView(this, { ear.level }, ::settled)
        note = Note(this, wm)
        badge = Badge(this, wm, ::next).apply { still { still() } }
        drop.contentDescription = t(R.string.drop_about)
        drop.role("Button")
        drop.onFrame = { if (dragging) carry() }
        drop.setOnClickListener { tap() }
        drop.setOnTouchListener(::touch)
        up = true
        size()
        look()
        wm.addView(drop, box)
        Prefs.hear(prefs)
        registerReceiver(dark, IntentFilter(Intent.ACTION_SCREEN_OFF))
        changed()
        Log.i("Nevis", "service on")
    }

    private val prefs = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "size") { size(); place(true) }
        if (key == "always") changed()
        if (key == "lang" || key == "langs") mark()
        if (key == "ui") drop.contentDescription = t(R.string.drop_about)
    }

    /** Nobody dictates to a dark screen, and no word is shown over the lock screen. */
    private val dark = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            again = false
            if (drop.mode == DropView.Mode.LIVE) { turn?.stop(); drop.mode = DropView.Mode.BUSY }
            note.hide()
            changed()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (live === this) live = null
        if (!up) return
        up = false
        Prefs.forget(prefs)
        unregisterReceiver(dark)
        again = false
        turn?.drop()
        turn = null
        quiet(false)
        ear.shutdown()
        pen.close()
        main.removeCallbacksAndMessages(null)
        runCatching { wm.removeViewImmediate(drop) }
        note.remove()
        badge.remove()
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        Ui.look()
        if (up) main.post { if (!up) return@post; drop.contentDescription = t(R.string.drop_about); size(); look(); place(false) }
    }

    // --- when the button is there -------------------------------------------------------------------------------

    /** A text field has the focus, as the input connection says it (Android 13+) or as the windows show it. */
    private var typed = false
    private var seen = false
    private var secret = false

    @TargetApi(33)
    private inner class Field : InputMethod(this) {
        override fun onStartInput(e: EditorInfo, restarting: Boolean) {
            super.onStartInput(e, restarting)
            if (!allowed) return
            if (!restarting) Pen.starts++
            if (BuildConfig.DEBUG) Log.i("Nevis", "start input ${e.packageName} type=${e.inputType} again=$restarting")
            typed = Pen.isText(e)
            secret = typed && Pen.isSecret(e)
            if (typed) seen = false
            changed()
        }
        override fun onFinishInput() {
            super.onFinishInput()
            if (!allowed) return
            Pen.starts++
            typed = false
            secret = false
            changed()
        }
    }

    @TargetApi(33)
    override fun onCreateInputMethod(): InputMethod = Field()

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (!up) return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) keys()
        main.removeCallbacks(search)
        main.postDelayed(search, 80)
    }

    private val search = Runnable {
        if (!up) return@Runnable
        if (typed) { seen = false; changed() } else pen.look { field, pass ->
            if (up && !typed) { seen = field; secret = pass; changed() }
        }
    }

    private val show = Runnable {
        if (!up) return@Runnable
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val on = turn != null || !locked && !secret && (Prefs.always || typed || seen)
        mark(on)
        if (on == drop.wanted) return@Runnable
        if (on) { drop.visibility = View.VISIBLE; keys(); place(false) }
        drop.show(on)
    }

    /** The mark with the language, while the button is there and more than one language is ready. */
    private fun mark(on: Boolean = drop.wanted) {
        if (!up) return
        badge.show(if (on && !dragging && Models.spoken(this).size > 1) Langs[Prefs.lang] else null)
    }

    /** The next language. In the middle of a turn the words so far are written, and it goes on in the new one. */
    private fun next() {
        val l = Models.spoken(this)
        if (l.size < 2) return mark()
        Prefs.lang = l[(l.indexOf(Prefs.lang) + 1) % l.size]
        buzz(HapticFeedbackConstants.CLOCK_TICK)
        if (drop.mode == DropView.Mode.LIVE) { again = true; turn?.stop(); drop.mode = DropView.Mode.BUSY }
        else if (turn == null) note.show(Langs[Prefs.lang].let { it.name })
    }
    private var again = false

    /** A focus that only hops from field to field must not make the button blink. */
    private fun changed() {
        main.removeCallbacks(show)
        main.postDelayed(show, if (typed || seen) 40 else 220)
    }

    private fun settled() {
        if (drop.gone && turn == null) drop.visibility = View.GONE
        if (drop.resting) place(false)
    }

    // --- where the button is ------------------------------------------------------------------------------------

    private val box = WindowManager.LayoutParams(0, 0, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        title = "Nevis"
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        windowAnimations = 0
        still()
    }
    /** The screen without its bars, and the top of the keyboard (0 = closed). */
    private val area = Rect()
    private var wide = 0
    private var tall = 0
    private var keyboard = 0
    private var y = 0f
    private var gap = 0f
    private var slide: ValueAnimator? = null

    private fun size() { drop.r = resources.displayMetrics.density * floatArrayOf(19f, 23f, 28f)[Prefs.size.coerceIn(0, 2)] }

    private fun look() {
        if (Build.VERSION.SDK_INT >= 30) {
            val m = wm.maximumWindowMetrics
            val i = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            wide = m.bounds.width()
            tall = m.bounds.height()
            area.set(i.left, i.top, wide - i.right, tall - i.bottom)
        } else {
            val d = DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(it) }
            val s = DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getMetrics(it) }
            wide = d.widthPixels
            tall = d.heightPixels
            // Android 10 puts the navigation bar on the left when the phone lies on its other side.
            @Suppress("DEPRECATION") val left = if (wm.defaultDisplay.rotation == Surface.ROTATION_270) d.widthPixels - s.widthPixels else 0
            area.set(left, (24 * d.density).toInt(), left + s.widthPixels, s.heightPixels)
        }
        drop.right = Prefs.right
    }

    private fun keys() {
        val r = Rect()
        val k = runCatching { windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrNull()
        k?.getBoundsInScreen(r)
        val top = if (k == null || r.height() < 60 * resources.displayMetrics.density) 0 else r.top
        if (top != keyboard) { keyboard = top; place(true) }
    }

    /** The height the button should have now: its own place, or just over the keyboard. */
    private fun goal(at: Float = tall * Prefs.height): Float {
        val half = drop.r * 1.5f
        val bottom = if (keyboard > 0) minOf(keyboard, area.bottom) else area.bottom
        return at.coerceIn(area.top + half, (bottom - half).coerceAtLeast(area.top + half))
    }

    private fun place(soft: Boolean) {
        if (!up || dragging) return
        val to = goal()
        if (!soft || drop.visibility != View.VISIBLE || abs(to - y) < 1 || !ValueAnimator.areAnimatorsEnabled()) {
            if (slide == null) { y = to; gap = 0f }
            put()
        } else glide(to, 0f)
    }

    private fun glide(toY: Float, toGap: Float) {
        slide.also { slide = null }?.cancel()
        val fromY = y
        val fromGap = gap
        slide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener {
                val f = it.animatedValue as Float
                y = fromY + (toY - fromY) * f
                gap = fromGap + (toGap - fromGap) * f
                put()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { if (slide === a) { slide = null; drop.dragged = false; if (abs(goal() - y) > 1) place(true) } }
            })
            start()
        }
    }

    /** The window as it must be now. It is small while the button rests, so that it covers little of the app. */
    private fun put() {
        if (!up) return
        val (w, h) = if (drop.resting && slide == null && !dragging) drop.small() else drop.big()
        val x = (if (drop.right) area.right - w - gap else area.left + gap).toInt()
        val top = (y - h / 2f).toInt()
        if (box.x == x && box.y == top && box.width == w && box.height == h) return
        box.x = x; box.y = top; box.width = w; box.height = h
        if (drop.isAttachedToWindow) wm.updateViewLayout(drop, box)
        drop.systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
        val edge = 20 * resources.displayMetrics.density + gap
        // Over the button; under it where the screen ends.
        val away = drop.r * 1.35f + 22 * resources.displayMetrics.density
        badge.move(if (drop.right) area.right - edge else area.left + edge, if (y - away - drop.r > area.top) y - away else y + away)
        note.move(drop.right, y, (if (drop.right) wide - area.right else area.left) + (drop.fullReach + drop.r * 1.35f).toInt())
    }

    // --- the finger ---------------------------------------------------------------------------------------------

    private var dragging = false
    private var fx = 0f
    private var fy = 0f
    private var downX = 0f
    private var downY = 0f
    private var grip = 0f

    @SuppressLint("ClickableViewAccessibility")
    private fun touch(v: View, e: MotionEvent): Boolean {
        fx = e.rawX
        fy = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = fx; downY = fy; grip = y - fy; drop.held = true }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && maxOf(abs(fx - downX), abs(fy - downY)) > ViewConfiguration.get(this).scaledTouchSlop) {
                    slide?.let { slide = null; it.cancel() }
                    dragging = true
                    drop.dragged = true
                    mark()
                    buzz(HapticFeedbackConstants.CLOCK_TICK)
                }
                if (dragging) carry()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                drop.held = false
                if (dragging) release() else if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
            }
        }
        return true
    }

    /** The drop's centre stays under the finger, also while it still swells out of the edge. */
    private fun carry() {
        y = goal(fy + grip)
        gap = (if (drop.right) area.right - fx else fx - area.left).coerceAtLeast(0f) - drop.reach()
        put()
    }

    private fun release() {
        val toRight = fx > (area.left + area.right) / 2f
        if (toRight != drop.right) {
            drop.right = toRight
            gap = (if (toRight) area.right - fx else fx - area.left) - drop.reach()
        }
        if (tall > 0) Prefs.place(toRight, y / tall)
        dragging = false
        glide(y, 0f)
        mark()
    }

    // --- a turn -------------------------------------------------------------------------------------------------

    private var turn: Ear.Turn? = null
    private val sleep = Runnable { if (up) ear.close() }
    private val rest = Runnable { if (up && turn == null) drop.mode = DropView.Mode.REST }

    private fun tap() {
        val t = turn
        when {
            t == null -> begin()
            drop.mode == DropView.Mode.LIVE -> { t.stop(); drop.mode = DropView.Mode.BUSY; buzz(HapticFeedbackConstants.CLOCK_TICK) }
        }
    }

    private fun begin() {
        if (!Models.present(this) || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        main.removeCallbacks(sleep)
        main.removeCallbacks(rest)
        note.hide()
        val g = Langs[Prefs.lang]
        val t = Ear.Turn(g.code)
        turn = t
        drop.mode = DropView.Mode.LIVE
        place(false)
        buzz(HapticFeedbackConstants.LONG_PRESS)
        quiet(true)
        pen.begin(g.tight)
        val marks = Prefs.marks
        val silence = Prefs.silence * 1000L
        Thread({
            ear.listen(t, silence, object : Ear.Hearer {
                override fun partial(text: String) {
                    val clean = Words.clean(text, marks, g.code == "fa")
                    if (clean.isNotEmpty()) main.post { if (turn === t && !t.drop) pen.live(clean) { wrote(t, it, clean) } }
                }
                override fun end(text: String?) { main.post { if (turn === t) over(t, text?.let { Words.clean(it, marks, g.code == "fa") }) } }
            })
        }, "mic").start()
    }

    /** What became of a piece of live text. */
    private fun wrote(t: Ear.Turn, r: Pen.Result, text: String) {
        if (!up || turn !== t) return
        when (r) {
            Pen.Result.WRITTEN -> if (note.live) note.hide()
            Pen.Result.NO_FIELD -> if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) note.show(text, live = true, dir = if (Langs[t.lang].rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR)
            Pen.Result.SECRET -> { t.drop(); note.show(t(R.string.note_secret)) }
            // The user writes on or has sent the text: the turn ends here, its words are kept in the clipboard.
            Pen.Result.MOVED -> { t.stop(); if (drop.mode == DropView.Mode.LIVE) drop.mode = DropView.Mode.BUSY }
        }
    }

    private fun over(t: Ear.Turn, text: String?) {
        if (!up) return
        quiet(false)
        if (drop.mode == DropView.Mode.LIVE) drop.mode = DropView.Mode.BUSY
        if (text.isNullOrEmpty()) {
            if (text == null) { again = false; note.show(t(R.string.note_no_ear)); buzz(HapticFeedbackConstants.LONG_PRESS) }
            else if (!t.drop) note.show(t(R.string.note_nothing))
            done(DropView.Mode.REST)
            return
        }
        pen.end(text) { r ->
            if (!up) return@end
            when (r) {
                Pen.Result.NO_FIELD, Pen.Result.MOVED -> note.show(t(R.string.note_copied))
                Pen.Result.SECRET -> note.show(t(R.string.note_secret))
                else -> if (note.live) note.hide()
            }
            done(if (r == Pen.Result.SECRET) DropView.Mode.REST else DropView.Mode.DONE)
        }
    }

    private fun done(m: DropView.Mode) {
        if (!up) return
        turn = null
        drop.mode = m
        if (m == DropView.Mode.DONE) { buzz(HapticFeedbackConstants.CLOCK_TICK); main.postDelayed(rest, 900) }
        main.postDelayed(sleep, IDLE)
        if (again) { again = false; begin(); return }
        changed()
    }

    /** Music stops while the microphone listens. */
    private fun quiet(on: Boolean) {
        val am = getSystemService(AudioManager::class.java)
        if (on) am.requestAudioFocus(focus) else am.abandonAudioFocusRequest(focus)
    }
    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener({ c ->
                if (up && (c == AudioManager.AUDIOFOCUS_LOSS || c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) && drop.mode == DropView.Mode.LIVE) {
                    again = false; turn?.stop(); drop.mode = DropView.Mode.BUSY
                }
            }, main)
            .build()
    }

    /** The button is moved by its own hand; the system's glide after every new place would only lag behind. */
    private fun WindowManager.LayoutParams.still() {
        if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
        else runCatching {
            val f = javaClass.getField("privateFlags")
            f.setInt(this, f.getInt(this) or 0x40) // PRIVATE_FLAG_NO_MOVE_ANIMATION
        }
    }

    private fun buzz(kind: Int) { if (Prefs.buzz) drop.performHapticFeedback(kind) }

    companion object {
        /** The running service; null while it is off in the phone's settings. */
        @Volatile var live: NevisService? = null
            private set
        /** The model leaves the memory after three quiet minutes. */
        private const val IDLE = 180_000L
    }
}
