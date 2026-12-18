package com.henriquesebastiao.downtify.core.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.henriquesebastiao.downtify.core.data.cast.CastUrlSigner
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.LibrarySnapshot
import com.henriquesebastiao.downtify.core.model.CastMedia
import com.henriquesebastiao.downtify.core.model.SignTarget
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastMediaItemConverterTest {
    private val base = "http://192.168.1.5:8000"
    private val sessions = mockk<SessionStore> { every { current } returns Session(base, "s", "Home", "d1", "tok") }
    private val track = Track(
        id = "t1", file = "A/B/01 - Song.mp3", title = "Song", artist = "A", artists = listOf("A"), album = "B",
        albumArtist = "A", albumId = "al", artistId = "ar", trackNumber = 1, year = "", duration = 90.0,
        codec = "mp3", bitrate = 128_000, sampleRate = 44_100, channels = 2, size = 1, added = 0,
        hasCover = true, playlists = emptyList(),
    )
    private val library = mockk<LibraryRepository> {
        every { library } returns MutableStateFlow(LibrarySnapshot(listOf(track)))
    }
    private val signed = HashMap<SignTarget, String>()
    private val signer = mockk<CastUrlSigner> {
        every { cached(any()) } answers { signed[firstArg()] }
        coEvery { sign(any()) } answers {
            firstArg<Collection<SignTarget>>().forEach {
                signed[it] =
                    CastMedia.absolute(base, it.path + "?exp=1&kid=d1&sig=s")
            }
            signed
        }
    }
    private var queue = emptyList<MediaItem>()
    private val converter = CastMediaItemConverter(signer, sessions, library) { queue }

    @Test
    fun `a library song goes to the receiver signed, in its own type, with its cover`() {
        val item = MediaItems.from(track, base)
        queue = listOf(item)
        val info = converter.toMediaQueueItem(item).media!!
        assertEquals("$base/api/v1/tracks/t1/stream?exp=1&kid=d1&sig=s", info.contentUrl)
        assertEquals("audio/mpeg", info.contentType)
        assertEquals(
            "$base/api/v1/tracks/t1/cover?exp=1&kid=d1&sig=s",
            info.metadata!!.images.single().url.toString(),
        )
    }

    @Test
    fun `taking over a queue signs it in one go`() {
        val other = track.copy(id = "t2")
        every { library.library } returns MutableStateFlow(LibrarySnapshot(listOf(track, other)))
        queue = listOf(MediaItems.from(track, base), MediaItems.from(other, base))
        queue.forEach(converter::toMediaQueueItem)
        coVerify(exactly = 1) { signer.sign(any()) }
    }

    @Test
    fun `back on the phone a song is the library's again`() {
        val item = MediaItems.from(track, base)
        val back = converter.toMediaItem(converter.toMediaQueueItem(item))
        assertEquals("t1", back.mediaId)
        assertEquals(MediaItems.uriFor("t1"), back.localConfiguration?.uri)
    }

    @Test
    fun `an episode is signed by its file and loses the signature coming back`() {
        val url = "$base/downloads/My%20Show/Ep%201.mp3"
        val episode = MediaItem.Builder()
            .setMediaId("episode:7")
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle("Ep 1").setArtworkUri(Uri.parse("https://cdn.test/a.jpg")).build(),
            )
            .build()
        val info = converter.toMediaQueueItem(episode).media!!
        assertEquals(CastMedia.absolute(base, "/downloads/My Show/Ep 1.mp3?exp=1&kid=d1&sig=s"), info.contentUrl)
        assertEquals("audio/mpeg", info.contentType)
        assertEquals("https://cdn.test/a.jpg", info.metadata!!.images.single().url.toString())
        val back = converter.toMediaItem(converter.toMediaQueueItem(episode))
        assertEquals(url, back.localConfiguration?.uri.toString())
    }
}
