package com.sm.nevis

/** The rules of the text itself: letters, digits, marks, and the space on each side. No Android in here. */
object Words {
    private const val MARKS = "،,.!?؟؛;:«»\"“”()[]{}…¿¡。、？！，：；「」『』۔।॥։។„"
    private const val CLOSING = "،,.!?؟؛;:»”)]}…'\"。、？！，：；」』۔।॥։។"
    private const val OPENING = "«“([{'\"/@#-_"
    private const val HALF_SPACE = '\u200C'

    /** The recognizer's text the way it is written in its language; [marks] false leaves the punctuation out. */
    fun clean(s: String, marks: Boolean, persian: Boolean = true): String {
        val b = StringBuilder(s.length)
        var from = 0
        while (from < s.length) {
            // Sentence by sentence: English words, and whole English sentences, keep their own digits and marks.
            var to = from
            while (to < s.length && !(s[to] in ".?!؟" && !between(s, to))) to++
            to = minOf(to + 1, s.length)
            val foreign = !persian || (from until to).let { r -> r.none { ours(s[it]) } && r.any { latin(s[it]) } }
            for (i in from until to) b.append(letter(s, i, marks, foreign))
            from = to
        }
        return b.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun letter(s: String, i: Int, marks: Boolean, foreign: Boolean): Char {
        val c = s[i]
        val digits = between(s, i)
        if (c == '\n' || c == '\t' || c == '\r') return ' '
        if (!marks && c in MARKS && !(digits && c in ".:,")) return ' '
        if (foreign) return c
        return when (c) {
            'ي', 'ى' -> 'ی'
            'ك' -> 'ک'
            in '0'..'9' -> if (inLatin(s, i)) c else '۰' + (c - '0')
            in '٠'..'٩' -> '۰' + (c - '٠')
            ',' -> if (digits || amidLatin(s, i)) c else '،'
            ';' -> if (amidLatin(s, i)) c else '؛'
            '?' -> if (amidLatin(s, i)) c else '؟'
            else -> c
        }
    }

    private fun between(s: String, i: Int) = s.getOrNull(i - 1)?.isDigit() == true && s.getOrNull(i + 1)?.isDigit() == true
    private fun latin(c: Char) = c.isLetter() && c < '\u0250'
    private fun ours(c: Char) = c.isLetter() && (c in '\u0600'..'\u06FF' || c in '\uFB50'..'\uFEFC')
    /** A digit inside a word such as MP3. */
    private fun inLatin(s: String, i: Int): Boolean {
        var a = i; while (a > 0 && !gap(s[a - 1])) a--
        var z = i; while (z < s.length && !gap(s[z])) z++
        return (a until z).any { latin(s[it]) }
    }
    /** A mark between two English words of a Persian sentence. */
    private fun amidLatin(s: String, i: Int): Boolean {
        val a = (i - 1 downTo 0).firstOrNull { s[it].isLetter() } ?: return false
        val z = (i + 1 until s.length).firstOrNull { s[it].isLetter() } ?: return false
        return latin(s[a]) && latin(s[z])
    }

    /** The space in front of new text, by the letter [before] the cursor (null = the field starts here). */
    fun lead(before: Char?, text: String): String = when {
        before == null || text.isEmpty() || gap(before) || before in OPENING || text[0] in CLOSING -> ""
        else -> " "
    }

    /** The space behind it, by the letter [after] the cursor. */
    fun trail(after: Char?): String = if (after == null || gap(after) || after in CLOSING) "" else " "

    private fun gap(c: Char) = c.isWhitespace() || c == '\u00A0' || c == HALF_SPACE

    /** How many letters [a] and [b] share from the start; never cuts a pair of surrogates. */
    fun same(a: String, b: String): Int {
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        if (i > 0 && a[i - 1].isHighSurrogate()) i--
        return i
    }

    /** Web pages turn a space into a hard one: both count as equal. */
    fun ends(field: CharSequence, with: String): Boolean {
        if (field.length < with.length) return false
        val d = field.length - with.length
        return with.indices.all { val f = field[d + it]; f == with[it] || (f == '\u00A0' && with[it] == ' ') }
    }
}
