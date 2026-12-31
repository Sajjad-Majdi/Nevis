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
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** The app's one page: the steps of the first start, and after them a sheet to try the button on and the settings. */
class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var stage: FrameLayout
    private var page: ViewGroup? = null
    /** What the page is now: the question for the language, the steps, or the page after them. */
    private enum class Kind { ASK, STEPS, HOME }
    private var kind: Kind? = null
    private var stepsFor = ""
    private lateinit var name: Say
    private var steps: Steps? = null
    private var prompted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ink.go(dark(), false)
        Ui.look()
        root = column {
            Ink.skin(this) { setBackgroundColor(Ink.now[Ink.PAGE]) }
            put(Narrow(context).apply {
                addView(row {
                    put(Logo(context), 34, 40)
                    name = put(Say(context, t(R.string.app_name), 21f, 700), left = 10f)
                }, FrameLayout.LayoutParams(FILL, WRAP))
            }, FILL, top = 10f, bottom = 4f)
            stage = put(FrameLayout(context), FILL, 0, 1f)
        }
        setContentView(root)
        edges()
        bars()
        look()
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

    /** Another language of the page: everything on it is written anew. */
    private fun word(which: Int) {
        Prefs.ui = which
        val before = Ui.fa
        Ui.look()
        if (before == Ui.fa) return
        name.change(t(R.string.app_name))
        kind?.let { swap(it) }
        look()
    }

    // --- what the phone allows now ------------------------------------------------------------------------------

    /** Looked at again and again while the page is open, because it changes in other windows. */
    private val watch = object : Runnable {
        override fun run() { look(); main.postDelayed(this, 400) }
    }
    override fun onResume() { super.onResume(); main.post(watch) }
    override fun onPause() { super.onPause(); main.removeCallbacks(watch) }
    override fun onStop() { super.onStop(); if (consent == null) prompted = false }
    override fun onDestroy() {
        super.onDestroy()
        Models.onChange = null
        main.removeCallbacksAndMessages(null)
        Ink.forget(this)
    }

    private fun mic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Android's lock on accessibility for an app that came as a file ("restricted setting", Android 13+). */
    private enum class Lock { NONE, SHUT, SEEN, OPEN }
    private var silent = false
    private val fromStore by lazy {
        Build.VERSION.SDK_INT >= 33 && runCatching {
            packageManager.getInstallSourceInfo(packageName).packageSource == PackageInstaller.PACKAGE_SOURCE_STORE
        }.getOrDefault(false)
    }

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
            else -> if (fromStore) Lock.NONE else Lock.SHUT
        }
    }

    private var leaving = false

    /** Asks for the language first; then the steps while something is missing, else the page itself. */
    private fun look() {
        if (consent != null || tongues != null || leaving) return
        val lang = Prefs.lang
        val model = Models.present(this)
        val mic = mic()
        val on = NevisService.live?.awake == true
        if (steps != null) steps?.done(model, mic, on, lock())
        val to = if (lang.isEmpty()) Kind.ASK else if (model && mic && on) Kind.HOME else Kind.STEPS
        val same = kind == to && (to != Kind.STEPS || stepsFor == lang)
        if (!same) {
            if (kind == Kind.STEPS && to == Kind.HOME) {
                // The last check is drawn before the page changes.
                leaving = true
                main.postDelayed({ leaving = false; if (consent == null && tongues == null) swap(to) }, 750)
                return
            }
            swap(to)
            if (steps != null) steps?.done(model, mic, on, lock())
        }
        // Service is already switched on (for example after an update from versionCode 3), waiting only for consent.
        if (to == Kind.STEPS && NevisService.live != null && !Prefs.agreed && !prompted) {
            prompted = true
            ask { NevisService.live?.wake(); look() }
        }
    }

    private fun swap(to: Kind) {
        val first = kind == null
        kind = to
        val old = page
        val list = column { pad(16f, 6f) }
        Models.onChange = null
        root.keepScreenOn = false
        steps = null
        when (to) {
            Kind.ASK -> question(list)
            Kind.STEPS -> { stepsFor = Prefs.lang; steps = Steps(list) }
            Kind.HOME -> home(list)
        }
        val new = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(Narrow(context).apply { addView(list, FrameLayout.LayoutParams(FILL, WRAP)) }, FrameLayout.LayoutParams(FILL, WRAP))
        }
        page = new
        stage.addView(new, 0, FrameLayout.LayoutParams(FILL, FILL))
        // The cards come up one after the other, like lines that are written.
        for (i in 0 until list.childCount) list.getChildAt(i).run {
            alpha = 0f
            translationY = px(if (first) 14f else 26f).toFloat()
            animate().alpha(1f).translationY(0f).setStartDelay(60L * i).setDuration(340).setInterpolator(DecelerateInterpolator(1.8f)).start()
        }
        old?.animate()?.alpha(0f)?.setDuration(160)?.withEndAction { Ink.forget(old); stage.removeView(old) }?.start()
    }

    private var tongues: Tongues? = null
    private fun languages() {
        if (tongues == null) tongues = Tongues(this, stage) { tongues = null; if (kind == Kind.HOME && Models.present(this)) swap(Kind.HOME); look() }
    }

    // --- the question at the very first start -------------------------------------------------------------------

    /** The likely languages on top, so that nobody dictates in a language he never saw chosen. */
    private fun question(list: LinearLayout) = list.run {
        put(Choice(context, listOf("فارسی", "English"), if (Ui.fa) 0 else 1) { i -> main.postDelayed({ word(if (i == 0) 1 else 2) }, 220) }, 200, 38, top = 6f, bottom = 20f)
            .let { (it.layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL }
        put(Say(context, t(R.string.ask_title), 22f, 700), FILL)
        put(Say(context, t(R.string.ask_about), 14f, tone = Ink.SOFT), FILL, top = 2f, bottom = 14f)
        Langs.likely(context).forEachIndexed { i, code ->
            val g = Langs[code]
            fun go() { Prefs.speak(code); look() }
            put(card {
                round(this, 20f, Ink.CARD, if (i == 0) Ink.ACCENT else Ink.LINE)
                put(row {
                    put(column {
                        put(Say(context, g.name, 18f, 700), FILL)
                        put(Say(context, Tongues.about(g), 13f, tone = Ink.SOFT), FILL)
                    }, 0, part = 1f, right = 14f)
                    put(Key(context, t(R.string.choose), i == 0) { go() })
                }, FILL)
                press { go() }
            }, FILL, bottom = 10f)
        }
        put(Key(context, t(R.string.all_languages), false) { languages() }, FILL, top = 4f, bottom = 12f)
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

    private inner class Step(number: String, title: String, about: String, act: String, click: () -> Unit) {
        val mark = Mark(this@MainActivity, Ui.digits(number), false)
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
    private inner class Stair(number: String, title: String, about: String, act: String, click: () -> Unit) {
        private val mark = Mark(this@MainActivity, Ui.digits(number), false, Ink.CARD)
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
        private val lang = Prefs.lang
        private val pack = Models.pack(this@MainActivity, lang)
        private val wire = Models.wire(this@MainActivity, pack)
        private val model = Step("1", t(R.string.step_model, if (lang == "fa" && Ui.fa) "فارسی" else Langs[lang].called(Ui.locale)), t(R.string.step_model_about, Ui.mega(wire)), t(R.string.get)) {
            if (Models.state.running && Models.state.pack === pack) Models.pause() else Models.start(this@MainActivity, pack, lang)
        }
        private val flow = Flow(this@MainActivity)
        private val size = Say(this@MainActivity, "", 13f, tone = Ink.SOFT, side = Gravity.LEFT)
        private val speed = Say(this@MainActivity, "", 13f, tone = Ink.SOFT)
        private val wait = column {
            put(flow, FILL, 8, top = 12f)
            put(row { put(size, 0, part = 1f); put(speed) }, FILL, top = 5f)
        }
        private val fault = Say(this@MainActivity, "", 13f, tone = Ink.WARM)

        private val mic = Step("2", t(R.string.step_mic), t(R.string.step_mic_about), t(R.string.allow)) { ask() }
        private val service = Step("3", t(R.string.step_service), t(R.string.step_service_about), t(R.string.turn_on)) { services(1) }

        /** The way through Android's lock. Its words are the ones that the phone shows. */
        private val one = Stair("1", t(R.string.lock_1), t(R.string.lock_1_about), t(R.string.lock_1_key)) { services(2) }
        private val two = Stair("2", t(R.string.lock_2), t(R.string.lock_2_about), t(R.string.lock_2_key)) { Prefs.way = 3; info() }
        private val three = Stair("3", t(R.string.lock_3), t(R.string.lock_3_about), t(R.string.turn_on)) { services(3) }
        private val guide = column {
            put(Say(context, t(R.string.lock_title), 18f, 700), FILL)
            put(Say(context, t(R.string.lock_about), 14f, tone = Ink.WARM), FILL, top = 2f)
            for (s in listOf(one, two, three)) put(s.view, FILL, top = 10f)
        }

        init {
            for (v in listOf(wait, fault, guide)) v.visibility = View.GONE
            list.put(row {
                put(Say(context, t(R.string.speech_language), 14f, 500, side = Gravity.LEFT), 0, part = 1f, left = 14f)
                put(Key(context, Langs[lang].name, false) { languages() })
            }, FILL, bottom = 12f)
            model.more.put(wait, FILL)
            model.more.put(fault, FILL, top = 8f)
            service.more.put(guide, FILL)
            for (s in listOf(model, mic, service)) list.put(s.card, FILL, bottom = 12f)
            Models.look(this@MainActivity, pack)
            Models.onChange = ::load
            load()
        }

        fun done(m: Boolean, r: Boolean, s: Boolean, lock: Lock) {
            model.done = m
            mic.done = r
            service.done = s
            val locked = !s && NevisService.live == null && lock != Lock.NONE && (lock == Lock.SEEN || Prefs.way > 0)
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
            Models.look(this@MainActivity, pack)
            val s = Models.state.takeIf { it.pack === pack } ?: Models.State(false, pack, 0, wire, 0, null)
            val begun = s.done > 0 || s.running
            root.keepScreenOn = s.running
            model.key.change(t(if (s.running) R.string.stop else if (begun) R.string.go_on else R.string.get))
            model.key.strong = !s.running
            if (begun != (wait.visibility == View.VISIBLE) || (s.failed != null) != (fault.visibility == View.VISIBLE)) smooth()
            wait.visibility = if (begun) View.VISIBLE else View.GONE
            fault.visibility = if (s.failed != null) View.VISIBLE else View.GONE
            flow.show((s.done.toFloat() / s.total.coerceAtLeast(1)).coerceIn(0f, 1f), s.running)
            size.text = t(R.string.so_far, Ui.mega(s.done, 1), Ui.mega(s.total))
            speed.text = if (s.running && s.speed > 0) t(R.string.speed, Ui.mega(s.speed, 1)) else ""
            s.failed?.let { fault.text = Tongues.why(it, pack) }
        }

        fun refused() = mic.key.change(t(R.string.settings))
    }

    private var asked = 0L
    private var refused = false

    private fun ask() {
        if (refused) return info()
        asked = SystemClock.elapsedRealtime()
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        // A phone that will not ask again answers at once; a person needs longer.
        if (results.isNotEmpty() && !mic() && SystemClock.elapsedRealtime() - asked < 400 && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            refused = true
            steps?.refused()
        }
    }

    private fun info() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    /** The list of accessibility services, on the row of this app where the phone knows how. */
    private fun services(next: Int) {
        if (!Prefs.agreed) return ask { services(next) }
        // Switched on in the phone's settings before the yes: it only waits for it.
        NevisService.live?.let { it.wake(); return }
        Prefs.way = next
        val me = ComponentName(this, NevisService::class.java).flattenToString()
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) }))
    }

    private var consent: Consent? = null
    /** What the service reads and what for. After a no everything stays as it was, and the next try asks again. */
    private fun ask(then: () -> Unit) {
        if (consent == null) consent = Consent(this, stage) { yes ->
            consent = null
            if (yes) { Prefs.agreed = true; then() }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { (tongues ?: consent)?.leave() ?: @Suppress("DEPRECATION") super.onBackPressed() }

    // --- the page after that ------------------------------------------------------------------------------------

    private fun home(list: LinearLayout) = list.run {
        put(Field(context, t(R.string.paper_hint), true, Langs[Prefs.lang].rtl).apply { text.id = R.id.paper }, FILL, 168, bottom = 12f)
        put(card {
            pad(14f, 8f)
            put(row {
                put(Say(context, t(R.string.speech_language), 14f, 500, side = Gravity.LEFT), 0, part = 1f, right = 8f)
                put(Key(context, Langs[Prefs.lang].name, false) { languages() })
            }, FILL, top = 6f, bottom = 6f)
            pick(R.string.show_button, R.array.show_button, if (Prefs.always) 1 else 0) { Prefs.always = it == 1 }
            pick(R.string.size, R.array.size, Prefs.size) { Prefs.size = it }
            val waits = listOf(2, 4, 8)
            pick(R.string.silence, R.array.silence, waits.indexOf(Prefs.silence).coerceAtLeast(0)) { Prefs.silence = waits[it] }
            pick(R.string.theme, R.array.theme, Prefs.theme) { Prefs.theme = it; theme() }
            pick(R.string.page_language, listOf(Ui.res.getStringArray(R.array.theme)[0], "فارسی", "English"), Prefs.ui) { i -> main.postDelayed({ word(i) }, 220) }
        }, FILL, bottom = 12f)
        put(card {
            pad(14f, 4f)
            switch(t(R.string.marks), Prefs.marks) { Prefs.marks = it }
            switch(t(R.string.buzz), Prefs.buzz) { Prefs.buzz = it }
        }, FILL, bottom = 6f)
        policy()
    }

    private fun LinearLayout.pick(name: Int, words: Int, chosen: Int, onPick: (Int) -> Unit) = pick(name, Ui.res.getStringArray(words).toList(), chosen, onPick)
    private fun LinearLayout.pick(name: Int, words: List<String>, chosen: Int, onPick: (Int) -> Unit) = put(row {
        put(Say(context, t(name), 14f, 500, side = Gravity.LEFT), 0, part = 1f, right = 8f)
        put(Choice(context, words, chosen, onPick), 218, 38)
    }, FILL, top = 6f, bottom = 6f)

    private fun LinearLayout.switch(name: String, on: Boolean, onChange: (Boolean) -> Unit) = put(row {
        val t = Toggle(context, on)
        minimumHeight = px(50f)
        put(Say(context, name, 14f, 500, side = Gravity.LEFT), 0, part = 1f, right = 8f)
        put(t, 46, 27)
        contentDescription = name
        role("Switch") { t.on }
        press { t.on = !t.on; onChange(t.on) }
    }, FILL, WRAP)
}
