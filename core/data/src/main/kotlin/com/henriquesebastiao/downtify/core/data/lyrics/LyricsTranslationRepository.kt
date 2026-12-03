package com.henriquesebastiao.downtify.core.data.lyrics

import android.util.Log
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.db.LyricsTranslationEntity
import com.henriquesebastiao.downtify.core.model.LyricsTranslationHelper
import com.henriquesebastiao.downtify.core.model.LyricsTranslationKind
import com.henriquesebastiao.downtify.core.model.LyricsTranslationResult
import com.henriquesebastiao.downtify.core.model.LyricsTranslationResult.Error
import com.henriquesebastiao.downtify.core.model.LyricsTranslationResult.NotNeeded
import com.henriquesebastiao.downtify.core.model.LyricsTranslationResult.Translated
import com.henriquesebastiao.downtify.core.model.LyricsTranslationResult.Unavailable
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

@Singleton
class LyricsTranslationRepository @Inject constructor(
    private val db: DowntifyDatabase,
    private val translator: LyricsTranslator,
) {
    suspend fun translations(
        trackId: String,
        lines: List<String>,
        kind: LyricsTranslationKind,
        targetLanguage: String,
    ): LyricsTranslationResult {
        val fingerprint = LyricsTranslationHelper.fingerprint(lines)
        val cached = db.lyricsTranslations().get(trackId, kind.name, targetLanguage)
        if (cached != null && cached.fingerprint == fingerprint) {
            return Translated(Json.decodeFromString(cached.linesJson))
        }

        val (indices, subset) = LyricsTranslationHelper.translatableSubset(lines)
        if (subset.isEmpty()) return NotNeeded

        val source = try {
            translator.detectLanguage(subset.take(DETECT_SAMPLE_LINES).joinToString(" "))
        } catch (e: CancellationException) {
            throw e
        } catch (e: LyricsTranslationException) {
            Log.w(TAG, "Could not detect the lyrics language", e)
            null
        }
        val normalizedSource = source?.let { LyricsTranslationHelper.normalizeLanguageTag(it) }
        if (normalizedSource.isNullOrBlank() || !translator.isSupported(normalizedSource)) return Unavailable
        if (!translator.isSupported(targetLanguage)) return Unavailable
        if (normalizedSource == LyricsTranslationHelper.normalizeLanguageTag(targetLanguage)) return NotNeeded

        return try {
            translator.ensureModelDownloaded(normalizedSource, targetLanguage)
            val translatedSubset = translator.translate(subset, normalizedSource, targetLanguage)
            val aligned = LyricsTranslationHelper.alignTranslations(lines.size, indices, translatedSubset)
            db.lyricsTranslations().upsert(
                LyricsTranslationEntity(
                    trackId = trackId,
                    kind = kind.name,
                    targetLanguage = targetLanguage,
                    sourceLanguage = normalizedSource,
                    fingerprint = fingerprint,
                    linesJson = Json.encodeToString(aligned),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            Translated(aligned)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LyricsTranslationException) {
            Log.w(TAG, "Could not translate the lyrics", e)
            Error(e.message)
        }
    }

    private companion object {
        const val DETECT_SAMPLE_LINES = 5
        const val TAG = "LyricsTranslationRepository"
    }
}
