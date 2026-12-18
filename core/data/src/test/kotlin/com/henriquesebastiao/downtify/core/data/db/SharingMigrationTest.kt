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
class SharingMigrationTest {
    @Test
    fun `version five playlists stay the user's own`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val name = "sharing-migration.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        createFromSchema(file, schema = 5) { old ->
            old.execSQL("INSERT INTO playlists (name, liked, cover, position, trackIds) VALUES ('Mix', 0, '', 0, 'a')")
            old.execSQL("INSERT INTO offline_collections VALUES ('kept', 'Album', 'album', 42)")
        }
        val db = Room.databaseBuilder(context, DowntifyDatabase::class.java, name)
            .addMigrations(MIGRATION_3_4)
            .build()
        try {
            val sqlite = db.openHelper.writableDatabase
            sqlite.query("SELECT name, mine, owner, visibility, sharedWithMe, isNew, hiddenCount FROM playlists").use {
                check(it.moveToFirst())
                assertEquals("Mix", it.getString(0))
                assertEquals(1, it.getInt(1))
                assertEquals("", it.getString(2))
                assertEquals("private", it.getString(3))
                assertEquals(0, it.getInt(4))
                assertEquals(0, it.getInt(5))
                assertEquals(0, it.getInt(6))
            }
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
