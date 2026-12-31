package com.sm.nevis

import android.accessibilityservice.AccessibilityService
import android.annotation.TargetApi
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo

/**
 * Writes one turn's text into the field that has the focus, live: each new version of the text changes only the letters
 * that differ. Works on its own thread, because every look at a field asks the other app and waits for its answer.
 *
 * Three ways, best first: the service's own input connection (Android 13+), a new text for the whole field, and paste.
 */
class Pen(private val s: AccessibilityService) {
    enum class Result { WRITTEN, NO_FIELD, SECRET, MOVED }

    private val thread = HandlerThread("pen").apply { start() }
    private val h = Handler(thread.looper)
    private val main = Handler(s.mainLooper)

    private var way: Way? = null
    @Volatile private var turn = 0

    /** The language of this turn is written without spaces between words. */
    @Volatile private var tight = false
    private fun lead(before: Char?, text: String) = if (tight) "" else Words.lead(before, text)
    private fun trail(after: Char?) = if (tight) "" else Words.trail(after)

    /** A new turn: nothing is written yet, the field is looked for at the first word. */
    fun begin(tight: Boolean) { this.tight = tight; turn++; h.post { way = null } }

    /** The text so far. A version that is still waiting is dropped for this one. */
    fun live(text: String, then: (Result) -> Unit) {
        val t = turn
        h.removeCallbacksAndMessages(LIVE)
        h.postAtTime({ if (t == turn) { val r = put(text, false); main.post { if (t == turn) then(r) } } }, LIVE, SystemClock.uptimeMillis())
    }

    /**
     * The last version, with the space behind it. Without a field, or when the user went on writing or
     * sent the message meanwhile, it goes to the clipboard, so that no word is lost.
     */
    fun end(text: String, then: (Result) -> Unit) {
        val t = turn
        h.removeCallbacksAndMessages(LIVE)
        h.post {
            if (t != turn) return@post
            val r = if (text.isEmpty()) Result.WRITTEN else put(text, true)
            if (r == Result.NO_FIELD || r == Result.MOVED) clip(text)
            way = null
            main.post { if (t == turn) then(r) }
        }
    }

    /** Looks for a focused field away from the main thread: a slow app may take its time to answer. */
    fun look(then: (field: Boolean, secret: Boolean) -> Unit) {
        h.removeCallbacksAndMessages(LOOK)
        h.postAtTime({ val n = runCatching { focused(s) }.getOrNull(); val x = n != null && isSecret(n); main.post { then(n != null, x) } }, LOOK, SystemClock.uptimeMillis())
    }

    fun close() { turn++; thread.quitSafely() }

    private fun put(text: String, last: Boolean): Result {
        val w = way ?: try { find() } catch (_: Secret) { return Result.SECRET }.also { way = it } ?: return Result.NO_FIELD
        if (BuildConfig.DEBUG) Log.i("Nevis", "${w.javaClass.simpleName} last=$last $text")
        val ok = try { w.put(text, last) } catch (_: Secret) { return Result.SECRET } catch (e: Exception) { Log.w("Nevis", "write", e); false }
        if (ok) return Result.WRITTEN
        // Not one letter went in: this way does not work here, so the next one down gets the same text.
        if (w.written.isEmpty()) {
            way = w.next
            return if (way == null) Result.NO_FIELD else put(text, last)
        }
        return Result.MOVED
    }

    private class Secret : Exception()

    /** The field with the focus; null = none. */
    private fun find(): Way? {
        if (Build.VERSION.SDK_INT >= 33 && !(BuildConfig.DEBUG && nodesOnly)) {
            val im = s.inputMethod
            val info = im?.currentInputEditorInfo
            if (BuildConfig.DEBUG) Log.i("Nevis", "field: started=${im?.currentInputStarted} type=${info?.inputType} line=${im?.currentInputConnection != null}")
            if (im != null && im.currentInputStarted && info != null && isText(info)) {
                if (isSecret(info)) throw Secret()
                if (im.currentInputConnection != null) return Line(node())
            }
        }
        return node()
    }

