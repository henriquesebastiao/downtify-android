package com.henriquesebastiao.downtify.core.data.catalog

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.model.CatalogSource
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AlbumDiscoverRepositoryTest {
    private val server = MockWebServer()
    private val sessions = mockk<SessionStore>()
    private lateinit var repository: AlbumDiscoverRepository

    @Before
    fun setUp() {
        server.start()
        every { sessions.current } returns Session(
            baseUrl = baseUrl(),
            serverId = "server",
            serverName = "Test",
            deviceId = "device",
            token = "device-token",
        )
        repository = AlbumDiscoverRepository(
            sessions = sessions,
            apis = ApiFactory(OkHttpClient(), OkHttpClient()),
        )
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `happy path searches and resolves album tracks`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(albumSearchJson()).build())
        server.enqueue(MockResponse.Builder().code(200).body(albumResolveJson()).build())

        val result = repository.tracksFor("Tides", "Lumen Field")

        assertTrue(result is ServerResult.Ok)
        val discover = (result as ServerResult.Ok).value
        assertEquals("Tides", discover.remoteTitle)
        assertEquals(2, discover.tracks.size)
        assertEquals("Drift", discover.tracks[0].title)
        assertEquals("Currents", discover.tracks[1].title)
        assertEquals(CatalogSource.YouTube, discover.tracks[0].source)
        assertEquals("/api/albums/search", server.takeRequest().url.encodedPath)
        assertEquals("/api/url/resolve", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `picks the exact folded title match`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """[{"album_id":"MPREb_1","name":"Tides (Deluxe)","artist":"Lumen Field","cover_url":"c",
                "year":"2023","url":"$ALBUM_URL1","release_type":"Album"},
                {"album_id":"MPREb_2","name":"Tides","artist":"Lumen Field","cover_url":"c",
                "year":"2023","url":"$ALBUM_URL2","release_type":"Album"}]""",
            ).build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body(albumResolveJson()).build())

        val result = repository.tracksFor("Tides", "Lumen Field")

        assertTrue(result is ServerResult.Ok)
        assertEquals("Tides", (result as ServerResult.Ok).value.remoteTitle)
    }

    @Test
    fun `falls back to the first row when no folded match`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """[{"album_id":"MPREb_1","name":"Other Album","artist":"Another Artist","cover_url":"c",
                "year":"2023","url":"$ALBUM_URL1","release_type":"Album"},
                {"album_id":"MPREb_2","name":"Another Album","artist":"Different Artist","cover_url":"c",
                "year":"2023","url":"$ALBUM_URL2","release_type":"Album"}]""",
            ).build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body(albumResolveJson()).build())

        val result = repository.tracksFor("Tides", "Lumen Field")

        assertTrue(result is ServerResult.Ok)
        assertEquals("Tides", (result as ServerResult.Ok).value.remoteTitle)
        assertEquals("/api/albums/search", server.takeRequest().url.encodedPath)
        assertEquals(ALBUM_URL1, server.takeRequest().url.queryParameter("url"))
    }

    @Test
    fun `kind mismatch returns ServerResult Failed`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(albumSearchJson()).build())
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"kind":"artist","name":"Lumen Field","subtitle":"","cover_url":"c","year":"",
                "tracks":[],"albums":[]}""",
            ).build(),
        )

        val result = repository.tracksFor("Tides", "Lumen Field")

        assertTrue(result is ServerResult.Failed)
    }

    @Test
    fun `a failed search returns ServerResult Failed`() = runTest {
        server.enqueue(MockResponse.Builder().code(500).body("{}").build())

        val result = repository.tracksFor("Tides", "Lumen Field")

        assertTrue(result is ServerResult.Failed)
        assertEquals(500, (result as ServerResult.Failed).status)
    }

    private fun baseUrl() = server.url("/").toString().trimEnd('/')

    private fun albumSearchJson() = """
        [{"album_id":"MPREb_1","name":"Tides","artist":"Lumen Field","cover_url":"c",
         "year":"2023","url":"$ALBUM_URL1","release_type":"Album"}]
    """.trimIndent()

    private fun albumResolveJson() = """
        {"kind":"album","name":"Tides","subtitle":"Lumen Field","cover_url":"c","year":"2023",
         "tracks":[{"song_id":"s1","name":"Drift","artists":["Lumen Field"],"album_name":"Tides",
         "cover_url":"c","duration":200,"url":"https://music.youtube.com/watch?v=s1","source":"youtube"},
         {"song_id":"s2","name":"Currents","artists":["Lumen Field"],"album_name":"Tides",
         "cover_url":"c","duration":210,"url":"https://music.youtube.com/watch?v=s2","source":"youtube"}],
         "albums":[]}
    """.trimIndent()

    private companion object {
        const val ALBUM_URL1 = "https://music.youtube.com/browse/MPREb_1"
        const val ALBUM_URL2 = "https://music.youtube.com/browse/MPREb_2"
    }
}
