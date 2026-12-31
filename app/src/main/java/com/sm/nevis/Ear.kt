package com.sm.nevis

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * Microphone and recognizer ([NativeEar]). A live session hears the audio while it comes, so words appear while they are
 * spoken. The audio stays in memory only for the turn.
 */
class Ear(private val ctx: Context) {
    /** Does every native call, so [engine] and the sessions need no lock. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "ear") }
    private val dead = AtomicBoolean(false)
    private var engine = 0L
    private var pack: Pack? = null
    private var active: Live? = null

    /** How loud the voice is now, 0..1; read by the button on every frame. */
    @Volatile var level = 0f
        private set

    /** One listening turn; [stop] ends it with its text, [drop] without. */
    class Turn(val lang: String) {
        private val born = SystemClock.elapsedRealtime()
        internal val age get() = SystemClock.elapsedRealtime() - born
        @Volatile internal var stop = false
        @Volatile internal var drop = false
        fun stop() { stop = true }
        fun drop() { drop = true; stop = true }
    }

    interface Hearer {
        fun partial(text: String)
        /** The turn is over. [text] is empty when nothing was said, null when the microphone or the model failed. */
        fun end(text: String?)
    }

    /** Frees the recognizer (about 45 MB) once any work in flight is done. */
    fun close() = post { if (engine != 0L) { NativeEar.free(engine); Log.i("Nevis", "model freed") }; engine = 0L; pack = null }

    /** Stops future work, drops any live session, frees the recognizer, and ends the worker thread. */
    fun shutdown() {
        if (!dead.compareAndSet(false, true)) return
        runCatching {
            worker.execute {
                active?.let(::drop)
                if (engine != 0L) { NativeEar.free(engine); Log.i("Nevis", "model freed") }
                engine = 0L; pack = null
            }
        }
        worker.shutdown()
    }

    private fun post(task: () -> Unit) {
        if (!dead.get()) runCatching { worker.execute(task) }
    }

    /** The recognizer for [lang]; one that is loaded stays when its pack has the language too. */
    private fun open(lang: String): Boolean {
        if (dead.get()) return false
        val p = Models.pack(ctx, lang)
        if (engine != 0L && pack === p) return true
        if (engine != 0L) { NativeEar.free(engine); engine = 0L; pack = null }
        val t = SystemClock.elapsedRealtime()
        try {
            System.loadLibrary("nevisear")
            engine = NativeEar.load(Models.file(ctx, p).path, Models.ears(ctx).path, 2)
            pack = p
            Log.i("Nevis", "pack ${p.name} loaded in ${SystemClock.elapsedRealtime() - t} ms")
        } catch (e: Throwable) {
            Log.e("Nevis", "model load failed", e)
        }
        return engine != 0L
    }

    private class Live { var session = 0L; var text = ""; var shown = "" }

    /** Listens until [turn] is stopped or the voice is silent for [silence] ms. Blocks; [to] is told on other threads. */
    @SuppressLint("MissingPermission")
    fun listen(turn: Turn, silence: Long, to: Hearer) {
        if (turn.stop || dead.get()) { to.end(""); return }
        post { if (!turn.stop) open(turn.lang) } // the microphone does not wait for it
        val mic = Mic.open() ?: run { to.end(null); return }
        val pcm = ShortArray(FRAME)
        val start = SystemClock.elapsedRealtime()
        // Not yet given to the live session, and the whole turn while it is short.
        var wait = FloatArray(RATE)
        var waiting = 0
        var clip: FloatArray? = FloatArray(LONG)
        var n = 0
        var floor = -60.0
        var spoke = false
        var lastVoice = start
        val busy = AtomicBoolean(false)
        val live = Live()
        val lastWord = java.util.concurrent.atomic.AtomicLong(0)
        try {
            while (!turn.stop && !dead.get()) {
                val got = mic.read(pcm)
                if (got < 0) { if (n == 0) { to.end(null); return }; break }
                if (got == 0) { if (SystemClock.elapsedRealtime() - start > LIMIT) break; SystemClock.sleep(10); continue }
                if (n == 0) Log.i("Nevis", "first sound ${turn.age} ms after the tap")
                if (waiting + got > wait.size) wait = wait.copyOf(wait.size * 2)
                var sum = 0.0
                for (i in 0 until got) {
                    val s = pcm[i] / 32768f
                    wait[waiting + i] = s
                    sum += s * s
                }
                clip = clip?.takeIf { n + got <= LONG }?.also { System.arraycopy(wait, waiting, it, n, got) }
                waiting += got
                n += got
                val db = 10 * log10(sum / got + 1e-10)
                val now = SystemClock.elapsedRealtime()
                // The floor follows the quietest frames; a voice is a clear step above it.
                floor = if (db < floor || now - start < 200) min(db, -30.0) else floor + (db - floor) * 0.004
                if (db > floor + 9 && db > -52) { lastVoice = now; spoke = true }
                val loud = ((db - floor - 4) / 26).coerceIn(0.0, 1.0).toFloat()
                level += (loud - level) * (if (loud > level) 0.5f else 0.14f)

                val quiet = now - max(lastVoice, lastWord.get())
                if (quiet > (if (spoke) silence else max(silence, 6000L)) || now - start > LIMIT) break
                // The next piece goes to the live session once it is free. While the model loads or a slow phone is
                // busy, the pieces only get longer.
                if (waiting >= STEP && !dead.get() && busy.compareAndSet(false, true)) {
                    val piece = wait.copyOf(waiting)
                    waiting = 0
                    post {
                        try {
                            if (!turn.drop) {
                                hear(live, piece, turn.lang)
                                if (live.text != live.shown && live.text.isNotBlank() && !turn.stop) {
                                    live.shown = live.text
                                    lastWord.set(SystemClock.elapsedRealtime())
                                    to.partial(live.text)
                                }
                            }
                        } finally { busy.set(false) }
                    }
                }
            }
        } finally {
            mic.close()
            level = 0f
            if (turn.drop || dead.get()) post { drop(live) }
        }
        if (n == 0) { to.end(""); return }
        if (turn.drop || dead.get()) { post { drop(live) }; to.end(""); return }
        val rest = wait.copyOf(waiting)
        val whole = clip?.copyOf(n)
        post {
            if (turn.drop || dead.get()) { drop(live); to.end(""); return@post }
            val t = SystemClock.elapsedRealtime()
            val text = runCatching { finish(live, whole, rest, turn.lang) }.onFailure { Log.e("Nevis", "finish", it) }.getOrNull()
            drop(live)
            Log.i("Nevis", "${n / 16} ms of speech, last step ${SystemClock.elapsedRealtime() - t} ms")
            to.end(if (turn.drop) "" else text)
        }
    }

