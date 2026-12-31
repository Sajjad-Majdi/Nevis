package com.sm.nevis

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream

/**
 * The speech packs are not in the APK. The pack of the chosen language and the voice detector are fetched once, straight
 * from their public Hugging Face repo. When that is blocked, Persian has a copy on Google Drive, and every language comes
 * through the [Relay]. They go on where a broken connection stopped and are used only when the SHA-256 is right. Several packs may stay on the phone.
 */
object Models {
    /** `https://`[at] serves a gzip of [wire] bytes ([sha]); unpacked it is [size] bytes. Its copy on Google Drive is [drive]. */
    class Spec(val name: String, val at: String, val size: Long, val wire: Long, val sha: String, val drive: String? = null)

    private const val FROM = "huggingface.co/TelegramMessenger/TinyASR/resolve/7a22af6ecb5b28aab96afb92be6b528b079a4d7d/models/"
    val VAD = Spec("vad.onnx", FROM + "silero_vad.onnx.gz", 2_204_103, 1_936_861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", "1Xj6f-JjGHKoIQueeLkXElnhi4rar-51S")
    private fun spec(p: Pack) = Spec(p.name + ".tzf", FROM + p.name + ".tzf.gz", p.size, p.wire, p.sha, if (p.name == "fa") "1PuBcaRct1c04qNlQunK9HOvG9TeWXMqz" else null)

    private fun dir(c: Context) = File(c.filesDir, "models").apply { mkdirs() }
    private fun file(c: Context, s: Spec) = File(dir(c), s.name)
    private fun part(c: Context, s: Spec) = File(dir(c), s.name + ".gz.part")
    private fun has(c: Context, s: Spec) = file(c, s).length() == s.size
    fun file(c: Context, p: Pack) = file(c, spec(p))
    fun ears(c: Context) = file(c, VAD)

    /** Only the size is looked at here; the hash was checked when the file was finished. */
    fun has(c: Context, p: Pack) = has(c, spec(p))
    fun hasVad(c: Context) = has(c, VAD)
    /** Bytes of a download that was not finished. */
    fun begun(c: Context, p: Pack) = if (has(c, p)) 0L else part(c, spec(p)).length()
    /** The pack for a language: one that is here already, else the one to fetch. */
    fun pack(c: Context, lang: String): Pack = Langs.packs.firstOrNull { lang in it.langs && has(c, it) } ?: Langs.pack(lang)
    fun ready(c: Context, lang: String) = lang.isNotEmpty() && has(c, VAD) && has(c, pack(c, lang))
    fun present(c: Context) = ready(c, Prefs.lang)
    /** The chosen languages that can be spoken at once. */
    fun spoken(c: Context) = Prefs.langs.filter { ready(c, it) }

    /** What still has to come for a pack: the voice detector comes with the first one. */
    fun wire(c: Context, p: Pack) = p.wire + if (has(c, VAD)) 0 else VAD.wire
    private fun have(c: Context, p: Pack) = listOf(spec(p), VAD).sumOf { s -> if (has(c, s)) (if (s === VAD) 0 else s.wire) else part(c, s).length().coerceAtMost(s.wire) }

    /** The first edition knew only Persian: who has its model, or a part of it, goes on with Persian and is asked nothing. */
    fun adopt(c: Context) {
        val fa = Langs.pack("fa")
        if (Prefs.lang.isEmpty() && (has(c, fa) || begun(c, fa) > 0)) Prefs.speak("fa")
    }

    fun delete(c: Context, p: Pack) {
        if (state.running && state.pack === p) pause()
        for (s in listOf(spec(p))) { file(c, s).delete(); part(c, s).delete() }
        Prefs.unlearn(p.langs.filter { l -> !ready(c, l) })
        if (state.pack === p) state = State(false, null, 0, 0, 0, null)
        if (!present(c)) spoken(c).firstOrNull()?.let { Prefs.lang = it }
        onChange?.invoke()
    }

    enum class Why { NET, SPACE, DAMAGED }
    data class State(val running: Boolean, val pack: Pack?, val done: Long, val total: Long, val speed: Long, val failed: Why?)

    /** The download as the page shows it. Written and read on the main thread; [onChange] is told. */
    var state = State(false, null, 0, 0, 0, null)
        private set
    var onChange: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stop = AtomicBoolean()
    @Volatile private var line: HttpURLConnection? = null
    private var thread: Thread? = null

    /** The state of a pack that nothing works on: how much of it is here. */
    fun look(c: Context, p: Pack) { if (!state.running && (state.pack !== p || state.failed == null)) state = State(false, p, have(c, p), wire(c, p), 0, null) }

    /** Starts the download of a pack, or goes on with it; another one that runs stops and keeps its part. Runs on while the
     *  app is in the background. [speak]: the language that is spoken once the pack is here. */
    fun start(context: Context, p: Pack, speak: String) {
        wanted = speak
        if (state.running && state.pack === p) return
        val c = context.applicationContext
        val before = thread
        if (state.running) pause()
        val halt = AtomicBoolean()
        stop = halt
        val total = wire(c, p)
        state = State(true, p, have(c, p), total, 0, null)
        onChange?.invoke()
        thread = Thread({
            before?.join()
            var why: Why? = null
            try {
                val need = p.wire - begun(c, p) + p.size + 12_000_000
                if (dir(c).usableSpace < need) why = Why.SPACE else fetch(c, p, total, halt)
            } catch (_: InterruptedException) {
            } catch (e: Exception) {
                Log.w("Nevis", "download: $e")
                why = when { e is Damaged -> Why.DAMAGED; e is NoSpace || dir(c).usableSpace < 5_000_000 -> Why.SPACE; else -> Why.NET }
            }
            main.post {
                if (stop !== halt) return@post // another pack has the turn
                val done = has(c, p) && has(c, VAD)
                if (done && !halt.get()) wanted?.takeIf { it in p.langs }?.let(Prefs::speak)
                state = State(false, p, if (done) total else have(c, p), total, 0, why)
                onChange?.invoke()
            }
        }, "models").apply { start() }
    }
    @Volatile private var wanted: String? = null
    val target: String? get() = wanted

    /** Ends the download now, also when the network hangs. */
    fun pause() {
        stop.set(true)
        val c = line
        Thread { runCatching { c?.disconnect() } }.start()
    }

    /** Debug builds can fetch from a server on the desk, so that a test costs no internet. */
    var near: String? = null
    private val test get() = (BuildConfig.DEBUG || BuildConfig.PROBE) && near != null

    private class Damaged : IOException()
    private class NoSpace : IOException()

    private fun fetch(c: Context, p: Pack, total: Long, halt: AtomicBoolean) {
        for (s in listOf(spec(p), VAD)) if (!has(c, s) && part(c, s).length() > s.wire) part(c, s).delete()
        var done = have(c, p)
        var lastT = SystemClock.elapsedRealtime()
        var lastB = done
        var speed = 0L
        for (s in listOf(spec(p), VAD)) {
            if (has(c, s)) continue
            val part = part(c, s)
            if (part.length() > s.wire) part.delete()
            // Hugging Face first, Google Drive for Persian only, our relay last.
            val leaf = s.at.substringAfterLast('/')
            val ways = buildList {
                add(if (test) near + leaf else "https://" + s.at)
                if (p.name == "fa" && s.drive != null) add("https://drive.usercontent.google.com/download?id=${s.drive}&export=download&confirm=t")
                if (test) add(near + "relay/" + leaf) else if (Relay.base.isNotEmpty()) add(Relay.base + "/" + s.at)
            }
            var way = 0
            var tries = 0
            while (part.length() < s.wire) {
                val from = part.length()
                try {
                    val con = open(ways[way], from, halt)
                    try {
                        val code = con.responseCode
                        if (code !in 200..299) throw IOException("HTTP $code")
                        // Google Drive answers with a page when it holds a file back.
                        if (con.contentType?.startsWith("text/") == true) throw IOException("a page")
                        if (con.contentLengthLong.let { it >= 0 && it != s.wire && it != s.wire - from }) throw IOException("another file")
                        // An answer that ignores the range sends the whole file: start over.
                        val at = if (from > 0 && code != HttpURLConnection.HTTP_PARTIAL) 0L else from
                        RandomAccessFile(part, "rw").use { out ->
                            out.setLength(at)
                            out.seek(at)
                            done += at - from
                            con.inputStream.use { inp ->
                                val buf = ByteArray(1 shl 16)
                                while (true) {
                                    if (halt.get()) throw InterruptedException()
                                    val n = inp.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    done += n
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastT >= 300) {
                                        val v = (done - lastB) * 1000 / (now - lastT)
                                        speed = if (speed == 0L) v else (speed * 3 + v) / 4
                                        lastT = now
                                        lastB = done
                                        val now0 = State(true, p, done, total, speed, null)
                                        main.post { if (!halt.get()) { state = now0; onChange?.invoke() } }
                                    }
                                }
                            }
                        }
                        if (part.length() <= at) throw IOException("empty answer")
                    } finally { con.disconnect() }
                } catch (e: IOException) {
                    if (halt.get()) throw InterruptedException()
                    Log.i("Nevis", "way $way: $e")
                    // Bytes that came are progress; without any, the next way gets its turn. Two tries each.
                    if (part.length() > from) tries = 0 else way = (way + 1) % ways.size
                    if (++tries > 2 * ways.size) throw e
                    Thread.sleep(700)
                }
            }
            if (part.length() != s.wire || sha(part) != s.sha) { part.delete(); throw Damaged() }
            unpack(part, file(c, s), s)
            part.delete()
        }
    }

