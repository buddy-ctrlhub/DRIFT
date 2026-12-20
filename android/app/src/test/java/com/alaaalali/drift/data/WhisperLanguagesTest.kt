package com.alaaalali.drift.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperLanguagesTest {
    @Test
    fun `missing setting follows the phone language`() {
        assertEquals("de", WhisperLanguages.normalize(null, Locale.GERMAN))
        assertEquals("ar", WhisperLanguages.normalize(null, Locale.forLanguageTag("ar")))
        assertEquals("zh", WhisperLanguages.normalize(null, Locale.forLanguageTag("zh-Hans-CN")))
    }

    @Test
    fun `unsupported phone language falls back to english`() {
        assertEquals("en", WhisperLanguages.normalize(null, Locale.forLanguageTag("fil")))
        assertEquals("en", WhisperLanguages.normalize(null, Locale.forLanguageTag("xx")))
    }

    @Test
    fun `empty setting means auto detect`() {
        assertEquals("", WhisperLanguages.normalize(""))
    }

    @Test
    fun `stored code is kept`() {
        assertEquals("tr", WhisperLanguages.normalize("tr"))
    }

    @Test
    fun `required languages are offered`() {
        for (code in listOf("de", "en", "es", "fr", "it", "tr", "ru", "ar", "zh")) {
            assertTrue("missing $code", WhisperLanguages.all.any { it.code == code })
        }
    }

    @Test
    fun `codes are unique and named`() {
        assertEquals(WhisperLanguages.all.size, WhisperLanguages.all.map { it.code }.distinct().size)
        for (l in WhisperLanguages.all) {
            assertNotNull("no name for ${l.code}", WhisperLanguages.nameRes(l.code))
        }
    }

    @Test
    fun `unknown code has no resource name`() {
        assertEquals(null, WhisperLanguages.nameRes("xx"))
    }
}
