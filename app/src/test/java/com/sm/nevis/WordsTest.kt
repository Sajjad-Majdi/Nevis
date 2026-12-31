package com.sm.nevis

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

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
        for (g in Langs.all) {
            assertTrue(g.code, g.code in Langs.pack(g.code).langs)
            assertTrue(g.code, g.short.isNotEmpty())
            assertTrue(g.code, g.called(Locale.ENGLISH).isNotBlank())
            assertTrue(g.code, g.called(Locale("fa")).isNotBlank())
        }
        for (p in Langs.packs) { assertEquals(64, p.sha.length); for (c in p.langs) assertEquals(c, Langs[c].code) }
        assertEquals("fa", Langs.pack("fa").name)
        assertEquals("en-ru-uk", Langs.pack("en").name)
    }

    @Test fun searchWorksUnderTurkishLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val it = Tongue("it", "Italiano", false)
            assertTrue("italiano" in it.words)
            assertTrue("italian" in it.words)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun passwordInputTypesAreSecret() {
        assertTrue(Pen.isSecret(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(Pen.isSecret(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertTrue(Pen.isSecret(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertTrue(Pen.isSecret(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(Pen.isSecret(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL))
        assertFalse(Pen.isSecret(InputType.TYPE_CLASS_NUMBER))
        assertFalse(Pen.isSecret(InputType.TYPE_NULL))
    }

    @Test fun surroundingCharsHandleBackwardAndEmptySelection() {
        assertEquals('a' to 'z', Pen.around("aXYZz", 1, 4))
        assertEquals('a' to 'z', Pen.around("aXYZz", 4, 1))
        assertEquals(null to 'a', Pen.around("abc", 0, 0))
        assertEquals(null to null, Pen.around("abc", -1, -1))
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
