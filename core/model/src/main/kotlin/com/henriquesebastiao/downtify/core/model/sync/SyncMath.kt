package com.henriquesebastiao.downtify.core.model.sync

import com.henriquesebastiao.downtify.core.model.Handover
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncRole
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.SyncedSong
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One NTP exchange reduced to what the clock needs (ms): round trip, server clock minus ours, and when. */
data class ClockSample(val delay: Double, val offset: Double, val at: Double)

/** The clock drawn from a window of samples: [offset] holds at [at]; [drift] is a ratio (ppm / 1e6). */
data class ClockEstimate(val offset: Double, val at: Double, val drift: Double, val delay: Double, val count: Int) {
    val driftPpm: Double get() = drift * 1e6
}

/** What a follower does about its error: [seek] (seconds) only for a large one, else bend to [rate]. */
data class Correction(val rate: Double, val seek: Double? = null)

/** The smoothed position error: [value] is the median of [history]; [deadZone] the zone to use. */
data class SmoothedError(val history: List<Double>, val value: Double, val deadZone: Double)

/** What a new leader loads from a handover. */
data class HandoverPlan(val rows: List<SyncedSong>, val index: Int, val at: Double, val playing: Boolean)

/**
 * Synchronized playback: the maths a follower uses to stay with the leader, ported one to one from the
 * web player (`frontend/src/lib/sync.js`). Pure. Positions are in seconds, clocks in milliseconds.
 */
@Suppress("TooManyFunctions")
object SyncMath {
    /** Past this error (seconds) a follower jumps instead of bending its speed. */
    const val SEEK_THRESHOLD = 0.25

    /** Under this error (seconds) a follower is in sync: speed 1. */
    const val DEAD_ZONE = 0.015

    /** How far past the target a jump lands, to cover the time it takes. */
    const val SEEK_LEAD = 0.15

    /** Largest speed change used to catch up, either way. */
    const val MAX_RATE_SHIFT = 0.05

    /** The most the user can shift this device, in ms either way. */
    const val MAX_DELAY_MS = 500

    /** Under this error (seconds) the measures are stable: a tighter zone. */
    const val STABLE_DEAD_ZONE = 0.01

    /** The last measures must spread no more than this (seconds) to be stable. */
    const val STABLE_SPREAD = 0.008

    /** How many of the last position errors are smoothed together. */
    const val ERROR_WINDOW = 4

    /** Clock samples kept (a sliding window). */
    const val CLOCK_WINDOW = 30

    /** A sample slower than this many times the best round trip is dropped. */
    const val OUTLIER_FACTOR = 3.0

    /** Floor (ms) for the best round trip. */
    const val MIN_DELAY_FLOOR_MS = 2.0

    /** The drift is only estimated over this much time (ms) and this many samples. */
    const val DRIFT_MIN_SPAN_MS = 10_000.0
    const val DRIFT_MIN_SAMPLES = 8

    /** A clock never drifts more than this (parts per million). */
    const val MAX_DRIFT_PPM = 500.0

    /** The drift is extrapolated no further than this past the last sample (ms). */
    const val MAX_EXTRAPOLATION_MS = 30_000.0

    /** A leader that sent nothing for this long, while playing, is gone (ms). */
    const val LEADER_SILENCE_MS = 4000.0

    private const val PPM = 1e6

