package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.PodcastEditRequest
import com.henriquesebastiao.downtify.core.network.dto.PodcastSubscribeRequest
import com.henriquesebastiao.downtify.core.network.dto.WebLoginRequest
import com.henriquesebastiao.downtify.core.network.session.OriginInterceptor
import com.henriquesebastiao.downtify.core.network.session.WebSession
import com.henriquesebastiao.downtify.core.network.session.WebSessionAuthInterceptor
import com.henriquesebastiao.downtify.core.network.session.WebSessionCookieJar
import com.henriquesebastiao.downtify.core.network.session.WebSessionSource
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class PodcastSessionApiTest {
    private val server = MockWebServer()
    private val store = FakeWebSessionStore()
    private lateinit var api: PodcastSessionApi

    @Before
    fun setUp() {
        server.start()
        val client = OkHttpClient.Builder()
            .cookieJar(WebSessionCookieJar(store))
            .addInterceptor(OriginInterceptor(store))
            .addInterceptor(WebSessionAuthInterceptor(store))
            .build()
        api = Retrofit.Builder()
            .baseUrl(server.url("/").toString())
            .client(client)
            .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(PodcastSessionApi::class.java)
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `login captures the cookie and later calls carry it without a bearer`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Set-Cookie", "downtify_session=abc123; Path=/; Max-Age=2592000; HttpOnly; SameSite=Lax")
                .body("""{"signed_in":true,"user":{"username":"maria"}}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body(showJson()).build())

        val login = api.login(WebLoginRequest("maria", "hunter2"))
        assertEquals(200, login.code())
        assertTrue(login.body()?.signedIn == true)
        store.save(WebSession(server.url("/").toString().trimEnd('/'), "maria", "abc123"))

        api.subscribe(
            PodcastSubscribeRequest(
                feedUrl = "https://feeds.example.com/show.xml",
                name = "Radiolab",
                author = "WNYC Studios",
                retention = 5,
                intervalMinutes = 360,
            ),
        )

        val loginRequest = server.takeRequest()
        assertEquals("/api/auth/login", loginRequest.url.encodedPath)
        assertEquals("POST", loginRequest.method)

        val subscribe = server.takeRequest()
        assertEquals("/api/podcasts/subscribe", subscribe.url.encodedPath)
        assertNull("no Bearer on a cookie call", subscribe.headers["Authorization"])
        assertEquals("downtify_session=abc123", subscribe.headers["Cookie"])
        assertEquals(server.url("/").toString().trimEnd('/'), subscribe.headers["Origin"])

        val body = Json.parseToJsonElement(subscribe.body!!.utf8()).jsonObject
        assertEquals("https://feeds.example.com/show.xml", body["feed_url"]!!.jsonPrimitive.content)
        assertEquals("Radiolab", body["name"]!!.jsonPrimitive.content)
        assertEquals("WNYC Studios", body["author"]!!.jsonPrimitive.content)
        assertEquals("5", body["retention"]!!.jsonPrimitive.content)
        assertEquals("360", body["interval_minutes"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a 409 means already subscribed`() = runTest {
        store.save(WebSession(server.url("/").toString().trimEnd('/'), "maria", "abc123"))
        server.enqueue(MockResponse.Builder().code(409).body("""{"detail":"Already subscribed"}""").build())

        val error = runCatching {
            api.subscribe(PodcastSubscribeRequest("https://feeds.example.com/show.xml", "Radiolab"))
        }.exceptionOrNull()

        assertTrue(error is HttpException)
        assertEquals(409, (error as HttpException).code())
    }

    @Test
    fun `edit sends only the fields it was given`() = runTest {
        store.save(WebSession(server.url("/").toString().trimEnd('/'), "maria", "abc123"))
        server.enqueue(MockResponse.Builder().code(200).body(showJson()).build())

        api.editShow(7, PodcastEditRequest(retention = 10, enabled = false))

        val request = server.takeRequest()
        assertEquals("/api/podcasts/shows/7", request.url.encodedPath)
        assertEquals("PATCH", request.method)
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("10", body["retention"]!!.jsonPrimitive.content)
        assertEquals("false", body["enabled"]!!.jsonPrimitive.content)
        assertTrue("interval_minutes" !in body)
    }

    private fun showJson() = """
        {"id":7,"name":"Radiolab","author":"WNYC Studios","feed_url":"https://feeds.example.com/show.xml",
         "retention":5,"interval_minutes":360,"enabled":true,"episode_count":2,"downloaded_count":0}
    """.trimIndent()

    private class FakeWebSessionStore : WebSessionSource {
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
