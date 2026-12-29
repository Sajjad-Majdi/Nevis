package com.sm.nevis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    @Test fun lettersAndDigitsArePersian() {
        assertEquals("یک کتاب، ۱۲ تا؟", Words.clean("يك كتاب, 12 تا?", true))
        assertEquals("سلام خوبی", Words.clean(" سلام،  خوبی؟ ", false))
        assertEquals("ساعت ۱۰:۳۰ و ۳.۵", Words.clean("ساعت 10:30 و 3.5.", false))
    }

    @Test fun spacesOnBothSides() {
        assertEquals("", Words.lead(null, "سلام"))
        assertEquals(" ", Words.lead('م', "سلام"))
        assertEquals("", Words.lead(' ', "سلام"))
        assertEquals("", Words.lead('\n', "سلام"))
        assertEquals("", Words.lead('(', "سلام"))
        assertEquals("", Words.lead('م', "، سلام"))
        assertEquals(" ", Words.lead('.', "سلام"))
        assertEquals("", Words.trail(null))
        assertEquals("", Words.trail('،'))
        assertEquals(" ", Words.trail('ب'))
    }

    @Test fun onlyTheTailChanges() {
        assertEquals(5, Words.same("سلام خو", "سلام بر"))
        assertEquals(0, Words.same("", "سلام"))
        assertTrue(Words.ends("یک\u00A0دو", "ک دو"))
        assertFalse(Words.ends("دو", "یک دو"))
    }
}
