package com.sm.nevis

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** The app's one page: the steps of the first start, and after them a sheet to try the button on and the settings. */
class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var stage: FrameLayout
    private var page: ViewGroup? = null
    private var home: Boolean? = null
    private var steps: Steps? = null
    private var fresh: Fresh? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ink.clear()
        Ink.go(dark(), false)
        Models.look(this)
        root = column {
            Ink.skin(this) { setBackgroundColor(Ink.now[Ink.PAGE]) }
            put(Narrow(context).apply {
                addView(row {
                    put(Logo(context), 34, 40)
                    put(Say(context, "نویس", 21f, 700), left = 10f)
                }, FrameLayout.LayoutParams(FILL, WRAP))
            }, FILL, top = 10f, bottom = 4f)
            stage = put(FrameLayout(context), FILL, 0, 1f)
        }
        setContentView(root)
        edges()
        bars()
        show()
    }

    // --- the window ---------------------------------------------------------------------------------------------

    private fun edges() {
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else @Suppress("DEPRECATION") { root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION }
        window.isNavigationBarContrastEnforced = false
        root.setOnApplyWindowInsetsListener { v, i ->
            if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                .let { v.setPadding(it.left, it.top, it.right, it.bottom) }
            else @Suppress("DEPRECATION") v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
            i
        }
    }

    private fun dark() = when (Prefs.theme) {
        1 -> false
        2 -> true
        else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }

    private fun bars() {
        val light = !dark()
        if (Build.VERSION.SDK_INT >= 30) {
            val both = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) both else 0, both)
        } else @Suppress("DEPRECATION") {
            val both = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            root.systemUiVisibility = if (light) root.systemUiVisibility or both else root.systemUiVisibility and both.inv()
        }
    }

    private fun theme() { Ink.go(dark(), true); bars() }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); theme() }

    // --- what the phone allows now ------------------------------------------------------------------------------

    /** Looked at again and again while the page is open, because it changes in other windows. */
    private val watch = object : Runnable {
        override fun run() { show(); main.postDelayed(this, 400) }
    }
    override fun onResume() { super.onResume(); main.post(watch) }
    override fun onPause() { super.onPause(); main.removeCallbacks(watch) }
    override fun onDestroy() {
        super.onDestroy()
        Models.onChange = null
        fresh?.quit()
        main.removeCallbacksAndMessages(null)
        if (isFinishing) Ink.clear()
    }

    private fun mic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Android's lock on accessibility for an app that came as a file ("restricted setting", Android 13+). */
    private enum class Lock { NONE, SHUT, SEEN, OPEN }
    private var silent = false

    /**
     * SHUT until he taps the grey row and sees Android's message, SEEN from then on (only now App info has the menu that
     * opens it), OPEN after that. Newer phones refuse to tell an app this (Android 17 does): then it counts as SHUT,
     * unless the app came from a store.
     */
    private fun lock(): Lock {
        if (Build.VERSION.SDK_INT < 33) return Lock.NONE
        val mode = if (silent) null else try {
            @Suppress("DEPRECATION")
            getSystemService(AppOpsManager::class.java).unsafeCheckOpRawNoThrow("android:access_restricted_settings", Process.myUid(), packageName)
        } catch (_: Exception) { silent = true; null }
        return when (mode) {
            AppOpsManager.MODE_ALLOWED -> Lock.OPEN
            AppOpsManager.MODE_IGNORED -> Lock.SEEN
            AppOpsManager.MODE_ERRORED -> Lock.SHUT
            else -> if (packageManager.getInstallSourceInfo(packageName).packageSource == PackageInstaller.PACKAGE_SOURCE_STORE) Lock.NONE else Lock.SHUT
        }
    }

    private var leaving = false

    /** The steps while something is missing, else the page itself. */
    private fun show() {
        val model = Models.present(this)
        val mic = mic()
        val on = NevisService.live != null
        val ready = model && mic && on
        steps?.done(model, mic, on, lock())
        if (home == ready || leaving) return
        if (home == false) {
            // The last check is drawn before the page changes.
            leaving = true
            main.postDelayed({ leaving = false; swap(true) }, 750)
        } else {
            swap(ready)
            steps?.done(model, mic, on, lock())
        }
    }

    private fun swap(toHome: Boolean) {
        val first = home == null
        home = toHome
        val old = page
        val list = column { pad(16f, 6f) }
        steps = if (toHome) null else Steps(list)
        if (toHome) { Models.onChange = null; root.keepScreenOn = false; home(list) }
        val new = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(Narrow(context).apply { addView(list, FrameLayout.LayoutParams(FILL, WRAP)) }, FrameLayout.LayoutParams(FILL, WRAP))
        }
        page = new
        stage.addView(new, FrameLayout.LayoutParams(FILL, FILL))
        // The cards come up one after the other, like lines that are written.
        for (i in 0 until list.childCount) list.getChildAt(i).run {
            alpha = 0f
            translationY = px(if (first) 14f else 26f).toFloat()
            animate().alpha(1f).translationY(0f).setStartDelay(60L * i).setDuration(340).setInterpolator(DecelerateInterpolator(1.8f)).start()
        }
        old?.animate()?.alpha(0f)?.setDuration(160)?.withEndAction { Ink.forget(old); stage.removeView(old) }?.start()
    }

    /** What is added, removed or resized next glides to its place. */
    private fun smooth() {
        val r = page ?: return
        if (r.isLaidOut) TransitionManager.beginDelayedTransition(r, TransitionSet().addTransition(Fade()).addTransition(ChangeBounds()).setDuration(240)
            .setInterpolator(DecelerateInterpolator(1.6f)))
        main.removeCallbacks(settle)
        main.postDelayed(settle, 320)
    }

    /** A glide that is cut off by the next one leaves views where it stopped: at the end everything is laid out afresh. */
    private val settle = Runnable { page?.let { fresh(it); it.requestLayout() } }
    private fun fresh(v: View) {
        v.forceLayout()
        if (v is ViewGroup) for (i in 0 until v.childCount) fresh(v.getChildAt(i))
    }

    private fun card(build: LinearLayout.() -> Unit) = column { pad(14f, 14f); round(this, 20f, Ink.CARD, Ink.LINE); build() }

    // --- the first start ----------------------------------------------------------------------------------------

    private inner class Step(n: String, title: String, about: String, act: String, click: () -> Unit) {
        val mark = Mark(this@MainActivity, n, false)
        val key = Key(this@MainActivity, act, true, click)
        val more = column {}
        val head = row {
                put(mark, 32, 32)
                put(column {
                    put(Say(context, title, 16f, 700), FILL)
                    put(Say(context, about, 13f, tone = Ink.SOFT), FILL, top = 1f)
                }, 0, part = 1f, left = 10f, right = 14f)
                put(key)
            }
        val card = card {
            put(head, FILL)
            put(more, FILL)
        }
        var done = false
            set(x) {
                if (field == x) return
                field = x
                mark.done = x
                smooth()
                key.visibility = if (x) View.GONE else View.VISIBLE
                more.visibility = if (x) View.GONE else View.VISIBLE
            }
    }

    /** One step of the guide: large, with its own key, and lit while it is the one to do now. */
    private inner class Stair(n: String, title: String, about: String, act: String, click: () -> Unit) {
        private val mark = Mark(this@MainActivity, n, false, Ink.CARD)
        private val key = Key(this@MainActivity, act, false, click)
        private val back = GradientDrawable().apply { cornerRadius = 16 * dp }
        val view = column {
            pad(12f, 12f)
            background = back
            put(row {
                put(mark, 36, 36)
                put(column {
                    put(Say(context, title, 16f, 700), FILL)
                    put(Say(context, about, 14f, tone = Ink.SOFT), FILL, top = 2f)
                }, 0, part = 1f, left = 10f)
            }, FILL)
            put(key, FILL, top = 10f)
        }
        private var lit = 0f
        private var now = false

        init { Ink.skin(view) { paint() } }

        private fun paint() {
            back.setColor(Ink.now[Ink.WELL])
            back.setStroke(view.px(1f + lit), Ink.mix(Ink.now[Ink.WELL], Ink.now[Ink.ACCENT], lit))
        }

        fun show(done: Boolean, turn: Boolean) {
            if (done != mark.done) { mark.done = done; smooth(); key.visibility = if (done) View.GONE else View.VISIBLE }
            if (turn == now) return
            now = turn
            key.strong = turn
            ValueAnimator.ofFloat(lit, if (turn) 1f else 0f).apply { duration = 260; addUpdateListener { lit = it.animatedValue as Float; paint() }; start() }
        }
    }

    private inner class Steps(list: LinearLayout) {
        private val model = Step("۱", "مدل فارسی", "${mega(Models.total)} مگابایت، فقط یک بار", "دریافت") {
            if (Models.state.running) Models.pause() else Models.start(this@MainActivity)
        }
        private val flow = Flow(this@MainActivity)
        private val size = Say(this@MainActivity, "", 13f, tone = Ink.SOFT, side = Gravity.LEFT)
        private val speed = Say(this@MainActivity, "", 13f, tone = Ink.SOFT)
        private val wait = column {
            put(flow, FILL, 8, top = 12f)
            put(row { put(size, 0, part = 1f); put(speed) }, FILL, top = 5f)
        }
        private val fault = Say(this@MainActivity, "", 13f, tone = Ink.WARM)

        private val mic = Step("۲", "میکروفون", "صدا در گوشی می‌ماند", "اجازه") { ask() }
        private val service = Step("۳", "دسترس‌پذیری", "برای نوشتن در همه برنامه‌ها", "روشن کردن") { services(1) }

        /** The way through Android's lock. Its words are the ones that the phone shows. */
        private val one = Stair("۱", "روی «نویس» خاکستری بزنید", "پیامی باز می‌شود، آن را ببندید", "باز کردن فهرست") { services(2) }
        private val two = Stair("۲", "قفل «حالت محدود» را باز کنید",
            "سه نقطه بالای صفحه، بعد «اجازه دادن به تنظیمات محدودشده»\nسه نقطه نیست؟ اول قدم ۱", "اطلاعات برنامه") { Prefs.way = 3; info() }
        private val three = Stair("۳", "«نویس» را روشن کنید", "هنوز خاکستری است؟ اول قدم ۱ و ۲", "روشن کردن") { services(3) }
        private val guide = column {
            put(Say(context, "اندروید «نویس» را قفل کرده است", 18f, 700), FILL)
            put(Say(context, "در فهرست نوشته است: با تنظیم «حالت محدود» کنترل می‌شود", 14f, tone = Ink.WARM), FILL, top = 2f)
            for (s in listOf(one, two, three)) put(s.view, FILL, top = 10f)
        }

        init {
            for (v in listOf(wait, fault, guide)) v.visibility = View.GONE
            model.more.put(wait, FILL)
            model.more.put(fault, FILL, top = 8f)
            service.more.put(guide, FILL)
            for (s in listOf(model, mic, service)) list.put(s.card, FILL, bottom = 12f)
            Models.onChange = ::load
            load()
        }

        fun done(m: Boolean, r: Boolean, s: Boolean, lock: Lock) {
            model.done = m
            mic.done = r
            service.done = s
            val locked = !s && lock != Lock.NONE && (lock == Lock.SEEN || Prefs.way > 0)
            if (locked != (guide.visibility == View.VISIBLE)) {
                smooth()
                guide.visibility = if (locked) View.VISIBLE else View.GONE
                service.head.visibility = if (locked) View.GONE else View.VISIBLE
                if (locked) main.postDelayed({ (page as? ScrollView)?.smoothScrollTo(0, service.card.top) }, 360)
            }
            if (!locked) return
            // Ticks only for what the phone itself says; the light follows it, or else the way he went.
            val next = when (lock) { Lock.OPEN -> 3; Lock.SEEN -> 2; else -> Prefs.way }
            one.show(lock == Lock.SEEN || lock == Lock.OPEN, next == 1)
            two.show(lock == Lock.OPEN, next == 2)
            three.show(false, next == 3)
        }

        private fun load() {
            val s = Models.state
            val begun = s.done > 0 || s.running
            root.keepScreenOn = s.running
            model.key.change(if (s.running) "ایست" else if (begun) "ادامه" else "دریافت")
            model.key.strong = !s.running
            if (begun != (wait.visibility == View.VISIBLE) || (s.failed != null) != (fault.visibility == View.VISIBLE)) smooth()
            wait.visibility = if (begun) View.VISIBLE else View.GONE
            fault.visibility = if (s.failed != null) View.VISIBLE else View.GONE
            flow.show((s.done.toFloat() / Models.total).coerceIn(0f, 1f), s.running)
            size.text = "${mega(s.done, 1)} از ${mega(Models.total)} مگابایت"
            speed.text = if (s.running && s.speed > 0) "${mega(s.speed, 1)} مگابایت در ثانیه" else ""
            when (s.failed) {
                Models.Why.SPACE -> fault.text = "حافظه گوشی پر است. ۹۰ مگابایت جا لازم است"
                Models.Why.DAMAGED -> fault.text = "فایل ناقص رسید و پاک شد. دوباره دریافت کنید"
                Models.Why.NET -> fault.text = "اتصال برقرار نشد. دریافت از همین‌جا ادامه پیدا می‌کند"
                null -> {}
            }
        }

        fun refused() = mic.key.change("تنظیمات")
    }

    private fun mega(bytes: Long, places: Int = 0) = String.format(java.util.Locale.ROOT, "%.${places}f", bytes / 1e6)
        .map { if (it in '0'..'9') '۰' + (it - '0') else '٫' }.joinToString("")

    private var asked = 0L
    private var refused = false

    private fun ask() {
        if (refused) return info()
        asked = SystemClock.elapsedRealtime()
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        // A phone that will not ask again answers at once; a person needs longer.
        if (!mic() && SystemClock.elapsedRealtime() - asked < 400 && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            refused = true
            steps?.refused()
        }
    }

    private fun info() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    /** The list of accessibility services, on the row of this app where the phone knows how. */
    private fun services(next: Int) {
        Prefs.way = next
        val me = ComponentName(this, NevisService::class.java).flattenToString()
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) }))
    }

    // --- the page after that ------------------------------------------------------------------------------------

    private fun home(list: LinearLayout) = list.run {
        val f = Fresh(this@MainActivity, ::smooth) { (page as? ScrollView)?.smoothScrollTo(0, 0) }
        fresh = f
        put(f.card, FILL, bottom = 12f)
        main.postDelayed({ f.start() }, 900)
        put(paper(), FILL, 168, bottom = 12f)
        put(card {
            pad(14f, 8f)
            pick("نمایش دکمه", listOf("هنگام نوشتن", "همیشه"), if (Prefs.always) 1 else 0) { Prefs.always = it == 1 }
            pick("اندازه دکمه", listOf("کوچک", "متوسط", "بزرگ"), Prefs.size) { Prefs.size = it }
            val waits = listOf(2, 4, 8)
            pick("پایان با سکوت", listOf("۲ ثانیه", "۴ ثانیه", "۸ ثانیه"), waits.indexOf(Prefs.silence).coerceAtLeast(0)) { Prefs.silence = waits[it] }
            pick("پوسته", listOf("گوشی", "روشن", "تیره"), Prefs.theme) { Prefs.theme = it; theme() }
        }, FILL, bottom = 12f)
        put(card {
            pad(14f, 4f)
            switch("نقطه و ویرگول", Prefs.marks) { Prefs.marks = it }
            switch("لرزش هنگام شروع و پایان", Prefs.buzz) { Prefs.buzz = it }
            switch("خبر نسخه تازه", News.open(context).auto) { News.auto = it }
            f.check(this)
        }, FILL, bottom = 16f)
    }

    private fun LinearLayout.pick(name: String, words: List<String>, chosen: Int, onPick: (Int) -> Unit) = put(row {
        put(Say(context, name, 14f, 500, side = Gravity.LEFT), 0, part = 1f, right = 8f)
        put(Choice(context, words, chosen, onPick), 218, 38)
    }, FILL, top = 6f, bottom = 6f)

    private fun LinearLayout.switch(name: String, on: Boolean, onChange: (Boolean) -> Unit) = put(row {
        val t = Toggle(context, on)
        put(Say(context, name, 14f, 500, side = Gravity.LEFT), 0, part = 1f)
        put(t, 46, 27)
        contentDescription = name
        role("Switch") { t.on }
        press { t.on = !t.on; onChange(t.on) }
    }, FILL, 50)

    /** A sheet to try the button on: the phone's own text field, with everything it can do. */
    private fun paper() = FrameLayout(this).apply {
        val back = GradientDrawable().apply { cornerRadius = 20 * dp }
        background = back
        var lit = 0f
        val clear = Cross(context)
        val text = EditText(context).apply {
            id = R.id.paper
            hint = "اینجا بزنید، بعد دکمه کنار صفحه را بزنید و حرف بزنید"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setLineSpacing(0f, 1.1f)
            gravity = Gravity.TOP or Gravity.RIGHT
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = null
            setPadding(px(16f), px(12f), px(16f), px(44f))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable) = clear.appear(s.isNotEmpty())
            })
        }
        fun paint() {
            back.setColor(Ink.now[Ink.CARD])
            back.setStroke(px(1f + lit), Ink.mix(Ink.now[Ink.LINE], Ink.now[Ink.ACCENT], lit))
        }
        text.setOnFocusChangeListener { _, on ->
            ValueAnimator.ofFloat(lit, if (on) 1f else 0f).apply { duration = 220; addUpdateListener { lit = it.animatedValue as Float; paint() }; start() }
        }
        Ink.skin(this) {
            paint()
            text.setTextColor(Ink.now[Ink.TEXT])
            text.setHintTextColor(Ink.now[Ink.SOFT])
            val a = Ink.now[Ink.ACCENT]
            text.highlightColor = a and 0xFFFFFF or 0x4D000000
            for (d in listOf(text.textCursorDrawable, text.textSelectHandle, text.textSelectHandleLeft, text.textSelectHandleRight)) d?.setTint(a)
        }
        addView(text, FrameLayout.LayoutParams(FILL, FILL))
        // The clear key stands on the side that Persian lines end on.
        clear.visibility = View.INVISIBLE
        clear.contentDescription = "پاک کردن"
        clear.role("Button")
        clear.press { text.text.clear() }
        addView(clear, FrameLayout.LayoutParams(px(34f), px(34f), Gravity.BOTTOM or Gravity.LEFT).apply { setMargins(px(9f), 0, 0, px(9f)) })
    }
}
