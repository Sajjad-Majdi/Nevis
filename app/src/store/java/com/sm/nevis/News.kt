package com.sm.nevis

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * News of a newer version. This is the copy for Myket: it only tells that Myket has one and opens its page there; nothing is
 * downloaded or installed by the app. The list of Sajjad Store is asked at most once a day. Myket is some days behind the
 * store, so only the entry's own field counts: "myket": {"code": 7, "version": "1.1"}. Without it nothing is said.
 */
object News {
    const val MARKET = true
    const val NONE = 0; const val FOUND = 1; const val LOADING = 2; const val READY = 3; const val FAILED = 4
    const val ROOM = 2; const val WRONG = 3
    const val NEWER = 1; const val LATEST = 0; private const val SILENT = -1
    private const val DAY = 24 * 3600_000L

    private var kept: SharedPreferences? = null
    private var store = listOf("https://sajjad-store.ource--ode.workers.dev", "https://sajjad-majdi.github.io/store")
    private val main = Handler(Looper.getMainLooper())
    private val waiting = ArrayList<(Int) -> Unit>()
    private var asking = false
    private var byHand = false
    /** Told of every change, on the main thread. */
    var seen: (() -> Unit)? = null

    fun open(c: Context): News {
        if (kept == null) {
            kept = c.applicationContext.getSharedPreferences("update", 0)
            // Test builds only: another address in place of the store.
            if (BuildConfig.DEBUG || BuildConfig.PROBE) File(c.filesDir, "update.to").takeIf { it.exists() }?.let { store = listOf(it.readText().trim()) }
        }
        return this
    }

    private val code get() = kept?.getLong("code", 0) ?: 0
    val state get() = if (code > BuildConfig.VERSION_CODE) FOUND else NONE
    val fault get() = 0
    val part get() = 0f
    val version: String get() = kept?.getString("version", "") ?: ""
    val bytes get() = 0L
    val words: String get() = kept?.getString("words", "") ?: ""
    /** There is one, and it was not put off. */
    val wanted get() = state == FOUND && kept?.getLong("later", 0) != code
    var auto
        get() = kept?.getBoolean("auto", true) != false
        set(v) { kept?.edit()?.putBoolean("auto", v)?.apply() }

    fun later() { kept?.edit()?.putLong("later", code)?.apply(); seen?.invoke() }

    fun look(hand: Boolean, end: (Int) -> Unit) {
        val k = kept ?: return
        val now = System.currentTimeMillis()
        if (!hand && (!auto || now - k.getLong("asked", 0) in 0 until DAY)) { end(if (state == NONE) SILENT else NEWER); return }
        waiting += end
        byHand = byHand || hand
        if (asking) return
        asking = true
        Thread({
            val f = store.firstNotNullOfOrNull { s -> runCatching { find(read("$s/apps.json")) }.getOrNull() }
            main.post {
                asking = false
                if (f != null) {
                    val e = k.edit().putLong("asked", now).putLong("code", f.code).putString("version", f.version).putString("words", f.words)
                    if (byHand) e.remove("later")
                    e.apply()
                    seen?.invoke()
                }
                byHand = false
                val r = if (f == null) SILENT else if (state == NONE) LATEST else NEWER
                waiting.toList().also { waiting.clear() }.forEach { it(r) }
            }
        }, "news").start()
    }

    private class Found(val code: Long, val version: String, val words: String)

    private fun find(list: String): Found {
        val apps = JSONObject(list).getJSONArray("apps")
        val a = (0 until apps.length()).firstNotNullOfOrNull { i -> apps.optJSONObject(i)?.takeIf { it.optString("id") == "nevis" } }
        val m = a?.optJSONObject("myket") ?: return Found(0, "", "")
        val v = m.optString("version").takeIf { it.matches(Regex("\\d{1,6}(\\.\\d{1,6}){0,4}")) } ?: ""
        // The words of the list belong to the store's version, which may be newer than the one on Myket.
        val news = if (v.isNotEmpty() && v == a.optString("version")) a.optJSONObject("news")?.optJSONArray("fa") else null
        val words = (0 until minOf(2, news?.length() ?: 0)).map { news!!.optString(it).replace(Regex("\\s+"), " ").trim().take(120) }.filter { it.isNotEmpty() }
        return Found(m.optLong("code"), v, words.joinToString("\n"))
    }

    private fun read(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000; c.readTimeout = 20_000; c.useCaches = false
        c.setRequestProperty("User-Agent", "SmUpdate/1")
        try {
            if (c.responseCode != 200) throw IOException("answer ${c.responseCode}")
            val out = ByteArrayOutputStream()
            val end = System.nanoTime() + 60_000_000_000L
            c.inputStream.use { s ->
                val b = ByteArray(16384)
                while (true) { val n = s.read(b); if (n <= 0) break; out.write(b, 0, n); if (out.size() > 400_000 || System.nanoTime() > end) throw IOException("too long") }
            }
            return out.toString("UTF-8")
        } finally { c.disconnect() }
    }

    /** Opens the app's page in Myket, or on its site when Myket is not there. */
    fun act(a: Activity): Boolean {
        val id = BuildConfig.APPLICATION_ID
        for (i in listOf(Intent(Intent.ACTION_VIEW, Uri.parse("myket://details?id=$id")).setPackage("ir.mservices.market"), Intent(Intent.ACTION_VIEW, Uri.parse("https://myket.ir/app/$id")))) try {
            a.startActivity(i)
            return true
        } catch (_: ActivityNotFoundException) {}
        return false
    }
}
