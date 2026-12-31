package com.sm.nevis

/**
 * libnevisear.so (native-ear/, TinyASR). Handles are numbers: a wrong one is logged and ignored, never a crash.
 * Called only on [Ear]'s worker thread. Audio is 16 kHz mono in -1..1.
 */
object NativeEar {
    /** 0 when the model could not be loaded (the reason is in logcat). */
    external fun load(model: String, vad: String, threads: Int): Long
    /** A whole clip in one language of the pack. */
    external fun transcribe(engine: Long, samples: FloatArray, lang: String): String
    /** A live session; 0 when it could not start. */
    external fun start(engine: Long, lang: String): Long
    /** More audio: the text so far, or null when it has not changed. */
    external fun push(session: Long, samples: FloatArray): String?
    /** Ends the session with its final text. */
    external fun finish(session: Long): String
    /** Ends a session without asking for its text. */
    external fun drop(session: Long)
    external fun free(engine: Long)
}
