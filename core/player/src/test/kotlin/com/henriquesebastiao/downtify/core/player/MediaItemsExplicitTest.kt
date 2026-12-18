package com.henriquesebastiao.downtify.core.player

import com.henriquesebastiao.downtify.core.model.CatalogSource
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaItemsExplicitTest {
    private fun track(explicit: Boolean) = Track(
        id = "t1", file = "t1.mp3", title = "Bad Words", artist = "A", artists = listOf("A"), album = "B",
        albumArtist = "A", albumId = "b", artistId = "a", trackNumber = 1, year = "", duration = 65.0,
        codec = "mp3", bitrate = 0, sampleRate = 44100, channels = 2, size = 1L, added = 0L,
        hasCover = false, playlists = emptyList(), explicit = explicit,
    )

    @Test
    fun `a library track's flag reaches the media session the way Android Auto reads it`() {
        val item = MediaItems.from(track(explicit = true), baseUrl = null)
        assertEquals(1L, item.mediaMetadata.extras?.getLong("android.media.IS_EXPLICIT"))
        assertTrue(MediaItems.isExplicit(item))
        assertTrue(MediaItems.trackFromMetadata(item)!!.explicit)
        assertFalse(MediaItems.isExplicit(MediaItems.from(track(explicit = false), baseUrl = null)))
    }

    @Test
    fun `a streamed song keeps its flag`() {
        val song = RemoteSong(
            id = "v1", title = "Bad Words", artists = listOf("A"), album = "", coverUrl = "", durationSeconds = 65,
            url = "", source = CatalogSource.of("youtube"), previewUrl = "", year = "", raw = "{}", explicit = true,
        )
        assertTrue(MediaItems.streamOf(MediaItems.stream(song, "v1"))!!.explicit)
    }
}
