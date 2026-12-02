package com.henriquesebastiao.downtify.core.data.lyrics

import androidx.room.Room
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.model.LyricsTranslationKind
import com.henriquesebastiao.downtify.core.model.LyricsTranslationResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LyricsTranslationRepositoryTest {
    private val translator = object : LyricsTranslator {
        override suspend fun detectLanguage(text: String): String = "en"
        override fun isSupported(languageTag: String): Boolean = true
        override fun supportedTargetLanguages(): List<String> = listOf("es")
        override suspend fun ensureModelDownloaded(sourceLanguage: String, targetLanguage: String) {
            // Model is assumed present for tests.
        }

        override suspend fun translate(
            texts: List<String>,
            sourceLanguage: String,
            targetLanguage: String,
        ): List<String> = texts.map { "$it (es)" }
    }

    @Test
    fun `caches aligned translations and returns them on fingerprint match`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, DowntifyDatabase::class.java).build()
        try {
            val repository = LyricsTranslationRepository(db, translator)
            val lines = listOf("Hello", "", "♪", "world")
            val first = repository.translations("t1", lines, LyricsTranslationKind.Synced, "es")
                as LyricsTranslationResult.Translated
            assertEquals(listOf("Hello (es)", "", "", "world (es)"), first.lines)

            val second = repository.translations("t1", lines, LyricsTranslationKind.Synced, "es")
                as LyricsTranslationResult.Translated
            assertEquals(first.lines, second.lines)
        } finally {
            db.close()
        }
    }

    @Test
    fun `returns not needed when source and target are the same`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, DowntifyDatabase::class.java).build()
        try {
            val repository = LyricsTranslationRepository(db, translator)
            val result = repository.translations("t2", listOf("Hello"), LyricsTranslationKind.Plain, "en")
            assertEquals(LyricsTranslationResult.NotNeeded, result)
        } finally {
            db.close()
        }
    }

    @Test
    fun `returns unavailable when the target language is not supported`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, DowntifyDatabase::class.java).build()
        try {
            val strictTranslator = object : LyricsTranslator {
                override suspend fun detectLanguage(text: String): String = "en"
                override fun isSupported(languageTag: String): Boolean = languageTag == "es"
                override fun supportedTargetLanguages(): List<String> = listOf("es")
                override suspend fun ensureModelDownloaded(sourceLanguage: String, targetLanguage: String) = Unit
                override suspend fun translate(
                    texts: List<String>,
                    sourceLanguage: String,
                    targetLanguage: String,
                ): List<String> = texts
            }
            val repository = LyricsTranslationRepository(db, strictTranslator)
            val result = repository.translations("t3", listOf("Hello"), LyricsTranslationKind.Synced, "xx")
            assertEquals(LyricsTranslationResult.Unavailable, result)
        } finally {
            db.close()
        }
    }
}
