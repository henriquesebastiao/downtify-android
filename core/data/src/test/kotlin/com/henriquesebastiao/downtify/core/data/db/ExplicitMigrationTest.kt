package com.henriquesebastiao.downtify.core.data.db

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExplicitMigrationTest {
    @Test
    fun `version five gains the explicit flag and resyncs`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val name = "explicit-migration.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        createFromSchema(file, schema = 5) { old ->
            old.execSQL("INSERT INTO sync_state (id, serverId, cursor, syncedAt) VALUES (0, 'srv', 42, 1)")
            old.execSQL("INSERT INTO offline_collections VALUES ('kept', 'Album', 'album', 42)")
        }
        val db = Room.databaseBuilder(context, DowntifyDatabase::class.java, name)
            .addMigrations(MIGRATION_3_4)
            .build()
        try {
            val sqlite = db.openHelper.writableDatabase
            sqlite.query("SELECT serverId, cursor FROM sync_state").use {
                check(it.moveToFirst())
                // Same server, cursor 0: the next sync asks for the whole feed and replaces the tracks.
                assertEquals("srv", it.getString(0))
                assertEquals(0L, it.getLong(1))
            }
            val columns = sqlite.query("PRAGMA table_info(`tracks`)").use { cursor ->
                val column = cursor.getColumnIndexOrThrow("name")
                buildList { while (cursor.moveToNext()) add(cursor.getString(column)) }
            }
            assertEquals(true, "explicit" in columns)
            sqlite.query("SELECT refId FROM offline_collections").use {
                check(it.moveToFirst())
                assertEquals("album", it.getString(0))
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
