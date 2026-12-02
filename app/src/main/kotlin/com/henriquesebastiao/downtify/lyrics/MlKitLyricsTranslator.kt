package com.henriquesebastiao.downtify.lyrics

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.henriquesebastiao.downtify.core.data.lyrics.LyricsTranslationException
import com.henriquesebastiao.downtify.core.data.lyrics.LyricsTranslator
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

@Singleton
class MlKitLyricsTranslator @Inject constructor() : LyricsTranslator {

    // The catch-all is deliberate: ML Kit raises MlKitException (and TranslatorOptions can
    // raise IllegalArgumentException) and neither may escape into the calling coroutine as a
    // fatal error. Cancellation is rethrown first; ensureActive keeps the cancellation cause.
    @Suppress("TooGenericExceptionCaught")
    override suspend fun detectLanguage(text: String): String? = withContext(Dispatchers.IO) {
        try {
            LanguageIdentification.getClient().use { client ->
                client.identifyLanguage(text).await()
                    .takeIf { it != "und" }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw LyricsTranslationException(cause = e)
        }
    }

    override fun isSupported(languageTag: String): Boolean = TranslateLanguage.fromLanguageTag(languageTag) != null

    override fun supportedTargetLanguages(): List<String> = TranslateLanguage.getAllLanguages().toList()

    @Suppress("TooGenericExceptionCaught")
    override suspend fun ensureModelDownloaded(sourceLanguage: String, targetLanguage: String): Unit =
        withContext(Dispatchers.IO) {
            try {
                Translation.getClient(options(sourceLanguage, targetLanguage)).use { translator ->
                    translator.downloadModelIfNeeded().await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                throw LyricsTranslationException(cause = e)
            }
        }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun translate(texts: List<String>, sourceLanguage: String, targetLanguage: String): List<String> =
        withContext(Dispatchers.IO) {
            try {
                Translation.getClient(options(sourceLanguage, targetLanguage)).use { translator ->
                    // A missing model throws from inside translate(), so ensure the pair is present first.
                    translator.downloadModelIfNeeded().await()
                    texts.map { translator.translate(it).await() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                throw LyricsTranslationException(cause = e)
            }
        }

    private fun options(sourceLanguage: String, targetLanguage: String): TranslatorOptions = TranslatorOptions.Builder()
        .setSourceLanguage(sourceLanguage)
        .setTargetLanguage(targetLanguage)
        .build()
}
