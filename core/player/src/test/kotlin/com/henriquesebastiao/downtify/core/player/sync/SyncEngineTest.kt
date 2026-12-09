package com.henriquesebastiao.downtify.core.player.sync

import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.Handover
import com.henriquesebastiao.downtify.core.model.HandoverReason
import com.henriquesebastiao.downtify.core.model.MonotonicClock
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.player.PlayerEvent
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncEngineTest {
    private val dispatcher = StandardTestDispatcher()
    private val devices = FakeDevices()
    private val port = FakePort()
    private val delayMs = MutableStateFlow(0)
    private val clock = object : MonotonicClock {
        override fun nowMs(): Double = dispatcher.scheduler.currentTime.toDouble()
    }
    private lateinit var engine: SyncEngineImpl

    @Before
    fun setUp() {
        kotlinx.coroutines.Dispatchers.setMain(dispatcher)
        val settings = mockk<SettingsRepository>()
        every { settings.syncDelayMs } returns delayMs
        engine = SyncEngineImpl(devices, settings, clock, { port }, CoroutineScope(Job()))
    }

    @After
    fun tearDown() {
        engine.detach()
        kotlinx.coroutines.Dispatchers.resetMain()
    }

    private fun run(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        engine.attachPort(port)
        runCurrent()
        try {
            block()
        } finally {
            // The engine's loops (clock, alignment) never end: stop them before runTest drains the scheduler.
            engine.detach()
        }
    }

    private fun state(
        position: Double = 30.0,
        playing: Boolean = true,
        track: SyncedSong = song("a.mp3"),
        at: Double = 0.0,
        latency: Double = 0.0,
    ) = SyncState("g1", track, 0, position, at, playing, latency, out = false)

    private fun TestScope.join(leader: String, vararg members: String, silent: Set<String> = emptySet()) {
        devices.group.value = group(leader, *members, silent = silent)
        runCurrent()
    }

    private fun TestScope.hear(state: SyncState) {
        devices.emit(PlaybackLiveEvent.LeaderState(state))
        runCurrent()
    }

    // ── Clock ────────────────────────────────────────────────────────────

    @Test
    fun `pings the clock in a burst of 8 then every 2 s`() = run {
        join("a", "a", "me")
        advanceTimeBy(1000)
        assertEquals(8, devices.pings.size)
        advanceTimeBy(4000)
        assertEquals(10, devices.pings.size)
    }

    @Test
    fun `a pong moves the server clock`() = run {
        join("a", "a", "me")
        // Server clock 10 s ahead, no delay: a state stamped 10 s ahead is "now".
        devices.emit(PlaybackLiveEvent.ClockPong(t0 = 0.0, t1 = 10_000.0, t2 = 10_000.0, t3 = 0.0))
        runCurrent()
        port.currentSong = song("a.mp3")
        port.positionSeconds = 30.0
        hear(state(position = 30.0, at = 10_000.0))
        assertTrue(port.seeks.isEmpty())
        assertEquals(1f, port.rates.last())
    }

    // ── Follower ─────────────────────────────────────────────────────────

    private fun TestScope.follow(position: Double) {
        port.currentSong = song("a.mp3")
        port.positionSeconds = position
        join("a", "a", "me")
        port.rates.clear()
    }

    @Test
    fun `a follower 0,3 s off seeks to expected plus the lead`() = run {
        follow(position = 29.7)
        hear(state())
        assertEquals(30.15, port.seeks.single(), 1e-9)
        assertEquals(1f, port.rates.last())
    }

    @Test
    fun `a follower 0,1 s off bends its speed`() = run {
        follow(position = 30.1)
        hear(state())
        assertTrue(port.seeks.isEmpty())
        assertEquals(0.95f, port.rates.last()!!, 1e-5f)
    }

    @Test
    fun `a follower 0,01 s off plays at 1`() = run {
        follow(position = 30.01)
        hear(state())
        assertEquals(1f, port.rates.last())
        assertTrue(port.seeks.isEmpty())
    }

    @Test
    fun `a follower pauses when the leader pauses`() = run {
        follow(position = 10.0)
        hear(state(position = 20.0, playing = false))
        assertEquals(1, port.pauses)
        assertEquals(listOf(20.0), port.seeks)
    }

    @Test
    fun `a follower loads another song once, at the expected position`() = run {
        port.currentSong = song("z.mp3")
        join("a", "a", "me")
        hear(state())
        hear(state())
        advanceTimeBy(500)
        assertEquals(1, port.loads.size)
        assertEquals("a.mp3", port.loads[0].first.file)
        assertEquals(30.0, port.loads[0].second, 1e-9)
        assertTrue(port.loads[0].third)
    }

    @Test
    fun `no second correction right after a jump`() = run {
        follow(position = 5.0)
        hear(state())
        assertEquals(1, port.seeks.size)
        port.positionSeconds = 5.0
        advanceTimeBy(500)
        assertEquals(1, port.seeks.size)
        advanceTimeBy(1000)
        assertEquals(2, port.seeks.size)
    }

    @Test
    fun `realigns every 250 ms extrapolating the last state`() = run {
        follow(position = 30.0)
        hear(state())
        port.rates.clear()
        advanceTimeBy(260)
        // 250 ms later the target is 30.25, so 0.25 behind sits on the edge of the seek threshold.
        assertEquals(1.05f, port.rates.last()!!, 1e-5f)
    }

    @Test
    fun `the user delay shifts the target`() = run {
        follow(position = 30.0)
        delayMs.value = 100
        hear(state())
        // expected 30.1, error -0.1: 5 % faster.
        assertEquals(1.05f, port.rates.last()!!, 1e-5f)
    }

    @Test
    fun `states of another group or without a song are ignored`() = run {
        follow(position = 5.0)
        hear(state().copy(group = "other"))
        hear(state(track = SyncedSong(null, null, "", "", "", 0.0)))
        assertTrue(port.seeks.isEmpty())
    }

    @Test
    fun `a follower never reports a state`() = run {
        follow(position = 30.0)
        hear(state())
        advanceTimeBy(3000)
        assertTrue(devices.sentStates.isEmpty())
    }

    @Test
    fun `leaving the group gives the user speed back`() = run {
        follow(position = 30.0)
        devices.group.value = null
        runCurrent()
        assertNull(port.rates.last())
    }

    // ── Leader ───────────────────────────────────────────────────────────

    @Test
    fun `a leader reports at once and every second while playing`() = run {
        port.currentSong = song("a.mp3")
        port.positionSeconds = 12.5
        join("me", "me", "c")
        assertEquals(1, devices.sentStates.size)
        val first = devices.sentStates[0]
        assertEquals("g1", first.group)
        assertEquals(12.5, first.positionSeconds, 0.0)
        assertTrue(first.playing)
        assertEquals("a.mp3", first.track.file)
        assertEquals(false, first.out)
        advanceTimeBy(3000)
        assertEquals(3, devices.sentStates.size)
    }

    @Test
    fun `a leader reports each play, pause and song change`() = run {
        port.currentSong = song("a.mp3")
        join("me", "me", "c")
        devices.sentStates.clear()
        port.isPlaying = false
        port.listener!!.onPlayerChanged()
        port.currentSong = song("b.mp3")
        port.listener!!.onPlayerChanged()
        assertEquals(listOf(false, false), devices.sentStates.map { it.playing })
        assertEquals("b.mp3", devices.sentStates.last().track.file)
    }

    @Test
    fun `a paused leader stays quiet between events`() = run {
        port.currentSong = song("a.mp3")
        port.isPlaying = false
        join("me", "me", "c")
        devices.sentStates.clear()
        advanceTimeBy(3000)
        assertTrue(devices.sentStates.isEmpty())
    }

    @Test
    fun `the latency sent stays within 1 s and out is never set`() = run {
        port.currentSong = song("a.mp3")
        port.outputLatencySeconds = 5.0
        join("me", "me", "c")
        assertEquals(1.0, devices.sentStates.single().latencySeconds, 0.0)
        assertEquals(false, devices.sentStates.single().out)
    }

    @Test
    fun `a leader on a stream sends nothing`() = run {
        port.currentSong = null
        join("me", "me", "c")
        assertTrue(devices.sentStates.isEmpty())
    }

    // ── Handover ─────────────────────────────────────────────────────────

    private val queue = QueueRef(listOf(song("a.mp3"), song("b.mp3"), song("c.mp3")), 0)

    private fun handover(reason: HandoverReason) = Handover("old", reason, queue, state(40.0, track = song("b.mp3")))

    private fun TestScope.collectEvents(): List<PlayerEvent> {
        val got = mutableListOf<PlayerEvent>()
        backgroundScope.launch { engine.events.collect { got += it } }
        runCurrent()
        return got
    }

    private fun TestScope.takeLead(reason: HandoverReason) {
        join("a", "a", "me", "c")
        devices.group.value = group("me", "me", "c")
        devices.emit(PlaybackLiveEvent.Sync(group("me", "me", "c"), handover(reason)))
        runCurrent()
    }

    @Test
    fun `the new leader loads the queue where the old one was, and tells`() = run {
        val events = collectEvents()
        port.currentSong = song("z.mp3")
        takeLead(HandoverReason.Gone)
        val (rows, index) = port.queues.single()
        assertEquals(listOf("a.mp3", "b.mp3", "c.mp3"), rows.map { it.file })
        assertEquals(1, index)
        assertEquals(40.0, port.positionSeconds, 1e-9)
        assertEquals(listOf<PlayerEvent>(PlayerEvent.TookOver("")), events)
        assertTrue(devices.sentStates.isNotEmpty())
    }

    @Test
    fun `a new leader already on that song keeps the sound and swaps the queue`() = run {
        port.currentSong = song("b.mp3")
        takeLead(HandoverReason.Gone)
        assertTrue(port.queues.isEmpty())
        val (rows, index) = port.adopted.single()
        assertEquals(3, rows.size)
        assertEquals(1, index)
    }

    @Test
    fun `a chosen output loads the queue and tells nothing`() = run {
        val events = collectEvents()
        port.currentSong = song("z.mp3")
        takeLead(HandoverReason.Output)
        assertEquals(1, port.queues.size)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `a take keeps the song the device started`() = run {
        val events = collectEvents()
        port.currentSong = song("z.mp3")
        takeLead(HandoverReason.Take)
        assertTrue(port.queues.isEmpty())
        assertTrue(port.adopted.isEmpty())
        assertTrue(events.isEmpty())
    }

    @Test
    fun `a handover frame that comes after the group is still applied`() = run {
        port.currentSong = song("z.mp3")
        join("a", "a", "me", "c")
        // The repository's group changes first, the frame with its handover right behind.
        devices.group.value = group("me", "me", "c")
        runCurrent()
        assertTrue(port.queues.isEmpty())
        devices.emit(PlaybackLiveEvent.Sync(group("me", "me", "c"), handover(HandoverReason.Gone)))
        runCurrent()
        assertEquals(1, port.queues.size)
    }

    @Test
    fun `a follower says who took over`() = run {
        val events = collectEvents()
        devices.sessions.value = listOf(
            com.henriquesebastiao.downtify.core.model.PlaybackSession(
                "b", "b", "Pixel", song("a.mp3"), false, 0.0, null, null, false,
            ),
        )
        join("a", "a", "me", "b")
        devices.emit(PlaybackLiveEvent.Sync(group("b", "b", "me"), handover(HandoverReason.Gone)))
        runCurrent()
        assertTrue(port.queues.isEmpty())
        assertEquals(listOf<PlayerEvent>(PlayerEvent.TookOver("Pixel")), events)
    }

    // ── Silent leader ────────────────────────────────────────────────────

    @Test
    fun `the successor asks for the lead after 4 s, then every 4 s`() = run {
        follow(position = 30.0)
        devices.group.value = group("a", "a", "me", "c")
        hear(state())
        advanceTimeBy(3900)
        assertTrue(devices.leads.isEmpty())
        advanceTimeBy(400)
        assertEquals(listOf("me"), devices.leads)
        advanceTimeBy(4000)
        assertEquals(2, devices.leads.size)
        // Meanwhile nobody stopped playing.
        assertEquals(0, port.pauses)
    }

    @Test
    fun `the other members wait`() = run {
        port.currentSong = song("a.mp3")
        port.positionSeconds = 30.0
        join("a", "a", "c", "me")
        hear(state())
        advanceTimeBy(9000)
        assertTrue(devices.leads.isEmpty())
        assertEquals(0, port.pauses)
    }

    @Test
    fun `a leader that spoke again resets the wait`() = run {
        follow(position = 30.0)
        hear(state())
        advanceTimeBy(3000)
        hear(state(at = 3000.0))
        advanceTimeBy(3000)
        assertTrue(devices.leads.isEmpty())
    }

    // ── Member that does not sound ───────────────────────────────────────

    @Test
    fun `a silent member loads nothing and shows the shared playback`() = run {
        port.currentSong = song("z.mp3")
        join("a", "a", "me", silent = setOf("me"))
        assertEquals(1, port.releases)
        assertNull(engine.remoteView.value)
        hear(state(position = 30.0, at = 0.0))
        advanceTimeBy(2010)
        assertTrue(port.loads.isEmpty())
        assertTrue(port.seeks.isEmpty())
        assertEquals(0, port.plays)
        val view = engine.remoteView.value!!
        assertEquals("a.mp3", view.song.file)
        assertTrue(view.playing)
        assertEquals(32.0, view.positionSeconds, 0.3)
    }

    @Test
    fun `a silent member that gets the sound loads the leader's song`() = run {
        join("a", "a", "me", silent = setOf("me"))
        hear(state(position = 30.0, at = 0.0))
        devices.group.value = group("a", "a", "me")
        runCurrent()
        assertNull(engine.remoteView.value)
        hear(state(position = 30.0, at = 0.0))
        assertEquals(1, port.loads.size)
        assertEquals("a.mp3", port.loads[0].first.file)
    }
}