    private fun clamp(value: Double, low: Double, high: Double) = min(high, max(low, value))

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size shr 1
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
    }

    private fun Double.finiteOrZero() = if (isFinite()) this else 0.0

    /**
     * One NTP exchange: `t0` sent, `t1` the server received, `t2` it answered, `t3` received (ms). Null
     * when a stamp is missing or the order is impossible.
     */
    fun ntpSample(t0: Double, t1: Double, t2: Double, t3: Double): ClockSample? {
        if (listOf(t0, t1, t2, t3).any { !it.isFinite() } || t3 < t0 || t2 < t1) return null
        return ClockSample(
            delay = max(0.0, t3 - t0 - (t2 - t1)),
            offset = (t1 - t0 + (t2 - t3)) / 2,
            at = t3,
        )
    }

    /** The window with [sample] added, the oldest ones dropped. */
    fun pushSample(samples: List<ClockSample>, sample: ClockSample?, size: Int = CLOCK_WINDOW): List<ClockSample> =
        if (sample == null) samples else (samples + sample).takeLast(size)

    private fun slope(points: List<Pair<Double, Double>>): Double {
        val n = points.size
        val mx = points.sumOf { it.first } / n
        val my = points.sumOf { it.second } / n
        var num = 0.0
        var den = 0.0
        for ((x, y) in points) {
            num += (x - mx) * (y - my)
            den += (x - mx) * (x - mx)
        }
        return if (den != 0.0) num / den else 0.0
    }

    /**
     * The clock from a window of samples: those slower than 3 times the best round trip are rejected; the
     * drift is the slope of the offset over time on the rest (when they cover enough time); the offset is
     * the median over the quarter with the smallest delay, each brought to the last sample's time by the
     * drift. Null without a sample.
     */
    fun estimateClock(samples: List<ClockSample>): ClockEstimate? {
        val valid = samples.filter { it.delay.isFinite() && it.offset.isFinite() && it.at.isFinite() }
        if (valid.isEmpty()) return null
        val best = valid.minOf { it.delay }
        val limit = OUTLIER_FACTOR * max(best, MIN_DELAY_FLOOR_MS)
        val kept = valid.filter { it.delay <= limit }
        val last = kept.maxOf { it.at }
        var drift = 0.0
        val span = last - kept.minOf { it.at }
        if (kept.size >= DRIFT_MIN_SAMPLES && span >= DRIFT_MIN_SPAN_MS) {
            drift = slope(kept.map { it.at to it.offset })
            drift = clamp(drift, -MAX_DRIFT_PPM / PPM, MAX_DRIFT_PPM / PPM)
        }
        val quarter = kept.sortedBy { it.delay }.take(max(1, ceil(kept.size / 4.0).toInt()))
        return ClockEstimate(
            offset = median(quarter.map { it.offset + drift * (last - it.at) }),
            at = last,
            drift = drift,
            delay = best,
            count = kept.size,
        )
    }

    /** The server clock minus ours at local time [local], drift extrapolated. */
    fun offsetAt(estimate: ClockEstimate?, local: Double): Double {
        if (estimate == null) return 0.0
        val since = clamp(local - estimate.at, 0.0, MAX_EXTRAPOLATION_MS)
        return estimate.offset + estimate.drift * since
    }

    /**
     * Smooths the position error: the last measures [history] plus [err], their median as `value`, and the
     * dead zone to use: tighter (10 ms) while the last measures are steady.
     */
    fun smoothError(history: List<Double>, err: Double, size: Int = ERROR_WINDOW): SmoothedError {
        val list = if (err.isFinite()) (history + err).takeLast(size) else history
        if (list.isEmpty()) return SmoothedError(emptyList(), Double.NaN, DEAD_ZONE)
        val steady = list.size >= size && list.max() - list.min() <= STABLE_SPREAD
        return SmoothedError(list, median(list), if (steady) STABLE_DEAD_ZONE else DEAD_ZONE)
    }

    /** The user's "Sync delay" in seconds, from a value in ms kept to the +-500 ms range. */
    fun delaySeconds(ms: Int): Double = ms.coerceIn(-MAX_DELAY_MS, MAX_DELAY_MS) / 1000.0

    /**
     * Where this device's audio should be right now. [state] is the leader's last `sync_state`, [nowMs] the
     * server time now, [latSelf] this device's output latency and [offsetUser] its manual delay (seconds).
     * With `out` the state's `atMs` is already the instant the sound leaves the leader's speaker, so its
     * latency is not subtracted again.
     */
    fun expectedPosition(state: SyncState, nowMs: Double, latSelf: Double = 0.0, offsetUser: Double = 0.0): Double {
        val latency = if (state.out) 0.0 else state.latencySeconds.finiteOrZero()
        val elapsed = if (state.atMs.isFinite()) (nowMs - state.atMs) / 1000 else 0.0
        return state.positionSeconds.finiteOrZero() + elapsed + (latSelf.finiteOrZero() - latency) + offsetUser
    }

    /**
     * What a follower does about [err] (its position minus the expected one; positive = ahead). A large
     * error gives a seek to [expected] plus a small lead; otherwise the speed bends by at most 5 %, and a
     * device within [deadZone] plays at 1.
     */
    fun correction(err: Double, expected: Double = 0.0, deadZone: Double = DEAD_ZONE): Correction {
        if (!err.isFinite()) return Correction(1.0)
        val size = abs(err)
        return when {
            size > SEEK_THRESHOLD -> Correction(1.0, max(0.0, expected + SEEK_LEAD))
            size > deadZone -> Correction(1 - clamp(err / 2, -MAX_RATE_SHIFT, MAX_RATE_SHIFT))
            else -> Correction(1.0)
        }
    }

    private fun songKey(song: SyncedSong?): String = when {
        song == null -> ""
        !song.file.isNullOrEmpty() -> "file:${song.file}"
        !song.trackId.isNullOrEmpty() -> "id:${song.trackId}"
        else -> ""
    }

    /**
     * Whether two songs are the same: by file, else by track id. (The web compares the keys alone; here a
     * song that has both also matches one that only has the id, as a library row meets a `sync_state`.)
     */
    fun sameTrack(a: SyncedSong?, b: SyncedSong?): Boolean {
        val keyA = songKey(a)
        if (keyA.isNotEmpty() && keyA == songKey(b)) return true
        val id = a?.trackId
        return !id.isNullOrEmpty() && id == b?.trackId
    }

    /** Whether [group] has the member with id [selfId]. */
    fun inGroup(group: SyncGroup?, selfId: String?): Boolean =
        group != null && selfId != null && group.members.any { it.id == selfId }

    /** The group's role for the member [selfId]. */
    fun roleIn(group: SyncGroup?, selfId: String?): SyncRole = when {
        !inGroup(group, selfId) -> SyncRole.None
        group?.leader?.id == selfId -> SyncRole.Leader
        else -> SyncRole.Follower
    }

    /**
     * Whether [selfId] sounds: out of a group it always does; a member sounds unless the group says
     * `output: false`.
     */
    fun soundsHere(group: SyncGroup?, selfId: String?): Boolean =
        group?.members?.firstOrNull { it.id == selfId }?.output != false

    /** The member that takes over when the leader goes: the first one after it; null when nobody is left. */
    fun successorId(group: SyncGroup?): String? {
        val leader = group?.leader?.id
        return group?.members?.firstOrNull { it.id.isNotEmpty() && it.id != leader }?.id
    }

    /**
     * Whether the leader fell silent: its last `sync_state` said it played and nothing came since
     * [silenceMs]. [lastAt] is when it arrived (local ms).
     */
    fun leaderSilent(state: SyncState?, lastAt: Double, now: Double, silenceMs: Double = LEADER_SILENCE_MS): Boolean {
        if (state == null || !state.playing || !lastAt.isFinite()) return false
        return now - lastAt > silenceMs
    }

    /**
     * What a new leader loads from a [handover]: the known queue (items with a file), the index of the
     * song the old leader played and the position it has reached by [nowMs]. Null without a queue.
     */
    fun handoverPlan(handover: Handover, nowMs: Double, latSelf: Double = 0.0): HandoverPlan? {
        val state = handover.state
        var items = handover.queue?.items.orEmpty().filter { !it.file.isNullOrEmpty() }
        if (items.isEmpty() && state != null && !state.track.file.isNullOrEmpty()) items = listOf(state.track)
        if (items.isEmpty()) return null
        var index = if (state != null) items.indexOfFirst { sameTrack(it, state.track) } else -1
        if (index < 0) {
            val reported = handover.queue?.items?.getOrNull(handover.queue.index)
            index = max(0, items.indexOf(reported))
        }
        val at = when {
            state == null -> 0.0
            state.playing -> max(0.0, expectedPosition(state, nowMs, latSelf, 0.0))
            else -> max(0.0, state.positionSeconds.finiteOrZero())
        }
        return HandoverPlan(items, index, at, state?.playing ?: true)
    }
}
