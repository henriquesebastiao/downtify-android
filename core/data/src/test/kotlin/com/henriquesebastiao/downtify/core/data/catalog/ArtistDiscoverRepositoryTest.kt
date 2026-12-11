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

class ArtistDiscoverRepositoryTest {
    private val server = MockWebServer()
    private val sessions = mockk<SessionStore>()
    private lateinit var repository: ArtistDiscoverRepository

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
        repository = ArtistDiscoverRepository(
            sessions = sessions,
            apis = ApiFactory(OkHttpClient(), OkHttpClient()),
        )
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `happy path returns top songs and discography albums`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(artistSearchJson()).build())
        server.enqueue(MockResponse.Builder().code(200).body(topSongsJson()).build())
        server.enqueue(MockResponse.Builder().code(200).body(resolveJson()).build())

        val result = repository.moreFrom("Nora Vale")

        assertTrue(result is ServerResult.Ok)
        val discover = (result as ServerResult.Ok).value
        assertEquals("Nora Vale", discover.remoteName)
        assertEquals(1, discover.songs.size)
        assertEquals("Harbor Song", discover.songs.single().title)
        assertEquals(1, discover.albums.size)
        assertEquals("Harbor Nights", discover.albums.single().title)
        assertEquals("/api/artists/search", server.takeRequest().url.encodedPath)
        assertEquals("/api/artists/top_songs/url", server.takeRequest().url.encodedPath)
        assertEquals("/api/url/resolve", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `picks the exact folded name match`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """[{"artist_id":"UC_1","name":"Nora Vale Official","cover_url":"c","url":"$CHANNEL_URL1","source":"youtube"},
                {"artist_id":"UC_2","name":"Nora Vale","cover_url":"c","url":"$CHANNEL_URL2","source":"youtube"}]""",
            ).build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body(topSongsJson()).build())
        server.enqueue(MockResponse.Builder().code(200).body(resolveJson()).build())

        val result = repository.moreFrom("Nora Vale")

        assertTrue(result is ServerResult.Ok)
        assertEquals("Nora Vale", (result as ServerResult.Ok).value.remoteName)
    }

    @Test
    fun `falls back to the first row when no folded match`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """[{"artist_id":"UC_1","name":"Some Other Artist","cover_url":"c", """ +
                    """"url":"$CHANNEL_URL1","source":"youtube"},
                {"artist_id":"UC_2","name":"Another Artist","cover_url":"c", """ +
                    """"url":"$CHANNEL_URL2","source":"youtube"}]""",
            ).build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body(topSongsJson()).build())
        server.enqueue(MockResponse.Builder().code(200).body(resolveJson()).build())

        val result = repository.moreFrom("Nora Vale")

        assertTrue(result is ServerResult.Ok)
        assertEquals("Some Other Artist", (result as ServerResult.Ok).value.remoteName)
    }

    @Test
    fun `a failed search returns ServerResult Failed`() = runTest {
        server.enqueue(MockResponse.Builder().code(500).body("{}").build())

        val result = repository.moreFrom("Nora Vale")

        assertTrue(result is ServerResult.Failed)
        assertEquals(500, (result as ServerResult.Failed).status)
    }

    private fun baseUrl() = server.url("/").toString().trimEnd('/')

    private fun artistSearchJson() = """
        [{"artist_id":"UC_x5XG1OV2P6uZZ5FSM9Ttw","name":"Nora Vale","cover_url":"c",
         "url":"$CHANNEL_URL1","source":"youtube"}]
    """.trimIndent()

    private fun topSongsJson() = """
        {"source":"youtube","artist_id":"UC_x5XG1OV2P6uZZ5FSM9Ttw","name":"Nora Vale","cover_url":"c",
         "songs":[{"song_id":"dQw4w9WgXcQ","name":"Harbor Song","artists":["Nora Vale"],
         "album_name":"Harbor Nights","cover_url":"c","duration":242,
         "url":"https://music.youtube.com/watch?v=dQw4w9WgXcQ","source":"youtube"}]}
    """.trimIndent()

    private fun resolveJson() = """
        {"kind":"artist","name":"Nora Vale","subtitle":"","cover_url":"c","year":"",
         "tracks":[],
         "albums":[{"album_id":"MPREb_1","name":"Harbor Nights","artist":"Nora Vale",
         "cover_url":"c","year":"2021","url":"https://music.youtube.com/browse/MPREb_1",
         "release_type":"Album"}]}
    """.trimIndent()

    private companion object {
        const val CHANNEL_URL1 = "https://music.youtube.com/channel/UC_1"
        const val CHANNEL_URL2 = "https://music.youtube.com/channel/UC_2"
    }
}
