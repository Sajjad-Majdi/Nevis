package com.sm.nevis

import android.content.Context
import android.content.SharedPreferences

/** The few settings, one file. The service and the page live in one process, so both hear a change at once. */
object Prefs {
    private lateinit var p: SharedPreferences
    fun open(c: Context) { p = c.getSharedPreferences("nevis", Context.MODE_PRIVATE) }

    /** The button stays on screen also when no text field has the focus. */
    var always: Boolean
        get() = p.getBoolean("always", false)
        set(v) = p.edit().putBoolean("always", v).apply()
    /** Seconds of silence that end a turn. */
    var silence: Int
        get() = p.getInt("silence", 4)
        set(v) = p.edit().putInt("silence", v).apply()
    /** 0 small, 1 medium, 2 large. */
    var size: Int
        get() = p.getInt("size", 1)
        set(v) = p.edit().putInt("size", v).apply()
    /** Commas, full stops and question marks are written too. */
    var marks: Boolean
        get() = p.getBoolean("marks", true)
        set(v) = p.edit().putBoolean("marks", v).apply()
    var buzz: Boolean
        get() = p.getBoolean("buzz", true)
        set(v) = p.edit().putBoolean("buzz", v).apply()
    /** 0 as the phone, 1 light, 2 dark. */
    var theme: Int
        get() = p.getInt("theme", 0)
        set(v) = p.edit().putInt("theme", v).apply()

    /**
     * How far he is on the way through Android's lock: 0 the accessibility list was never opened, else the step to do
     * next. It moves on when a step's page is opened, because most phones do not tell an app about its own lock.
     */
    var way: Int
        get() = p.getInt("way", 0)
        set(v) = p.edit().putInt("way", v).apply()

    /** The version that the button has already told of. */
    var told: String
        get() = p.getString("told", "") ?: ""
        set(v) = p.edit().putString("told", v).apply()

    /** The button's place: the edge, and its centre as a part of the screen's height. */
    val right: Boolean get() = p.getBoolean("right", true)
    val height: Float get() = p.getFloat("height", 0.42f)
    fun place(right: Boolean, height: Float) = p.edit().putBoolean("right", right).putFloat("height", height).apply()

    fun hear(l: SharedPreferences.OnSharedPreferenceChangeListener) = p.registerOnSharedPreferenceChangeListener(l)
    fun forget(l: SharedPreferences.OnSharedPreferenceChangeListener) = p.unregisterOnSharedPreferenceChangeListener(l)
}