    private fun unpack(from: File, to: File, s: Spec) {
        val tmp = File(to.path + ".tmp")
        try {
            GZIPInputStream(from.inputStream().buffered()).use { inp -> tmp.outputStream().use { inp.copyTo(it, 1 shl 16) } }
            // The gzip carries its own check of what comes out; the size is known from the file list.
            if (tmp.length() != s.size) throw Damaged()
            if (!tmp.renameTo(to)) throw IOException("rename")
        } catch (e: IOException) {
            if (e !is Damaged && (tmp.parentFile?.usableSpace ?: Long.MAX_VALUE) < 5_000_000) throw NoSpace()
            throw e
        } finally { tmp.delete() }
    }

    private fun open(url: String, from: Long, halt: AtomicBoolean): HttpURLConnection {
        var u = URL(url)
        // Redirects by hand: the bytes come from another address, and the range and the token must go along.
        repeat(6) {
            val setup: (HttpURLConnection) -> Unit = {
                line = it
                it.instanceFollowRedirects = false
                it.connectTimeout = 10_000
                it.readTimeout = 30_000
                it.setRequestProperty("User-Agent", "Nevis/1 (Android)")
                it.setRequestProperty("Accept-Encoding", "identity")
                if (from > 0) it.setRequestProperty("Range", "bytes=$from-")
            }
            if (halt.get()) throw IOException("stopped")
            val c = if (Relay.owns(u.toString())) Relay.open(u.toString(), { halt.get() }, setup) else (u.openConnection() as HttpURLConnection).apply(setup)
            if (c.responseCode !in 300..399) return c
            val to = c.getHeaderField("Location") ?: return c
            c.disconnect()
            u = URL(u, to)
        }
        throw IOException("redirects")
    }

    private fun sha(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
