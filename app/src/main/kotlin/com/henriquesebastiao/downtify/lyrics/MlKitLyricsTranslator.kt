package com.henriquesebastiao.downtify.lyrics

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.henriquesebastiao.downtify.core.data.lyrics.LyricsTranslationException
import com.henriquesebastiao.downtify.core.data.lyrics.LyricsTranslator
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

@Singleton
class MlKitLyricsTranslator @Inject constructor() : LyricsTranslator {

    override suspend fun detectLanguage(text: String): String? = withContext(Dispatchers.IO) {
        try {
            LanguageIdentification.getClient().use { client ->
                client.identifyLanguage(text).await()
                    .takeIf { it != "und" }
            }
        } catch (e: IOException) {
            throw LyricsTranslationException(cause = e)
        }
    }

    override fun isSupported(languageTag: String): Boolean = TranslateLanguage.getAllLanguages().contains(languageTag)

    override fun supportedTargetLanguages(): List<String> = TranslateLanguage.getAllLanguages().toList()

    override suspend fun ensureModelDownloaded(targetLanguage: String): Unit = withContext(Dispatchers.IO) {
        val options = dummyOptions(targetLanguage)
        try {
            Translation.getClient(options).use { translator ->
                translator.downloadModelIfNeeded().await()
            }
        } catch (e: IOException) {
            throw LyricsTranslationException(cause = e)
        }
    }

    override suspend fun translate(texts: List<String>, sourceLanguage: String, targetLanguage: String): List<String> =
        withContext(Dispatchers.IO) {
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceLanguage)
                .setTargetLanguage(targetLanguage)
                .build()
            try {
                Translation.getClient(options).use { translator ->
                    texts.map { translator.translate(it).await() }
                }
            } catch (e: IOException) {
                throw LyricsTranslationException(cause = e)
            }
        }

    /** A translator with any source language is enough to trigger a target-model download. */
    private fun dummyOptions(targetLanguage: String): TranslatorOptions = TranslatorOptions.Builder()
        .setSourceLanguage(TranslateLanguage.ENGLISH)
        .setTargetLanguage(targetLanguage)
        .build()
}
