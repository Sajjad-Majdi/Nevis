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
import java.util.zip.GZIPInputStream

/**
 * The speech model is not in the APK. TinyASR's Persian model and its voice detector are fetched once, straight
 * from their public Hugging Face repo or, when that is blocked, through the [Relay]. They go on where a broken connection stopped and are used only when their SHA-256 is right.
 */
object Models {
    /** `https://`[at] serves a gzip of [wire] bytes ([wireSha]); unpacked it is [size] bytes ([sha]). */
    class Spec(val name: String, val at: String, val size: Long, val sha: String, val wire: Long, val wireSha: String)

    private val FROM = "huggingface.co/TelegramMessenger/TinyASR/resolve/7a22af6ecb5b28aab96afb92be6b528b079a4d7d/models/"
    val EAR = Spec("fa.tzf", FROM + "fa.tzf.gz", 40_114_515, "a80a02ad9ebf8d07b44ab748f7117a76406dab060b4db24d919095e4aab18d8e",
        35_815_690, "88dce8f9af55e337f325834222808017fe5764a35e5a8ac52375b4779808e71f")
    val VAD = Spec("vad.onnx", FROM + "silero_vad.onnx.gz", 2_204_103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31",
        1_936_861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13")
    private val all = listOf(EAR, VAD)
    val total = all.sumOf { it.wire }

    private fun dir(c: Context) = File(c.filesDir, "models").apply { mkdirs() }
    fun file(c: Context, s: Spec) = File(dir(c), s.name)
    private fun part(c: Context, s: Spec) = File(dir(c), s.name + ".gz.part")

    /** Only the size is looked at here; the hash was checked when the file was finished. */
    fun present(c: Context) = all.all { file(c, it).length() == it.size }
    private fun have(c: Context) = all.sumOf { s -> if (file(c, s).length() == s.size) s.wire else part(c, s).length().coerceAtMost(s.wire) }

    enum class Why { NET, SPACE, DAMAGED }
    data class State(val running: Boolean, val done: Long, val speed: Long, val failed: Why?)

    /** The download as the page shows it. Written and read on the main thread; [onChange] is told. */
    var state = State(false, 0, 0, null)
        private set
    var onChange: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stop = false
    @Volatile private var line: HttpURLConnection? = null
    private var thread: Thread? = null

    private fun say(s: State) { main.post { state = s; onChange?.invoke() } }

    fun look(c: Context) { if (!state.running) state = state.copy(done = have(c)) }

    /** Starts the download, or goes on with it. Runs on while the app is in the background. */
    fun start(context: Context) {
        if (state.running) return
        val c = context.applicationContext
        val before = thread
        stop = false
        state = State(true, have(c), 0, null)
        onChange?.invoke()
        thread = Thread({
            before?.join()
            val why = try {
                fetch(c)
                null
            } catch (_: InterruptedException) {
                null
            } catch (e: Exception) {
                Log.w("Nevis", "download: $e")
                if (e is Damaged) Why.DAMAGED else if (dir(c).usableSpace < 90_000_000) Why.SPACE else Why.NET
            }
            say(State(false, have(c), 0, why))
        }, "models").apply { start() }
    }

    /** Ends the download now, also when the network hangs. */
    fun pause() {
        stop = true
        val c = line
        Thread { runCatching { c?.disconnect() } }.start()
    }

    /** Debug builds can fetch from a server on the desk, so that a test costs no internet. */
    var near: String? = null

    private class Damaged : IOException()

    private fun fetch(c: Context) {
        var done = have(c)
        var lastT = SystemClock.elapsedRealtime()
        var lastB = done
        var speed = 0L
        for (s in all) {
            if (file(c, s).length() == s.size) continue
            val part = part(c, s)
            if (part.length() > s.wire) part.delete()
            var tries = 0
            var relay = false
            while (part.length() < s.wire) {
                val from = part.length()
                try {
                    val con = open(if ((BuildConfig.DEBUG || BuildConfig.PROBE) && near != null) near + s.at.substringAfterLast('/') else if (relay) Relay.base + "/" + s.at else "https://" + s.at, from)
                    try {
                        val code = con.responseCode
                        if (code !in 200..299) throw IOException("HTTP $code")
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
                                    if (stop) throw InterruptedException()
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
                                        if (!stop) say(State(true, done, speed, null))
                                    }
                                }
                            }
                        }
                        if (part.length() <= at) throw IOException("empty answer")
                    } finally { con.disconnect() }
                } catch (e: IOException) {
                    if (stop) throw InterruptedException()
                    Log.i("Nevis", "${if (relay) "relay" else "direct"}: $e")
                    // Bytes that came are progress; without any, the other way gets its turn. Two tries each.
                    if (part.length() > from) tries = 0 else relay = !relay
                    if (++tries >= 5) throw e
                    Thread.sleep(700)
                }
            }
            if (part.length() != s.wire || sha(part) != s.wireSha) { part.delete(); throw Damaged() }
            unpack(part, file(c, s), s)
            part.delete()
        }
    }

    private fun unpack(from: File, to: File, s: Spec) {
        val tmp = File(to.path + ".tmp")
        try {
            GZIPInputStream(from.inputStream().buffered()).use { inp -> tmp.outputStream().use { inp.copyTo(it, 1 shl 16) } }
            if (tmp.length() != s.size || sha(tmp) != s.sha) throw Damaged()
            if (!tmp.renameTo(to)) throw IOException("rename")
        } finally { tmp.delete() }
    }

    private fun open(url: String, from: Long): HttpURLConnection {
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
            if (stop) throw IOException("stopped")
            val c = if (Relay.owns(u.toString())) Relay.open(u.toString(), { stop }, setup) else (u.openConnection() as HttpURLConnection).apply(setup)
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
