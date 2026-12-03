package com.henriquesebastiao.downtify.core.data.lyrics

/** On-device translation seam implemented with ML Kit in :app; tests use a fake. */
interface LyricsTranslator {
    /** Detects the BCP-47 language tag of [text], or null when it cannot be determined. */
    suspend fun detectLanguage(text: String): String?

    /** True when ML Kit can translate from or to [languageTag]. */
    fun isSupported(languageTag: String): Boolean

    /** Languages the on-device translator can target, as BCP-47 tags. */
    fun supportedTargetLanguages(): List<String>

    /** Ensures the on-device models for the [sourceLanguage] to [targetLanguage] pair are downloaded. */
    suspend fun ensureModelDownloaded(sourceLanguage: String, targetLanguage: String)

    /** Translates [texts] from [sourceLanguage] to [targetLanguage]. */
    suspend fun translate(texts: List<String>, sourceLanguage: String, targetLanguage: String): List<String>
}
