package com.sm.nevis

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.view.Gravity
import android.view.View
import java.util.Locale

/**
 * The language of the page and of the notes beside the button: Persian on a Persian phone, else English, or the one chosen
 * in the settings. It has its own resources, so a change needs no new start of the page.
 */
@SuppressLint("StaticFieldLeak")
object Ui {
    lateinit var res: Resources
        private set
    private lateinit var app: Context
    var fa = false
        private set
    val locale: Locale get() = if (fa) Locale("fa") else Locale.ENGLISH
    /** The side a line begins on. */
    val side get() = if (fa) Gravity.RIGHT else Gravity.LEFT
    val dir get() = if (fa) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR

    fun open(c: Context) { app = c; look() }
    fun look() {
        fa = when (Prefs.ui) { 1 -> true; 2 -> false; else -> Resources.getSystem().configuration.locales[0].language == "fa" }
        res = app.createConfigurationContext(Configuration().apply { setLocale(locale) }).resources
    }

    fun digits(s: String) = if (!fa) s else s.map { if (it in '0'..'9') '۰' + (it - '0') else if (it == '.') '٫' else it }.joinToString("")
    fun mega(bytes: Long, places: Int = 0) = digits(String.format(Locale.ROOT, "%.${places}f", bytes / 1e6))
}

/** A text of the page. */
fun t(id: Int, vararg a: Any): String = if (a.isEmpty()) Ui.res.getString(id) else Ui.res.getString(id, *a)