    private fun hear(live: Live, piece: FloatArray, lang: String) {
        if (engine == 0L || dead.get()) return
        if (live.session == 0L) { live.session = NativeEar.start(engine, lang); if (live.session != 0L) active = live }
        if (live.session != 0L) NativeEar.push(live.session, piece)?.let { live.text = it }
    }

    private fun drop(live: Live) { if (live.session != 0L) NativeEar.drop(live.session); live.session = 0L; if (active === live) active = null }

    /** A short turn is decoded once more as a whole ([clip]), the faster way for it; a long one ends its live session. */
    private fun finish(live: Live, clip: FloatArray?, rest: FloatArray, lang: String): String? {
        if (!open(lang)) return null
        if (clip != null) return NativeEar.transcribe(engine, clip, lang).ifBlank { live.text }
        hear(live, rest, lang)
        if (live.session == 0L) return null
        return NativeEar.finish(live.session).also { live.session = 0L; if (active === live) active = null }.ifBlank { live.text }
    }

    /** The phone's microphone, or a recorded clip at the same pace ([fake], only in debug builds). */
    private class Mic(private val rec: AudioRecord?, private val clip: ShortArray?) {
        private var at = 0
        private val begin = SystemClock.elapsedRealtime()

        fun read(to: ShortArray): Int {
            if (rec != null) return rec.read(to, 0, to.size).let { if (it < 0) -1 else it }
            val due = begin + (at + to.size) / 16
            (due - SystemClock.elapsedRealtime()).let { if (it > 0) SystemClock.sleep(it) }
            for (i in to.indices) to[i] = clip!!.getOrElse(at + i) { 0 }
            at += to.size
            return to.size
        }

        fun close() { rec?.run { runCatching { stop() }; release() } }

        companion object {
            @SuppressLint("MissingPermission")
            fun open(): Mic? {
                if (BuildConfig.DEBUG || BuildConfig.PROBE) fake?.let { return Mic(null, it) }
                val size = max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE)
                val r = try {
                    // This source is also the one Android lets an accessibility service use beside the open app.
                    AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                } catch (e: Exception) { Log.e("Nevis", "microphone", e); return null }
                if (r.state == AudioRecord.STATE_INITIALIZED) {
                    runCatching { r.startRecording() }
                    if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) return Mic(r, null)
                }
                Log.e("Nevis", "microphone did not start")
                r.release()
                return null
            }
        }
    }

    companion object {
        var fake: ShortArray? = null
        private const val RATE = 16000
        private const val FRAME = 512
        /** New audio that is worth a call to the live session (0.16 s). */
        private const val STEP = 2560
        /** Turns up to 8 s are decoded once more as a whole. */
        private const val LONG = RATE * 8
        /** Nobody dictates for ten minutes without a stop; a forgotten microphone does. */
        private const val LIMIT = 600_000L
    }
}
