package com.henriquesebastiao.downtify.ui.common

import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.ServerUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverUrlsTest {
    private val pinned = mapOf(
        "t1" to "file:///pinned/t1.jpg",
        "album:a1" to "file:///pinned/a1.jpg",
        "artist:ar1" to "file:///pinned/ar1.jpg",
    )
    private val covers = CoverUrls("http://server") { pinned[it] }

    @Test
    fun `a pinned track cover replaces the server's`() {
        assertEquals("file:///pinned/t1.jpg", covers.track(track("t1")))
        assertEquals(ServerUrls.cover("http://server", "t2", ServerUrls.COVER_MEDIUM), covers.track(track("t2")))
    }

    @Test
    fun `an album uses its pinned picture before its cover track's`() {
        assertEquals("file:///pinned/a1.jpg", covers.album("a1", "t1"))
        assertEquals("file:///pinned/t1.jpg", covers.album("a2", "t1"))
    }

    @Test
    fun `an artist uses its pinned picture before its cover track's`() {
        assertEquals("file:///pinned/ar1.jpg", covers.artist("ar1", "t1"))
        assertEquals("file:///pinned/t1.jpg", covers.artist("ar2", "t1"))
    }

    @Test
    fun `a track without a cover and no pinned picture has none`() {
        assertNull(covers.track(track("t2").copy(hasCover = false)))
    }

    @Test
    fun `without a server only pinned pictures are found`() {
        val offline = CoverUrls(null) { pinned[it] }

        assertEquals("file:///pinned/t1.jpg", offline.track(track("t1")))
        assertNull(offline.track(track("t9")))
    }

    @Test
    fun `a playlist falls back to its pinned fallback track`() {
        val playlist = Playlist("Mix", false, "", listOf("t1"))

        assertEquals("file:///pinned/t1.jpg", covers.playlist(playlist, "t1"))
    }

    private fun track(id: String) = Track(
        id = id, file = "$id.flac", title = id, artist = "A", artists = listOf("A"), album = "Album",
        albumArtist = "A", albumId = "a1", artistId = "ar1", trackNumber = 1, year = "2020",
        duration = 1.0, codec = "flac", bitrate = 0, sampleRate = 0, channels = 2, size = 1,
        added = 0, hasCover = true, playlists = emptyList(),
    )
}
