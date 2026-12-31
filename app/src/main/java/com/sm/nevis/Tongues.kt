package com.sm.nevis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.transition.TransitionManager
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ScrollView
import java.text.Collator

/** All languages to speak in: search, fetch, choose; and the packs on this phone, with their size and a key to delete them. */
class Tongues(a: MainActivity, stage: FrameLayout, private val closed: () -> Unit) : Over(a, stage) {
    /** Before the first model is here a tap only chooses; the first page fetches. */
    private val only = !Models.present(a)
    private val rows = ArrayList<Row>()
    private val list = a.column {}
    private val packs = a.column {}
    private val none = Say(a, t(R.string.none_found), 14f, tone = Ink.SOFT).apply { visibility = View.GONE }
    private val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(context.column { put(packs, FILL); put(none, FILL, top = 8f); put(list, FILL) }) }
    private val find = Field(a, t(R.string.search), false, Ui.fa) { filter(it) }
    private val heard = Models.onChange
    private var asked: String? = Models.target.takeIf { Models.state.running || Models.state.failed != null }
    private var ran = Models.state.running

    init {
        rise(a.column {
            pad(16f, 2f)
            put(context.row {
                put(Arrow(context).apply { contentDescription = t(R.string.back); role("Button"); press { leave() } }, 40, 40)
                put(Say(context, t(R.string.speech_language), 19f, 700), 0, part = 1f, left = 6f, right = 6f)
            }, FILL)
            put(find, FILL, 48, top = 6f, bottom = 10f)
            put(scroll, FILL, 0, 1f)
        })
        val first = (Prefs.langs + Langs.likely(a)).distinct()
        val order = Collator.getInstance(Ui.locale)
        val rest = Langs.all.filter { it.code !in first }.map { it to it.called(Ui.locale) }.sortedWith { x, y -> order.compare(x.second, y.second) }.map { it.first }
        val all = first.map(Langs::get) + rest
        // The first screenful now, the others once the sheet stands still.
        add(all.take(12))
        view.postDelayed({ add(all.drop(12)) }, 340)
        Models.onChange = { change() }
        stock()
    }

    private fun add(l: List<Tongue>) {
        if (!open) return
        val here = here()
        for (g in l) Row(g).also { rows += it; it.show(here); list.put(it.view, FILL, bottom = 8f) }
        if (find.text.text.isNotEmpty()) filter(find.text.text.toString())
    }

    override fun leave() {
        if (!sink()) return
        Models.onChange = heard
        a.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
        closed()
        if (Models.onChange === heard) heard?.invoke()
    }

    private fun here() = if (Models.hasVad(a)) Langs.packs.filter { Models.has(a, it) } else emptyList()

    private fun change() {
        val s = Models.state
        val here = here()
        if (ran != s.running) { ran = s.running; stock() }
        for (r in rows) r.show(here)
        // What was asked for is here and spoken now: nothing is left to do.
        if (!s.running && asked != null && Prefs.lang == asked && Models.present(a)) { asked = null; view.postDelayed({ leave() }, 700) }
    }

    private fun filter(q: String) {
        val w = q.trim().lowercase(java.util.Locale.ROOT).replace('ي', 'ی').replace('ك', 'ک')
        TransitionManager.beginDelayedTransition(scroll, android.transition.Fade().setDuration(140))
        var n = 0
        for (r in rows) { val on = w.isEmpty() || w in r.g.words; r.view.visibility = if (on) View.VISIBLE else View.GONE; if (on) n++ }
        packs.visibility = if (w.isEmpty()) View.VISIBLE else View.GONE
        none.visibility = if (n == 0) View.VISIBLE else View.GONE
        scroll.scrollTo(0, 0)
    }

    /** The packs on this phone, whole or begun. */
    private fun stock() {
        val l = Langs.packs.filter { Models.has(a, it) || Models.begun(a, it) > 0 && !(Models.state.running && Models.state.pack === it) }
        if (packs.isLaidOut) TransitionManager.beginDelayedTransition(scroll)
        for (i in 0 until packs.childCount) Ink.forget(packs.getChildAt(i))
        packs.removeAllViews()
        if (l.isEmpty() || only) return
        packs.put(a.column {
            pad(14f, 10f)
            round(this, 18f, Ink.CARD, Ink.LINE)
            put(Say(context, t(R.string.on_phone), 14f, 700, Ink.ACCENT), FILL)
            for (p in l) put(context.row {
                val whole = Models.has(context, p)
                val size = Ui.mega(if (whole) p.size else Models.begun(context, p))
                put(context.column {
                    put(Say(context, p.langs.joinToString(" · ") { Langs[it].name }, 14f, 500).apply { maxLines = 2 }, FILL)
                    put(Say(context, t(if (whole) R.string.mb else R.string.mb_part, size), 13f, tone = Ink.SOFT), FILL)
                }, 0, part = 1f, right = 12f)
                var sure = false
                lateinit var key: Key
                key = Key(context, t(R.string.delete), false) {
                    if (sure) { Models.delete(a, p); stock(); here().let { h -> rows.forEach { it.show(h) } } }
                    else { sure = true; key.strong = true; key.change(t(R.string.delete_sure)); key.postDelayed({ sure = false; key.strong = false; key.change(t(R.string.delete)) }, 3500) }
                }
                put(key)
            }, FILL, top = 8f)
        }, FILL, bottom = 12f)
    }

    private inner class Row(val g: Tongue) {
        private val sub = Say(a, "", 13f, tone = Ink.SOFT)
        private val key = Key(a, "", false) { act() }
        val view = a.row {
            pad(14f, 8f)
            round(this, 16f, Ink.CARD, Ink.LINE)
            put(context.column {
                put(Say(context, g.name, 16f, 700), FILL)
                put(sub, FILL)
            }, 0, part = 1f, right = 12f)
            put(key)
        }
        private val about = about(g)
        private var pack = Langs.pack(g.code)
        private var ready = false

        fun show(here: List<Pack>) {
            pack = here.firstOrNull { g.code in it.langs } ?: Langs.pack(g.code)
            ready = pack in here
            val s = Models.state
            val focus = asked ?: Models.target
            val mine = s.pack === pack && (s.running || focus != null && focus in pack.langs)
            val now = ready && Prefs.lang == g.code
            key.strong = now || mine && s.running && focus == g.code
            val word = when {
                now -> t(R.string.in_use)
                ready -> t(R.string.use)
                only -> t(R.string.choose)
                mine && s.running -> Ui.digits("${(s.done * 100 / s.total.coerceAtLeast(1)).toInt()}%")
                else -> t(R.string.get_mb, Ui.mega(Models.wire(a, pack) - Models.begun(a, pack)))
            }
            if (mine && s.running) key.snap(word) else key.change(word)
            sub.change(if (mine && s.failed != null && focus == g.code) why(s.failed, pack) else about)
        }

        private fun act() {
            when {
                ready || only -> {
                    if (only && Models.state.running) {
                        if (Models.state.pack === pack) Models.start(a, pack, g.code) else Models.pause()
                    }
                    Prefs.speak(g.code); leave()
                }
                Models.state.running && Models.state.pack === pack -> Models.pause()
                else -> { asked = g.code; Models.start(a, pack, g.code) }
            }
        }
    }

    companion object {
        /** Its name as the page's language says it, and what is to know of it. */
        fun about(g: Tongue) = g.called(Ui.locale) + when { g.early -> t(R.string.early); g.code == "fa" -> t(R.string.with_english); else -> "" }
        fun why(w: Models.Why, p: Pack) = when (w) {
            Models.Why.SPACE -> t(R.string.fault_space, Ui.mega(p.wire + p.size + 12_000_000))
            Models.Why.DAMAGED -> t(R.string.fault_damaged)
            Models.Why.NET -> t(R.string.fault_net)
        }
    }
}

/** The way back, drawn. */
class Arrow(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    init { Ink.skin(this) { invalidate() } }
    override fun onDraw(c: Canvas) {
        val s = width.toFloat()
        p.color = Ink.now[Ink.TEXT]
        p.strokeWidth = s * 0.055f
        c.drawLine(s * 0.28f, s * 0.5f, s * 0.72f, s * 0.5f, p)
        c.drawLine(s * 0.28f, s * 0.5f, s * 0.46f, s * 0.32f, p)
        c.drawLine(s * 0.28f, s * 0.5f, s * 0.46f, s * 0.68f, p)
    }
}
