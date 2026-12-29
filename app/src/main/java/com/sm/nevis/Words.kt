package com.sm.nevis

/** The rules of the text itself: letters, digits, marks, and the space on each side. No Android in here. */
object Words {
    private const val MARKS = "،,.!?؟؛;:«»\"“”()[]{}…"
    private const val CLOSING = "،,.!?؟؛;:»”)]}…'\""
    private const val OPENING = "«“([{'\"/@#-_"
    private const val HALF_SPACE = '\u200C'

    /** The recognizer's text the way it is written in Persian; [marks] false leaves the punctuation out. */
    fun clean(s: String, marks: Boolean): String {
        val b = StringBuilder(s.length)
        for ((i, c) in s.withIndex()) {
            val digits = s.getOrNull(i - 1)?.isDigit() == true && s.getOrNull(i + 1)?.isDigit() == true
            b.append(when {
                c == 'ي' || c == 'ى' -> 'ی'
                c == 'ك' -> 'ک'
                c in '0'..'9' -> '۰' + (c - '0')
                c in '٠'..'٩' -> '۰' + (c - '٠')
                !marks && c in MARKS && !(digits && c in ".:,") -> ' '
                c == '\n' || c == '\t' || c == '\r' -> ' '
                c == ',' && !digits -> '،'
                c == '?' -> '؟'
                c == ';' -> '؛'
                else -> c
            })
        }
        return b.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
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
