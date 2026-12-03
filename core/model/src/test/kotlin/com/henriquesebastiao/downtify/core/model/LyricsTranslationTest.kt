package com.henriquesebastiao.downtify.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LyricsTranslationTest {
    @Test
    fun `blank and music-only lines are excluded from the translatable subset`() {
        val lines = listOf("Hello", "", "♪", "world")
        val subset = LyricsTranslationHelper.translatableSubset(lines)
        assertEquals(listOf(0, 3), subset.indices)
        assertEquals(listOf("Hello", "world"), subset.lines)
    }

    @Test
    fun `translations align back into the original line positions`() {
        val lines = listOf("Hello", "", "♪", "world")
        val subset = LyricsTranslationHelper.translatableSubset(lines)
        val aligned = LyricsTranslationHelper.alignTranslations(lines.size, subset.indices, listOf("Hola", "mundo"))
        assertEquals(listOf("Hola", "", "", "mundo"), aligned)
    }

    @Test
    fun `the fingerprint changes when the source lines change`() {
        val a = LyricsTranslationHelper.fingerprint(listOf("Hello", "world"))
        val b = LyricsTranslationHelper.fingerprint(listOf("Hello", "world!"))
        assertNotEquals(a, b)
    }

    @Test
    fun `language tags are normalized to lowercase two-letter codes`() {
        assertEquals("en", LyricsTranslationHelper.normalizeLanguageTag("EN"))
        assertEquals("en", LyricsTranslationHelper.normalizeLanguageTag("en-US"))
        assertEquals("en", LyricsTranslationHelper.normalizeLanguageTag("en_US"))
        assertEquals("he", LyricsTranslationHelper.normalizeLanguageTag("iw"))
        assertEquals("id", LyricsTranslationHelper.normalizeLanguageTag("in"))
    }
}
