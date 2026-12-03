package com.henriquesebastiao.downtify.core.model

import java.security.MessageDigest

/** Whether the lyrics are synced to audio or a plain block of text. */
enum class LyricsTranslationKind { Synced, Plain }

/** Result of asking for an on-device lyrics translation. */
sealed interface LyricsTranslationResult {
    /** Aligned translations, one per original line; skipped lines are empty strings. */
    data class Translated(val lines: List<String>) : LyricsTranslationResult

    data object Translating : LyricsTranslationResult
    data object NotNeeded : LyricsTranslationResult
    data object Unavailable : LyricsTranslationResult
    data class Error(val reason: String?) : LyricsTranslationResult
}

/** Pure helpers for mapping between full lyric lines and the subset that can be translated. */
object LyricsTranslationHelper {

    /** Lines that are not blank and not purely musical (♪). */
    fun translatableSubset(lines: List<String>): TranslatableSubset {
        val indices = mutableListOf<Int>()
        val texts = mutableListOf<String>()
        lines.forEachIndexed { index, line ->
            if (isTranslatable(line)) {
                indices += index
                texts += line
            }
        }
        return TranslatableSubset(indices, texts)
    }

    data class TranslatableSubset(val indices: List<Int>, val lines: List<String>)

    /**
     * Puts the translated subset back into a list the same size as the original, with empty strings
     * where the original was skipped.
     */
    fun alignTranslations(fullSize: Int, indices: List<Int>, translated: List<String>): List<String> {
        require(indices.size == translated.size) { "indices and translated must match" }
        val result = MutableList(fullSize) { "" }
        indices.forEachIndexed { i, index -> result[index] = translated[i] }
        return result
    }

    /** A stable fingerprint of the source lines so the cache invalidates when the server changes them. */
    fun fingerprint(lines: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        lines.joinToString("\n").forEach { digest.update(it.toString().toByteArray(Charsets.UTF_8)) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Normalizes a BCP-47 tag for comparison and for ML Kit. */
    fun normalizeLanguageTag(tag: String): String = tag
        .lowercase()
        .replace("_", "-")
        .substringBefore("-")
        .let {
            when (it) {
                "iw" -> "he"
                "in" -> "id"
                "ji" -> "yi"
                else -> it
            }
        }

    private fun isTranslatable(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.isNotEmpty() && trimmed != "♪" && !trimmed.all { it == '♪' }
    }
}
