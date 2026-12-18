package com.henriquesebastiao.downtify.core.data.library

import androidx.room.Room
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.offline.OfflineArtwork
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineLyricsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a pinned copy answers when the server can't`() = runBlocking {
        val artwork = OfflineArtwork(RuntimeEnvironment.getApplication(), File(folder.root, "artwork"))
        artwork.store("t1", "[00:01.00]one", "one", null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), DowntifyDatabase::class.java)
            .build()
        val sessions = mockk<SessionStore> { every { current } returns null }
        try {
            val repository = LibraryRepository(database, mockk(), sessions, mockk<ApiFactory>(), artwork, scope)

            val lyrics = repository.lyrics("t1")

            assertTrue(lyrics.isSynced)
            assertEquals("one", lyrics.plain)
        } finally {
            database.close()
            scope.cancel()
        }
    }

    @Test
    fun `with nothing pinned nor on the server the lyrics are empty`() = runBlocking {
        val artwork = OfflineArtwork(RuntimeEnvironment.getApplication(), File(folder.root, "artwork"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), DowntifyDatabase::class.java)
            .build()
        val sessions = mockk<SessionStore> { every { current } returns null }
        try {
            val repository = LibraryRepository(database, mockk(), sessions, mockk<ApiFactory>(), artwork, scope)

            assertTrue(repository.lyrics("t1").isEmpty)
        } finally {
            database.close()
            scope.cancel()
        }
    }
}
