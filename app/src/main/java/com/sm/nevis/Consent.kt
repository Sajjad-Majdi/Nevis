package com.sm.nevis

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView

/**
 * Says what the accessibility service reads, what for, and where it goes, before the phone's page for it is opened. Only the
 * yes key is a yes; the no key and "back" are a no, and the next try asks again. Its texts (consent_...) must stay true to
 * NevisService and Pen.
 */
class Consent(a: MainActivity, stage: FrameLayout, private val answer: (Boolean) -> Unit) : Over(a, stage) {
    init {
        rise(a.column {
            pad(16f, 6f)
            put(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(text()) }, FILL, 0, 1f)
            // The key that matters is on the right, under the thumb.
            put(context.row {
                put(Key(context, t(R.string.consent_no), false) { close(false) }, 0, part = 1f, right = 10f)
                put(Key(context, t(R.string.consent_yes)) { close(true) }, 0, part = 1.5f)
            }, FILL, top = 12f, bottom = 8f)
        })
    }

    override fun leave() = close(false)
    private fun close(agreed: Boolean) { if (sink()) answer(agreed) }

    private fun text() = a.column {
        put(Say(context, t(R.string.consent_title), 20f, 700), FILL)
        put(Say(context, t(R.string.consent_intro), 14f, tone = Ink.SOFT), FILL, top = 4f)
        for ((head, lines) in listOf(R.string.consent_read to R.array.consent_read, R.string.consent_use to R.array.consent_use, R.string.consent_goes to R.array.consent_goes)) put(context.column {
            pad(14f, 10f)
            round(this, 18f, Ink.CARD, Ink.LINE)
            put(Say(context, t(head), 14f, 700, Ink.ACCENT), FILL)
            for (s in Ui.res.getStringArray(lines)) put(context.row {
                gravity = Gravity.TOP
                val line = Say(context, s, 14f)
                if (Ui.fa) { put(line, 0, part = 1f, right = 8f); put(Dot(context), 6, 20) } else { put(Dot(context), 6, 20); put(line, 0, part = 1f, left = 8f) }
            }, FILL, top = 5f)
        }, FILL, top = 10f)
        put(Say(context, t(R.string.consent_end), 13f, tone = Ink.SOFT), FILL, top = 10f)
        policy()
    }

    @SuppressLint("ViewConstructor")
    private class Dot(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { Ink.skin(this) { invalidate() } }
        override fun onDraw(c: Canvas) { p.color = Ink.now[Ink.ACCENT]; c.drawCircle(width / 2f, height * 0.56f, width * 0.42f, p) }
    }
}
