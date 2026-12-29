package com.sm.nevis

import android.app.Activity
import android.content.Context
import com.sm.update.Update
import java.io.File

/** News of a newer version. This is the copy of Sajjad Store: it fetches, checks and hands over its own updates. */
object News {
    const val MARKET = false
    const val NONE = Update.NONE; const val FOUND = Update.FOUND; const val LOADING = Update.LOADING; const val READY = Update.READY; const val FAILED = Update.FAILED
    const val ROOM = Update.ROOM; const val WRONG = Update.WRONG
    const val NEWER = Update.NEWER; const val LATEST = Update.LATEST

    private var u: Update? = null
    /** Told of every change, on the main thread. */
    var seen: (() -> Unit)? = null

    fun open(c: Context): News {
        if (u == null) u = Update.of(c, "nevis").also { n ->
            // Test builds only: another address in place of the store.
            if (BuildConfig.DEBUG || BuildConfig.PROBE) File(c.filesDir, "update.to").takeIf { it.exists() }?.let { n.practice(it.readText().trim()) }
            n.watch { seen?.invoke() }
        }
        return this
    }

    val state get() = u?.state() ?: NONE
    val fault get() = u?.fault() ?: 0
    val part get() = u?.part() ?: 0f
    val version: String get() = u?.found()?.version ?: ""
    val bytes get() = u?.found()?.bytes ?: 0L
    val words: String get() = u?.found()?.fa ?: ""
    /** There is one, and it was not put off. */
    val wanted get() = u?.notice() == true
    var auto
        get() = u?.auto() != false
        set(v) { u?.auto(v) }

    fun later() { u?.later() }
    fun look(hand: Boolean, end: (Int) -> Unit) { u?.look(hand) { end(it) } }

    /** What the one key does now. False: the phone has no installer for it. */
    fun act(a: Activity): Boolean {
        val n = u ?: return true
        when (n.state()) { READY -> return n.install(a); LOADING -> n.stop(); FOUND, FAILED -> n.load() }
        return true
    }
}
