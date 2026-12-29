package com.sm.nevis

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Tells of a newer version: a card on top of the page, and two rows in the settings. */
class Fresh(private val a: MainActivity, private val smooth: () -> Unit, private val top: () -> Unit) {
    private val title = Say(a, "", 16f, 700)
    private val line = Say(a, "", 13f, tone = Ink.SOFT)
    private val words = Say(a, "", 14f)
    private val flow = Flow(a)
    private val later = Key(a, "بعدا", false) { smooth(); News.later() }
    private val go = Key(a, "دریافت") { if (!News.act(a)) { broken = true; show(); broken = false } }
    private var broken = false
    private val keys = a.row { put(later, 0, part = 1f, right = 10f); put(go, 0, part = 1.5f) }
    val card = a.column {
        pad(14f, 14f); round(this, 20f, Ink.CARD, Ink.ACCENT)
        put(title, FILL)
        put(line, FILL, top = 1f)
        put(words, FILL, top = 8f)
        put(flow, FILL, 8, top = 12f)
        // The key that matters is on the right, under the thumb.
        put(keys, FILL, top = 12f)
        visibility = View.GONE
    }

    /** After the page has come up. */
    fun start() {
        News.open(a).seen = { show() }
        show()
        News.look(false) { show() }
    }
    fun quit() { News.seen = null }

    private val name get() = if (News.version.isEmpty()) "نسخه تازه" else "نسخه " + digits(News.version)
    private fun mega(n: Float) = digits(String.format(java.util.Locale.ROOT, "%.1f", n / 1e6f))
    private fun digits(s: String) = s.map { if (it in '0'..'9') '۰' + (it - '0') else if (it == '.') '٫' else it }.joinToString("")

    fun show() {
        val s = News.state
        val on = News.wanted
        if (on != (card.visibility == View.VISIBLE)) { smooth(); card.visibility = if (on) View.VISIBLE else View.GONE; if (on) card.alpha = 1f }
        row?.invoke()
        if (s == News.NONE) return
        val busy = s == News.LOADING
        title.change("$name «نویس» آمده است")
        val all = mega(News.bytes.toFloat())
        val say = when {
            broken -> if (News.MARKET) "صفحه مایکت باز نشد" else "نصب‌کننده باز نشد"
            News.MARKET -> "به‌روزرسانی در مایکت آماده است"
            busy -> mega(News.part * News.bytes) + " از " + all + " مگابایت"
            s == News.READY -> "فایل بررسی شد و آماده نصب است"
            s == News.FAILED -> when (News.fault) { News.ROOM -> "حافظه گوشی پر است"; News.WRONG -> "فایل درست نبود و پاک شد"; else -> "دریافت کامل نشد" }
            else -> "حجم $all مگابایت"
        }
        if (busy) line.text = say else line.change(say)
        val run = busy || s == News.READY || News.part > 0f && s == News.FOUND
        seen(words, News.words.isNotEmpty()); seen(flow, run); seen(later, !busy)
        words.text = News.words
        flow.show(if (s == News.READY) 1f else News.part, busy)
        go.strong = !busy
        go.change(when {
            News.MARKET -> "باز کردن مایکت"
            busy -> "ایست"
            s == News.READY -> "نصب"
            s == News.FAILED -> "دوباره"
            News.part > 0f -> "ادامه"
            else -> "دریافت"
        })
    }
    private fun seen(v: View, on: Boolean) { if (on != (v.visibility == View.VISIBLE)) { smooth(); v.visibility = if (on) View.VISIBLE else View.GONE } }

    private var row: (() -> Unit)? = null
    /** The row that asks now. It shows the version that is here, and then what came out. */
    fun check(l: LinearLayout) {
        val say = Say(a, "نسخه " + digits(BuildConfig.VERSION_NAME), 13f, tone = Ink.SOFT, side = Gravity.LEFT)
        row = { if (News.state != News.NONE) say.change("$name آمده است") }
        l.put(a.row {
            put(Say(context, "بررسی نسخه تازه", 14f, 500, side = Gravity.LEFT), 0, part = 1f)
            put(say)
            role("Button")
            press {
                say.change("در حال بررسی")
                News.open(a).look(true) { r ->
                    if (r == News.NEWER) { show(); say.change("$name آمده است"); top() }
                    else say.change(if (r == News.LATEST) "تازه‌ترین نسخه را دارید" else "اتصال برقرار نشد")
                }
            }
        }, FILL, 50)
    }
}
