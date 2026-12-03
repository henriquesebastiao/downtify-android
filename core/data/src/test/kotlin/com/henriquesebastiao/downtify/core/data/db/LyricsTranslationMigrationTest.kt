package com.henriquesebastiao.downtify.core.data.db

import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LyricsTranslationMigrationTest {
    @Test
    fun `version six keeps lyrics offsets and adds the translations table`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "lyrics-translation-migration.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        createFromSchema(file, schema = 5) { old ->
            old.execSQL("INSERT INTO lyrics_offsets VALUES ('kept', 1250)")
        }
        val database = Room.databaseBuilder(context, DowntifyDatabase::class.java, name).build()
        try {
            assertEquals(1250L, database.lyricsOffsets().get("kept"))
            assertNull(database.lyricsTranslations().get("kept", "Synced", "es"))
            database.lyricsTranslations().upsert(
                LyricsTranslationEntity(
                    trackId = "kept",
                    kind = "Synced",
                    targetLanguage = "es",
                    sourceLanguage = "en",
                    fingerprint = "abc",
                    linesJson = "[]",
                    createdAt = 1L,
                ),
            )
            assertNotNull(database.lyricsTranslations().get("kept", "Synced", "es"))
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
