package com.henriquesebastiao.downtify.core.data.video

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.LibrarySnapshot
import com.henriquesebastiao.downtify.core.model.MusicVideo
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.WebApi
import com.henriquesebastiao.downtify.core.network.dto.MusicVideoDto
import com.henriquesebastiao.downtify.core.network.dto.MusicVideosDto
import com.henriquesebastiao.downtify.core.network.dto.SavedMusicVideoDto
import com.henriquesebastiao.downtify.core.network.dto.VideoSongDto
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class MusicVideoRepositoryTest {
    private val api = mockk<WebApi>()
    private val session = mockk<Session>(relaxed = true) { every { baseUrl } returns "https://music.example.org/" }
    private val sessions = mockk<SessionStore> { every { current } answers { this@MusicVideoRepositoryTest.session } }
    private val apis = mockk<ApiFactory> { every { createWeb(any()) } returns api }
    private val track = Track(
        id = "t1", file = "Artist/Album/01 - Song.mp3", title = "Song", artist = "Artist", artists = listOf("Artist"),
        album = "Album", albumArtist = "Artist", albumId = "al", artistId = "ar", trackNumber = 1, year = "",
        duration = 1.0, codec = "mp3", bitrate = 0, sampleRate = 0, channels = 2, size = 100, added = 0,
        hasCover = false, playlists = emptyList(),
    )
    private val library = mockk<LibraryRepository> {
        every { library } returns MutableStateFlow(LibrarySnapshot(listOf(track)))
    }
    private var now = 0L
    private val repository = MusicVideoRepository(sessions, apis, library).also { it.clock = { now } }

    private fun notFound() = HttpException(Response.error<Any>(404, "".toResponseBody()))

    @Test
    fun `a song's video is asked for once`() = runTest {
        coEvery { api.musicVideo(track.file) } returns MusicVideoDto(url = "/api/music-video/file?file=x")
        repeat(3) { assertEquals(MusicVideo("/api/music-video/file?file=x"), repository.videoFor(track.file)) }
        coVerify(exactly = 1) { api.musicVideo(track.file) }
    }

    @Test
    fun `no video is asked again after half a minute`() = runTest {
        coEvery { api.musicVideo(track.file) } throws notFound()
        assertNull(repository.videoFor(track.file))
        now += MusicVideoRepository.RECHECK_MS - 1
        assertNull(repository.videoFor(track.file))
        coVerify(exactly = 1) { api.musicVideo(track.file) }
        // Saved meanwhile: it shows up on the next look.
        coEvery { api.musicVideo(track.file) } returns MusicVideoDto(url = "/v")
        now += 1
        assertEquals("/v", repository.videoFor(track.file)?.path)
    }

    @Test
    fun `the videos list is tied to the library's songs by path`() = runTest {
        coEvery { api.musicVideos() } returns MusicVideosDto(
            listOf(
                SavedMusicVideoDto(file = track.file, url = "/f", poster = "/p", song = VideoSongDto(title = "Song")),
                SavedMusicVideoDto(file = "Elsewhere/Gone.mp3", url = "/g"),
            ),
        )
        val videos = (repository.allVideos() as ServerResult.Ok).value
        assertEquals(listOf("t1", null), videos.map { it.trackId })
        // A row without the song's details still has a title: its file name.
        assertEquals("Gone", videos[1].title)
        assertEquals("https://music.example.org/p", repository.urlOf(videos[0].posterPath))
    }
}