    private fun node(): Way? {
        val n = focused(s) ?: return null
        if (isSecret(n)) throw Secret()
        return if (n.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)) Whole(n, Paste(n)) else Paste(n)
    }

    private abstract class Way {
        /** What this turn has put into the field so far. */
        var written = ""
        open val next: Way? = null
        /** False when the field is not as this turn left it. */
        abstract fun put(text: String, last: Boolean): Boolean
    }

    /** Through the input connection, as a keyboard writes. */
    @TargetApi(33)
    private inner class Line(override val next: Way?) : Way() {
        private var lead = ""
        private var after: Char? = null
        private var field = 0

        override fun put(text: String, last: Boolean): Boolean {
            val im = s.inputMethod ?: return false
            val c = im.currentInputConnection ?: return false
            var untouched: String? = null
            if (written.isEmpty()) {
                field = starts
                untouched = near(c)
                val st = c.getSurroundingText(1, 1, 0)
                val (prev, nextChar) = if (st != null) around(st.text, st.selectionStart, st.selectionEnd) else null to null
                lead = this@Pen.lead(prev, text)
                after = nextChar
            } else if (field != starts || !stands(c)) return false
            val goal = lead + text + if (last) trail(after) else ""
            if (goal == written) return true
            val same = Words.same(written, goal)
            if (written.length > same) c.deleteSurroundingText(written.length - same, 0)
            if (goal.length > same || written.isEmpty()) c.commitText(goal.substring(same), 1, null)
            // The first piece is looked at once more: a connection that takes nothing gives way to the next way down.
            val first = written.isEmpty()
            written = goal
            if (first && next != null && untouched != null && !stands(c) && near(c) == untouched) { written = ""; return false }
            return true
        }

        private fun near(c: android.accessibilityservice.InputMethod.AccessibilityInputConnection) =
            c.getSurroundingText(40, 1, 0)?.let { "${it.text}|${it.selectionStart}|${it.selectionEnd}" }

        /** The cursor still stands behind the text of this turn. A web page may need a moment to answer right. */
        private fun stands(c: android.accessibilityservice.InputMethod.AccessibilityInputConnection): Boolean {
            val tail = written.takeLast(24)
            repeat(4) {
                val st = c.getSurroundingText(tail.length, 0, 0) ?: return true // a field that never answers is trusted
                if (st.selectionStart == st.selectionEnd && Words.ends(st.text.subSequence(0, st.selectionStart.coerceIn(0, st.text.length)), tail)) return true
                SystemClock.sleep(50)
            }
            Log.i("Nevis", "the text is not in front of the cursor")
            return false
        }
    }

    private fun text(n: AccessibilityNodeInfo): String {
        val t = n.text?.toString() ?: ""
        return if (n.isShowingHintText || t == n.hintText?.toString()) "" else t
    }

    private fun select(n: AccessibilityNodeInfo, from: Int, to: Int) = n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, from)
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, to)
    })

    /** The whole field's text at once, with the cursor put back behind the new words. */
    private inner class Whole(private val n: AccessibilityNodeInfo, override val next: Way?) : Way() {
        private var pre = ""
        private var post = ""
        private var lead = ""
        /** Material fields tell their hint behind their text ("Ali, Name"), with no word about it. */
        private var hint = ""

        override fun put(text: String, last: Boolean): Boolean {
            if (!n.refresh() || !n.isFocused) return false
            if (isSecret(n)) throw Secret()
            val now = text(n).removeSuffix(hint)
            val first = written.isEmpty()
            if (first) {
                val a = n.textSelectionStart.let { if (it < 0) now.length else it }.coerceAtMost(now.length)
                val b = n.textSelectionEnd.let { if (it < 0) now.length else it }.coerceAtMost(now.length)
                pre = now.substring(0, minOf(a, b))
                post = now.substring(maxOf(a, b))
                lead = this@Pen.lead(pre.lastOrNull(), text)
            } else if (now != pre + written + post) return false
            val goal = lead + text + if (last) trail(post.firstOrNull()) else ""
            if (goal == written) return true
            if (!set(goal)) return false
            written = goal
            if (first) unhint()
            val at = pre.length + goal.length
            n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, at)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, at)
            })
            return true
        }

        private fun set(s: String) = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pre + s + post) })

        /** What stands behind the text that was just set is the hint. If the old text ended so too, it goes out again. */
        private fun unhint() {
            val full = pre + written + post
            SystemClock.sleep(30)
            if (!n.refresh()) return
            hint = text(n).let { if (it.startsWith("$full, ")) it.substring(full.length) else return }
            if (post.endsWith(hint)) post = post.removeSuffix(hint)
            else if (post.isEmpty() && pre.endsWith(hint)) pre = pre.removeSuffix(hint)
            else return
            set(written)
        }
    }

    /** Only the final text, through the clipboard. */
    private inner class Paste(private val n: AccessibilityNodeInfo) : Way() {
        override fun put(text: String, last: Boolean): Boolean {
            if (!last) return true
            if (!n.refresh() || !n.isFocused) return false
            if (isSecret(n)) throw Secret()
            val now = text(n)
            val before = n.textSelectionStart.let { if (it > 0) now.getOrNull(it - 1) else null }
            val old = runCatching { board.primaryClip }.getOrNull() // Android gives it only to the app in front
            clip(lead(before, text) + text)
            val ok = n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            if (ok && old != null) { SystemClock.sleep(400); runCatching { board.setPrimaryClip(old) } }
            return ok
        }
    }

    private val board get() = s.getSystemService(ClipboardManager::class.java)
    private fun clip(text: String) { runCatching { board.setPrimaryClip(ClipData.newPlainText(t(R.string.app_name), text)) }.onFailure { Log.w("Nevis", "clipboard", it) } }

    companion object {
        private val LIVE = Any()
        private val LOOK = Any()
        /** Debug builds can turn the input connection off, to try the older ways. */
        var nodesOnly = false
        /** Counts the fields that got the focus; the service's input method writes it. */
        @Volatile var starts = 0

        /** The text field with the focus. A browser may name only the frame of its page: the field is looked for inside it. */
        fun focused(s: AccessibilityService): AccessibilityNodeInfo? {
            val n = s.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
            if (n.isEditable) return n
            val line = ArrayDeque(listOf(n))
            var left = 1200
            while (left-- > 0) {
                val x = line.removeFirstOrNull() ?: return null
                if (x.isEditable && x.isFocused) return x
                for (i in 0 until x.childCount) x.getChild(i)?.let(line::add)
            }
            return null
        }

        /** Only a wholly empty type means "no text here": Google's Contacts leaves out the class of its name field. */
        fun isText(e: EditorInfo) = e.inputType != InputType.TYPE_NULL

        /** Characters right before and right after the selection, even when selected backwards. */
        fun around(text: CharSequence, start: Int, end: Int): Pair<Char?, Char?> {
            val a = minOf(start, end)
            val b = maxOf(start, end)
            return (if (a > 0) text.getOrNull(a - 1) else null) to (if (b >= 0) text.getOrNull(b) else null)
        }

        fun isSecret(inputType: Int): Boolean {
            val v = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> v == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> v == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }

        fun isSecret(e: EditorInfo): Boolean = isSecret(e.inputType)
        fun isSecret(n: AccessibilityNodeInfo): Boolean = n.isPassword || isSecret(n.inputType)
    }
}
