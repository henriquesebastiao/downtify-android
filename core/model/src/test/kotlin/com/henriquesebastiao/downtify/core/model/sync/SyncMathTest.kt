package com.henriquesebastiao.downtify.core.model.sync

import com.henriquesebastiao.downtify.core.model.Handover
import com.henriquesebastiao.downtify.core.model.HandoverReason
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncMember
import com.henriquesebastiao.downtify.core.model.SyncRole
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.SyncedSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMathTest {
    private fun song(file: String?, id: String? = null) =
        SyncedSong(trackId = id, file = file, title = "", artist = "", album = "", durationSeconds = 200.0)

    private fun state(
        position: Double = 30.0,
        at: Double = 1000.0,
        playing: Boolean = true,
        latency: Double = 0.0,
        out: Boolean = false,
        track: SyncedSong = song("a.mp3"),
    ) = SyncState("g", track, 0, position, at, playing, latency, out)

    private fun group(leader: String, vararg ids: String) = SyncGroup(
        "g",
        SyncMember(leader, leader),
        ids.map { SyncMember(it, it) },
    )

    @Test
    fun `ntp sample from four stamps`() {
        val sample = SyncMath.ntpSample(t0 = 100.0, t1 = 160.0, t2 = 161.0, t3 = 121.0)!!
        assertEquals(20.0, sample.delay, 1e-9)
        assertEquals(50.0, sample.offset, 1e-9)
        assertEquals(121.0, sample.at, 1e-9)
    }

    @Test
    fun `ntp sample rejects impossible order and missing stamps`() {
        assertNull(SyncMath.ntpSample(100.0, 10.0, 5.0, 120.0))
        assertNull(SyncMath.ntpSample(100.0, 10.0, 20.0, 50.0))
        assertNull(SyncMath.ntpSample(Double.NaN, 1.0, 2.0, 3.0))
    }

    @Test
    fun `window keeps the last 30 samples`() {
        var samples = emptyList<ClockSample>()
        repeat(40) { samples = SyncMath.pushSample(samples, ClockSample(1.0, it.toDouble(), it.toDouble())) }
        assertEquals(30, samples.size)
        assertEquals(10.0, samples.first().offset, 0.0)
        assertEquals(samples, SyncMath.pushSample(samples, null))
    }

    @Test
    fun `clock drops slow samples and takes the median of the fastest quarter`() {
        val samples = listOf(
            ClockSample(2.0, 100.0, 1000.0),
            ClockSample(2.0, 102.0, 2000.0),
            ClockSample(2.0, 101.0, 3000.0),
            ClockSample(2.0, 100.0, 4000.0),
            ClockSample(50.0, 900.0, 5000.0),
        )
        val clock = SyncMath.estimateClock(samples)!!
        assertEquals(4, clock.count)
        assertEquals(2.0, clock.delay, 0.0)
        assertEquals(4000.0, clock.at, 0.0)
        assertEquals(0.0, clock.drift, 0.0)
        assertTrue(clock.offset in 100.0..102.0)
        assertNull(SyncMath.estimateClock(emptyList()))
    }

    @Test
    fun `clock estimates a drift over enough time and clamps it`() {
        val samples = (0 until 12).map { ClockSample(1.0, 50.0 + it * 2.0, it * 1500.0) }
        val clock = SyncMath.estimateClock(samples)!!
        // 2 ms per 1500 ms is far past 500 ppm: clamped.
        assertEquals(500.0, clock.driftPpm, 1e-6)
        val few = SyncMath.estimateClock(samples.take(5))!!
        assertEquals(0.0, few.drift, 0.0)
    }

    @Test
    fun `offset extrapolates the drift, at most 30 s`() {
        val clock = ClockEstimate(offset = 10.0, at = 1000.0, drift = 100e-6, delay = 1.0, count = 9)
        assertEquals(10.0, SyncMath.offsetAt(clock, 500.0), 1e-9)
        assertEquals(10.0 + 100e-6 * 10_000, SyncMath.offsetAt(clock, 11_000.0), 1e-9)
        assertEquals(10.0 + 100e-6 * 30_000, SyncMath.offsetAt(clock, 1_000_000.0), 1e-9)
        assertEquals(0.0, SyncMath.offsetAt(null, 5.0), 0.0)
    }

    @Test
    fun `smooth error is the median of the last four`() {
        var history = emptyList<Double>()
        for (err in listOf(0.5, 0.01, 0.012, 0.011, 0.009)) history = SyncMath.smoothError(history, err).history
        assertEquals(listOf(0.01, 0.012, 0.011, 0.009), history)
        val smooth = SyncMath.smoothError(history, Double.NaN)
        assertEquals(0.0105, smooth.value, 1e-9)
    }

    @Test
    fun `dead zone tightens only when the measures are steady`() {
        val steady = SyncMath.smoothError(listOf(0.01, 0.011, 0.012), 0.011)
        assertEquals(SyncMath.STABLE_DEAD_ZONE, steady.deadZone, 0.0)
        val noisy = SyncMath.smoothError(listOf(0.01, 0.05, 0.012), 0.011)
        assertEquals(SyncMath.DEAD_ZONE, noisy.deadZone, 0.0)
        val short = SyncMath.smoothError(emptyList(), 0.01)
        assertEquals(SyncMath.DEAD_ZONE, short.deadZone, 0.0)
        assertTrue(SyncMath.smoothError(emptyList(), Double.NaN).value.isNaN())
    }

    @Test
    fun `delay is clamped to 500 ms`() {
        assertEquals(0.1, SyncMath.delaySeconds(100), 1e-9)
        assertEquals(0.5, SyncMath.delaySeconds(900), 1e-9)
        assertEquals(-0.02, SyncMath.delaySeconds(-20), 1e-9)
    }

    @Test
    fun `expected position adds elapsed time, latencies and the user delay`() {
        val s = state(position = 30.0, at = 1000.0, latency = 0.1)
        assertEquals(30.25 - 0.1 + 0.05 + 0.1, SyncMath.expectedPosition(s, 1250.0, 0.05, 0.1), 1e-9)
    }

    @Test
    fun `out true does not subtract the leader latency again`() {
        val s = state(latency = 0.3, out = true)
        assertEquals(30.0, SyncMath.expectedPosition(s, 1000.0, 0.0, 0.0), 1e-9)
    }

    @Test
    fun `correction seeks past the threshold with a lead`() {
        val fix = SyncMath.correction(err = -25.0, expected = 30.0)
        assertEquals(30.15, fix.seek!!, 1e-9)
        assertEquals(1.0, fix.rate, 0.0)
        assertEquals(0.0, SyncMath.correction(-300.0, -1.0).seek!!, 0.0)
    }

    @Test
    fun `correction bends the speed by at most 5 percent`() {
        assertEquals(0.95, SyncMath.correction(0.1, 30.0).rate, 1e-9)
        assertEquals(1.05, SyncMath.correction(-0.25, 30.0).rate, 1e-9)
        assertEquals(1.0 - 0.1 / 2, SyncMath.correction(0.2, 0.0).rate, 1e-9)
        assertNull(SyncMath.correction(0.1, 30.0).seek)
    }

    @Test
    fun `correction plays at 1 in the dead zone`() {
        assertEquals(1.0, SyncMath.correction(0.005).rate, 0.0)
        assertEquals(1.0, SyncMath.correction(0.014).rate, 0.0)
        assertTrue(SyncMath.correction(0.014, deadZone = SyncMath.STABLE_DEAD_ZONE).rate < 1.0)
        assertEquals(1.0, SyncMath.correction(Double.NaN).rate, 0.0)
    }

    @Test
    fun `same track by file, else by id`() {
        assertTrue(SyncMath.sameTrack(song("a.mp3"), song("a.mp3", "x")))
        assertFalse(SyncMath.sameTrack(song("a.mp3"), song("b.mp3")))
        assertTrue(SyncMath.sameTrack(song(null, "x"), song(null, "x")))
        assertTrue(SyncMath.sameTrack(song("a.mp3", "x"), song(null, "x")))
        assertFalse(SyncMath.sameTrack(song(null, null), song(null, null)))
        assertFalse(SyncMath.sameTrack(null, song("a.mp3")))
    }

    @Test
    fun `roles and sound`() {
        val g = group("a", "a", "me", "c")
        assertEquals(SyncRole.Follower, SyncMath.roleIn(g, "me"))
        assertEquals(SyncRole.Leader, SyncMath.roleIn(g, "a"))
        assertEquals(SyncRole.None, SyncMath.roleIn(g, "zz"))
        assertEquals(SyncRole.None, SyncMath.roleIn(null, "me"))
        assertTrue(SyncMath.soundsHere(g, "me"))
        assertTrue(SyncMath.soundsHere(null, "me"))
        val muted = g.copy(members = g.members.map { if (it.id == "me") it.copy(output = false) else it })
        assertFalse(SyncMath.soundsHere(muted, "me"))
    }

    @Test
    fun `successor is the first member after the leader`() {
        assertEquals("me", SyncMath.successorId(group("a", "a", "me", "c")))
        assertNull(SyncMath.successorId(group("a", "a")))
        assertNull(SyncMath.successorId(null))
    }

    @Test
    fun `leader is silent only while playing and past 4 s`() {
        val playing = state(playing = true)
        assertFalse(SyncMath.leaderSilent(playing, lastAt = 0.0, now = 3900.0))
        assertTrue(SyncMath.leaderSilent(playing, lastAt = 0.0, now = 4001.0))
        assertFalse(SyncMath.leaderSilent(state(playing = false), 0.0, 99_999.0))
        assertFalse(SyncMath.leaderSilent(null, 0.0, 99_999.0))
        assertFalse(SyncMath.leaderSilent(playing, Double.NaN, 99_999.0))
    }

    @Test
    fun `handover plan finds the song and the extrapolated position`() {
        val queue = QueueRef(listOf(song("a.mp3"), song("b.mp3"), song("c.mp3")), 0)
        val handover = Handover("old", HandoverReason.Gone, queue, state(40.0, 1000.0, track = song("b.mp3")))
        val plan = SyncMath.handoverPlan(handover, nowMs = 3000.0)!!
        assertEquals(listOf("a.mp3", "b.mp3", "c.mp3"), plan.rows.map { it.file })
        assertEquals(1, plan.index)
        assertEquals(42.0, plan.at, 1e-9)
        assertTrue(plan.playing)
    }

    @Test
    fun `handover plan of a paused state keeps its position`() {
        val queue = QueueRef(listOf(song("a.mp3")), 0)
        val handover = Handover("old", HandoverReason.Leave, queue, state(40.0, 1000.0, playing = false))
        assertEquals(40.0, SyncMath.handoverPlan(handover, 9000.0)!!.at, 1e-9)
        assertFalse(SyncMath.handoverPlan(handover, 9000.0)!!.playing)
    }

    @Test
    fun `handover plan falls back to the state song, then to the reported index`() {
        val alone = Handover("old", HandoverReason.Gone, null, state(track = song("z.mp3")))
        assertEquals(listOf("z.mp3"), SyncMath.handoverPlan(alone, 1000.0)!!.rows.map { it.file })
        assertNull(SyncMath.handoverPlan(Handover("old", HandoverReason.Gone, null, null), 0.0))
        val queue = QueueRef(listOf(song("a.mp3"), song("b.mp3")), 1)
        val noState = SyncMath.handoverPlan(Handover("old", HandoverReason.Gone, queue, null), 0.0)!!
        assertEquals(1, noState.index)
        assertEquals(0.0, noState.at, 0.0)
        assertNotNull(noState)
    }
}
