package com.henriquesebastiao.downtify.core.data.offline

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class OfflineArtworkTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val artwork by lazy { OfflineArtwork(RuntimeEnvironment.getApplication(), folder.root) }

    @Test
    fun `nothing is pinned before a track's extras are fetched`() {
        assertFalse(artwork.pinned("t1"))
        assertNull(artwork.cover("t1"))
        assertNull(artwork.lyrics("t1"))
    }

    @Test
    fun `keeps the lyrics and the cover of a pinned track`() {
        artwork.store("t1", "[00:01.00]one", "one", byteArrayOf(1, 2, 3))

        assertTrue(artwork.pinned("t1"))
        assertEquals(1, artwork.lyrics("t1")?.synced?.size)
        assertEquals("one", artwork.lyrics("t1")?.plain)
        assertTrue(artwork.cover("t1").orEmpty().startsWith("file:"))
    }

    @Test
    fun `a track without lyrics or a cover is still marked as fetched`() {
        artwork.store("t1", "", "", null)

        assertTrue(artwork.pinned("t1"))
        assertNull(artwork.lyrics("t1"))
        assertNull(artwork.cover("t1"))
    }

    @Test
    fun `forgetting a track deletes its files and its cover`() {
        artwork.store("t1", "", "words", byteArrayOf(1))
        artwork.storeCover("album:a1", byteArrayOf(1))

        artwork.delete("t1")

        assertFalse(artwork.pinned("t1"))
        assertNull(artwork.lyrics("t1"))
        assertNull(artwork.cover("t1"))
        assertNotNull(artwork.cover("album:a1"))
    }

    @Test
    fun `a sweep keeps only the extras of the kept keys`() {
        artwork.store("t1", "", "words", byteArrayOf(1))
        artwork.store("t2", "", "words", byteArrayOf(1))
        artwork.storeCover("album:a1", byteArrayOf(1))

        artwork.sweep(setOf("t2", "album:a1"))

        assertFalse(artwork.pinned("t1"))
        assertNull(artwork.cover("t1"))
        assertTrue(artwork.pinned("t2"))
        assertNotNull(artwork.cover("t2"))
        assertNotNull(artwork.cover("album:a1"))
    }

    @Test
    fun `a sweep bumps the covers only when one was dropped`() {
        artwork.store("t1", "", "words", byteArrayOf(1))
        val before = artwork.changes.value

        artwork.sweep(setOf("t1"))

        assertEquals(before, artwork.changes.value)
        artwork.sweep(emptySet())
        assertTrue(artwork.changes.value > before)
    }

    @Test
    fun `a changed cover replaces the one on disk`() {
        artwork.store("t1", "", "", byteArrayOf(1))
        val file = File(folder.root, "covers").listFiles().orEmpty().single()

        artwork.store("t1", "", "", byteArrayOf(2, 2))

        assertEquals(2L, file.length())
    }
}
