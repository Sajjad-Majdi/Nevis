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

    @Test fun englishWordsKeepTheirOwnMarks() {
        assertEquals("فایل MP3 را در Google Drive, Dropbox گذاشتم، ۳ تا؟", Words.clean("فایل MP3 را در Google Drive, Dropbox گذاشتم, 3 تا?", true))
        assertEquals("Hello, how are you? I have 3 cats.", Words.clean("Hello, how are you? I have 3 cats.", true))
        assertEquals("سلام. Can we meet at 3?", Words.clean("سلام. Can we meet at 3?", true))
        assertEquals("«Really» 10,5 ¿qué?", Words.clean("«Really» 10,5 ¿qué?", true, false))
        assertEquals("你好 吗", Words.clean("你好，吗？", false, false))
    }

    @Test fun everyLanguageHasItsPack() {
        assertEquals(38 - 1, Langs.packs.size)
        for (g in Langs.all) assertTrue(g.code, g.code in Langs.pack(g.code).langs)
        for (p in Langs.packs) { assertEquals(64, p.sha.length); for (c in p.langs) assertEquals(c, Langs[c].code) }
        assertEquals("fa", Langs.pack("fa").name)
        assertEquals("en-ru-uk", Langs.pack("en").name)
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
