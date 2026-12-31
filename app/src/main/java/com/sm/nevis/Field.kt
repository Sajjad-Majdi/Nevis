package com.sm.nevis

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout

/** The phone's own text field with everything it can do, a line that lights up with the focus, and a key that clears it. */
@SuppressLint("ViewConstructor")
class Field(c: Context, hint: String, many: Boolean, rtl: Boolean, change: (String) -> Unit = {}) : FrameLayout(c) {
    private var lit = 0f
    private val back = GradientDrawable().apply { cornerRadius = (if (many) 20 else 16) * c.dp }
    private val clear = Cross(c)
    val text = EditText(c).apply {
        this.hint = hint
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setLineSpacing(0f, 1.1f)
        val side = if (rtl) Gravity.RIGHT else Gravity.LEFT
        gravity = side or if (many) Gravity.TOP else Gravity.CENTER_VERTICAL
        textDirection = if (rtl) View.TEXT_DIRECTION_ANY_RTL else View.TEXT_DIRECTION_FIRST_STRONG_LTR
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or if (many) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        if (!many) imeOptions = EditorInfo.IME_ACTION_SEARCH
        background = null
        if (many) setPadding(px(16f), px(12f), px(16f), px(44f)) else setPadding(px(if (rtl) 46f else 16f), 0, px(if (rtl) 16f else 46f), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable) { clear.appear(s.isNotEmpty()); change(s.toString()) }
        })
        setOnFocusChangeListener { _, on ->
            ValueAnimator.ofFloat(lit, if (on) 1f else 0f).apply { duration = 220; addUpdateListener { lit = it.animatedValue as Float; paint() }; start() }
        }
    }

    init {
        background = back
        Ink.skin(this) {
            paint()
            text.setTextColor(Ink.now[Ink.TEXT])
            text.setHintTextColor(Ink.now[Ink.SOFT])
            val a = Ink.now[Ink.ACCENT]
            text.highlightColor = a and 0xFFFFFF or 0x4D000000
            for (d in listOf(text.textCursorDrawable, text.textSelectHandle, text.textSelectHandleLeft, text.textSelectHandleRight)) d?.setTint(a)
        }
        addView(text, LayoutParams(FILL, FILL))
        // The clear key stands on the side that lines end on.
        clear.visibility = View.INVISIBLE
        clear.contentDescription = t(R.string.clear)
        clear.role("Button")
        clear.press { text.text.clear() }
        val side = if (rtl) Gravity.LEFT else Gravity.RIGHT
        addView(clear, if (many) LayoutParams(px(34f), px(34f), Gravity.BOTTOM or side).apply { setMargins(px(9f), 0, px(9f), px(9f)) }
            else LayoutParams(px(30f), px(30f), Gravity.CENTER_VERTICAL or side).apply { setMargins(px(9f), 0, px(9f), 0) })
    }

    private fun paint() {
        back.setColor(Ink.now[Ink.CARD])
        back.setStroke(px(1f + lit), Ink.mix(Ink.now[Ink.LINE], Ink.now[Ink.ACCENT], lit))
    }
}
