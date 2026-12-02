package com.henriquesebastiao.downtify.core.data.podcasts

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.model.ResolvedShow
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.WebSession
import com.henriquesebastiao.downtify.core.network.session.WebSessionSource
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PodcastSubscriptionRepositoryTest {
    private val server = MockWebServer()
    private val sessions = mockk<SessionStore>()
    private val webStore = FakeWebSessionSource()
    private lateinit var repository: PodcastSubscriptionRepository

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
        webStore.save(WebSession(baseUrl(), "maria", "abc123"))
        repository = PodcastSubscriptionRepository(
            sessions = sessions,
            webStore = webStore,
            apis = ApiFactory(OkHttpClient(), OkHttpClient()),
        )
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `a rejected web session is forgotten but the device token is not`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body("""{"detail":"Not signed in"}""").build())

        val result = repository.unsubscribe(7, keepFiles = true)

        assertEquals(ServerResult.WebSessionExpired, result)
        assertNull(webStore.current)
        assertEquals(WebSessionState.SignedOut, repository.webSessionState.value)
        verify(exactly = 0) { sessions.clear(any()) }
    }

    @Test
    fun `subscribing to an already subscribed feed reports it without dropping the session`() = runTest {
        server.enqueue(MockResponse.Builder().code(409).body("""{"detail":"Already subscribed"}""").build())

        val result = repository.subscribe(resolvedShow())

        assertEquals(ServerResult.AlreadySubscribed, result)
        assertEquals("abc123", webStore.current?.cookie)
    }

    @Test
    fun `a rate limited edit carries the server's retry delay`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(429)
                .addHeader("Retry-After", "42")
                .body("""{"detail":"Too many requests"}""")
                .build(),
        )

        val result = repository.edit(showId = 3, retention = 5)

        assertEquals(ServerResult.RateLimited(42), result)
        assertEquals("/api/podcasts/shows/3", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a successful subscribe returns the show and signals a refresh`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(showJson()).build())

        val result = repository.subscribe(resolvedShow(), retention = 5, intervalMinutes = 360)

        assertTrue(result is ServerResult.Ok)
        assertEquals("Radiolab", (result as ServerResult.Ok).value.name)
        assertEquals("/api/podcasts/subscribe", server.takeRequest().url.encodedPath)
        assertEquals(WebSessionState.SignedIn("maria"), repository.webSessionState.value)
    }

    @Test
    fun `signing in stores the cookie and the account name`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Set-Cookie", "downtify_session=fresh; Path=/; HttpOnly; SameSite=Lax")
                .body("""{"signed_in":true,"user":{"username":"maria"}}""")
                .build(),
        )

        val result = repository.signIn("maria", "hunter2")

        assertEquals(SignInResult.Success, result)
        assertEquals("fresh", webStore.current?.cookie)
        assertEquals(WebSessionState.SignedIn("maria"), repository.webSessionState.value)
    }

    @Test
    fun `a wrong password is reported without clearing the session`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body("""{"detail":"Wrong password"}""").build())

        val result = repository.signIn("maria", "nope")

        assertEquals(SignInResult.WrongPassword, result)
        assertEquals("abc123", webStore.current?.cookie)
        verify(exactly = 0) { sessions.clear(any()) }
    }

    private fun baseUrl() = server.url("/").toString().trimEnd('/')

    private fun showJson() = """
        {"id":7,"name":"Radiolab","author":"WNYC Studios","feed_url":"https://feeds.example.com/show.xml",
         "retention":5,"interval_minutes":360,"enabled":true,"episode_count":2,"downloaded_count":0}
    """.trimIndent()

    private fun resolvedShow() = ResolvedShow(
        name = "Radiolab",
        author = "WNYC Studios",
        description = "A show about ideas.",
        artworkUrl = "https://example.com/art.jpg",
        feedUrl = "https://feeds.example.com/show.xml",
        sourceUrl = "",
        episodes = emptyList(),
        matchedEpisodeGuid = null,
        alreadySubscribed = false,
    )

    private class FakeWebSessionSource : WebSessionSource {
        private var value: WebSession? = null

        override val current: WebSession? get() = value

        override fun save(session: WebSession) {
            value = session
        }

        override fun clear() {
            value = null
        }
    }
}
