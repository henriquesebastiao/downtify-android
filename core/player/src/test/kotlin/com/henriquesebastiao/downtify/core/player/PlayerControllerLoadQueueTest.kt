package com.henriquesebastiao.downtify.core.player

import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The queue mapping behind `PlayerController.loadQueue` and `currentQueue`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerControllerLoadQueueTest {
    private val library = listOf(track("a"), track("b"), track("c"))

    @Test
    fun `unknown songs are dropped and the index follows the same song`() {
        val queue = QueueRef(listOf(song("x"), song("a"), song("y"), song("b")), index = 3)
        val resolved = QueueMapping.resolve(queue, library)!!
        assertEquals(listOf("a", "b"), resolved.tracks.map { it.id })
        assertEquals(1, resolved.index)
    }

    @Test
    fun `an unknown current song falls on the next known one`() {
        val resolved = QueueMapping.resolve(QueueRef(listOf(song("a"), song("y"), song("c")), 1), library)!!
        assertEquals("c", resolved.tracks[resolved.index].id)
    }

    @Test
    fun `an item with only a file is found by file`() {
        val file = SyncedSong(null, "b.flac", "B", "Artist", "Album", 1.0)
        val resolved = QueueMapping.resolve(QueueRef(listOf(file), 0), library)!!
        assertEquals("b", resolved.tracks.single().id)
    }

    @Test
    fun `nothing known means nothing to load`() {
        assertNull(QueueMapping.resolve(QueueRef(listOf(song("x")), 0), library))
        assertNull(QueueMapping.resolve(QueueRef(emptyList(), 0), library))
    }

    @Test
    fun `current queue is capped at 500 around the playing song and skips streams`() {
        val tracks = (0 until 1200).map { track("t$it") }
        val player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).setLooper(Looper.getMainLooper()).build()
        try {
            val stream = androidx.media3.common.MediaItem.Builder()
                .setMediaId(com.henriquesebastiao.downtify.core.model.StreamIds.mediaId("vid"))
                .setUri("https://fixture.test/stream").build()
            val items = tracks.map { MediaItems.from(it, null) } + stream
            player.setMediaItems(items, 600, 0)
            val queue = QueueMapping.currentQueue(player, tracks.associateBy { it.id })!!
            assertEquals(QueueMapping.MAX_ITEMS, queue.items.size)
            assertEquals("t600", queue.items[queue.index].trackId)
            assertEquals("t600.flac", queue.items[queue.index].file)
            assertTrue(queue.items.none { it.trackId?.startsWith("t") != true })
            assertEquals(250, queue.index)
        } finally {
            player.release()
        }
    }

    @Test
    fun `load puts the songs on the player at the index and position`() {
        val player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).setLooper(Looper.getMainLooper()).build()
        try {
            val resolved = QueueMapping.resolve(QueueRef(listOf(song("a"), song("b"), song("c")), 2), library)!!
            QueueMapping.load(player, resolved, "https://fixture.test", 12.5, play = false)
            assertEquals(3, player.mediaItemCount)
            assertEquals(2, player.currentMediaItemIndex)
            assertEquals(12_500L, player.currentPosition)
            assertEquals(false, player.playWhenReady)
        } finally {
            player.release()
        }
    }

    private fun song(id: String) = SyncedSong(id, "$id.flac", id, "Artist", "Album", 120.0)

    private fun track(id: String) = Track(
        id, "$id.flac", id, "Artist", listOf("Artist"), "Album", "Artist",
        "album", "artist", 1, "2026", 120.0, "flac", 0, 44100, 2, 100, 0, false, emptyList(),
    )
}
