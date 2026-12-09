package com.henriquesebastiao.downtify.core.data.activity

import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.DowntifyApi
import com.henriquesebastiao.downtify.core.network.dto.PlaybackActivityRequest
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Response

class PlaybackActivityReporterTest {
    private val paired = Session("http://localhost", "server", "Test", "device", "test-token")
    private val sessions = mockk<SessionStore> { every { current } returns paired }
    private val api = mockk<DowntifyApi>()
    private val apis = mockk<ApiFactory> { every { create(any()) } returns api }
    private val settings = mockk<SettingsRepository> {
        coEvery { clientId() } returns "me"
        every { playerVolume } returns MutableStateFlow(0.7f)
    }
    private val sent = mutableListOf<PlaybackActivityRequest>()

    init {
        coEvery { api.reportPlayback(capture(sent)) } returns Response.success(Unit)
    }

    private val reporter = PlaybackActivityReporter(sessions, apis, settings)
    private val track = ActivityTrack("t1", "a.mp3", "Roads", "Portishead", "Dummy", 305)

    private fun song(id: String) = SyncedSong(id, "$id.mp3", id, "", "", 10.0)

    @Test
    fun `the report carries the queue, the volume and a fractional position`() = runTest {
        val queue = QueueRef(listOf(song("a"), song("b")), 1)
        reporter.report(PlaybackActivityState.Playing, track, 42.5, queue, 0.25f)
        val request = sent.single()
        assertEquals("me", request.player)
        assertEquals(42.5, request.position, 0.0)
        assertEquals(0.25f, request.volume!!, 0f)
        assertEquals(1, request.queue!!.index)
        assertEquals(listOf("a", "b"), request.queue!!.items.map { it.trackId })
    }

    @Test
    fun `without a queue none is sent, and the saved volume fills in`() = runTest {
        reporter.report(PlaybackActivityState.Paused, track, 3.0)
        val request = sent.single()
        assertNull(request.queue)
        assertEquals(0.7f, request.volume!!, 0f)
        assertEquals(3.0, request.position, 0.0)
    }

    @Test
    fun `a stopped report has an empty track and a queue is cut to 500 around the song`() = runTest {
        val big = QueueRef(List(800) { song("s$it") }, 700)
        reporter.report(PlaybackActivityState.Stopped, track, -4.0, big)
        val request = sent.single()
        assertEquals(0.0, request.position, 0.0)
        assertNull(request.track.title)
        assertEquals(500, request.queue!!.items.size)
        assertEquals("s700", request.queue!!.items[request.queue!!.index].trackId)
    }
}
