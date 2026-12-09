package com.henriquesebastiao.downtify.core.player.sync

import androidx.media3.exoplayer.ExoPlayer
import com.henriquesebastiao.downtify.core.data.devices.DevicesRepository
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.Handover
import com.henriquesebastiao.downtify.core.model.HandoverReason
import com.henriquesebastiao.downtify.core.model.MonotonicClock
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncRole
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.sync.ClockEstimate
import com.henriquesebastiao.downtify.core.model.sync.ClockSample
import com.henriquesebastiao.downtify.core.model.sync.SyncMath
import com.henriquesebastiao.downtify.core.player.PlayerEvent
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Synchronized playback on this device, a port of the web player's `model/sync.js`: it follows the
 * leader (aligned every 250 ms), or leads (reports its state), measures the server clock, hands the lead
 * over, and shows the group as a remote when this member doesn't sound. Everything runs on the main
 * thread, the ExoPlayer's, so there is one thread of decisions.
 */
@Singleton
@Suppress("TooManyFunctions", "LongParameterList")
internal class SyncEngineImpl @Inject constructor(
    private val devices: DevicesRepository,
    private val settings: SettingsRepository,
    private val clock: MonotonicClock,
    private val portFactory: SyncPlayerPortFactory,
    @ApplicationScope appScope: CoroutineScope,
) : SyncEngine {
    private val main = CoroutineScope(appScope.coroutineContext + Dispatchers.Main.immediate)

    private val mutableRemoteView = MutableStateFlow<RemoteView?>(null)
    override val remoteView: StateFlow<RemoteView?> = mutableRemoteView.asStateFlow()

    private val mutableEvents = MutableSharedFlow<PlayerEvent>(extraBufferCapacity = EVENT_BUFFER)
    override val events: SharedFlow<PlayerEvent> = mutableEvents.asSharedFlow()

    private var port: SyncPlayerPort? = null
    private var scope: CoroutineScope? = null
    private var groupJob: Job? = null

    private var group: SyncGroup? = null
    private var role = SyncRole.None
    private var silent = false

    private var samples = emptyList<ClockSample>()
    private var estimate: ClockEstimate? = null

    private var lastState: SyncState? = null
    private var lastStateAt = 0.0
    private var lastLoadKey = ""
    private var lastSeekAt = Double.NEGATIVE_INFINITY
    private var lastLeadAt = Double.NEGATIVE_INFINITY
    private var errHistory = emptyList<Double>()
    private var forceLoad = false
    private var handoverLoadedAt = Double.NEGATIVE_INFINITY
    private var leaderEpoch = 0
    private var handledEpoch = 0

    override fun attach(player: ExoPlayer) = attachPort(portFactory.create(player))

    fun attachPort(newPort: SyncPlayerPort) {
        detach()
        port = newPort
        val job = SupervisorJob()
        val engineScope = CoroutineScope(main.coroutineContext + job)
        scope = engineScope
        newPort.listener = SyncPlayerPort.Listener { if (role == SyncRole.Leader) emitState() }
        engineScope.launch {
            devices.group.combine(devices.selfId) { _, _ -> }.collect {
                applyGroup(devices.group.value, devices.selfId.value, null)
            }
        }
        engineScope.launch { devices.liveEvents.collect(::onLive) }
    }

    override fun detach() {
        teardown()
        port?.listener = null
        scope?.coroutineContext?.get(Job)?.cancel()
        scope = null
        port = null
        group = null
        role = SyncRole.None
        silent = false
        forceLoad = false
        mutableRemoteView.value = null
    }

    // ── Frames ───────────────────────────────────────────────────────────

    private fun onLive(event: PlaybackLiveEvent) {
        when (event) {
            is PlaybackLiveEvent.Sync -> applyGroup(event.group, devices.selfId.value, event.handover)
            is PlaybackLiveEvent.LeaderState -> onLeaderState(event.state)
            is PlaybackLiveEvent.ClockPong -> onPong(event)
            else -> Unit
        }
    }

    private fun onLeaderState(state: SyncState) {
        val current = group ?: return
        if (role != SyncRole.Follower || state.group != current.id) return
        // A state without a way to name its song is of no use.
        if (state.track.file.isNullOrEmpty() && state.track.trackId.isNullOrEmpty()) return
        lastState = state
        lastStateAt = clock.nowMs()
        lastLeadAt = Double.NEGATIVE_INFINITY
        align()
    }

    // ── Clock ────────────────────────────────────────────────────────────

    private fun serverNow(): Double {
        val local = clock.nowMs()
        return local + SyncMath.offsetAt(estimate, local)
    }

    private fun ping() {
        devices.sendClockPing(clock.nowMs())
    }

    private fun onPong(pong: PlaybackLiveEvent.ClockPong) {
        val sample = SyncMath.ntpSample(pong.t0, pong.t1, pong.t2, pong.t3) ?: return
        samples = SyncMath.pushSample(samples, sample)
        estimate = SyncMath.estimateClock(samples)
    }

    // ── Group lifecycle ──────────────────────────────────────────────────

    private fun applyGroup(next: SyncGroup?, selfId: String?, handover: Handover?) {
        val player = port ?: return
        val before = group
        val wasRole = role
        group = next
        role = SyncMath.roleIn(next, selfId)
        if (before?.id != next?.id || wasRole != role) {
            if (wasRole != SyncRole.None) teardown()
            if (role != SyncRole.None) enter(player, handover)
        }
        if (handover != null && role == SyncRole.Leader && handledEpoch != leaderEpoch) {
            handledEpoch = leaderEpoch
            takeOver(player, handover)
        }
        applyOutput(player)
        if (handover != null && role != SyncRole.None && handover.reason !in ASKED) {
            mutableEvents.tryEmit(PlayerEvent.TookOver(deviceName(next?.leader?.id)))
        }
    }

    private fun enter(player: SyncPlayerPort, handover: Handover?) {
        samples = emptyList()
        estimate = null
        player.setRate(1f)
        val engineScope = scope ?: return
        val leading = role == SyncRole.Leader
        groupJob = engineScope.launch {
            launch {
                repeat(PINGS) { i ->
                    if (i > 0) delay(PING_GAP_MS)
                    ping()
                }
                while (true) {
                    delay(CLOCK_MS)
                    ping()
                }
            }
            if (leading) {
                launch {
                    while (true) {
                        delay(EMIT_MS)
                        if (player.isPlaying) emitState()
                    }
                }
            } else {
                launch {
                    while (true) {
                        delay(ALIGN_MS)
                        align()
                    }
                }
            }
        }
        if (leading) {
            leaderEpoch++
            // The lead came with a handover: carry on from what the old leader played, then report.
            // Starting a song of its own (take) wins over the queue the group had.
            if (handover != null) {
                handledEpoch = leaderEpoch
                takeOver(player, handover)
            }
            emitState()
        } else {
            lastState = null
            lastLoadKey = ""
        }
    }

    private fun teardown() {
        groupJob?.cancel()
        groupJob = null
        port?.setRate(null)
        lastState = null
        errHistory = emptyList()
        mutableRemoteView.value = null
    }

    private fun deviceName(id: String?): String {
        if (id == null || id == devices.selfId.value) return ""
        return devices.sessions.value.firstOrNull { it.id == id }?.client
            ?: devices.present.value.firstOrNull { it.id == id }?.label.orEmpty()
    }

    /** This device became the leader through [handover]: carry on from what the old one played. */
    private fun takeOver(player: SyncPlayerPort, handover: Handover) {
        if (handover.reason == HandoverReason.Take) return
        val state = handover.state
        val plan = SyncMath.handoverPlan(handover, serverNow(), player.outputLatencySeconds)
        if (!silent && state != null && SyncMath.sameTrack(player.currentSong, state.track)) {
            val index = plan?.rows?.indexOfFirst { SyncMath.sameTrack(it, state.track) } ?: -1
            if (plan != null && index >= 0) player.adoptQueue(plan.rows, index)
            return
        }
        if (plan == null) return
        handoverLoadedAt = clock.nowMs()
        player.loadQueue(plan.rows, plan.index, plan.at, plan.playing)
    }

    /**
     * A member that doesn't sound holds no audio: its player is emptied and the shared playback shows as a
     * remote. Getting the sound loads the leader's song again.
     */
    private fun applyOutput(player: SyncPlayerPort) {
        val nowSilent = role == SyncRole.Follower && !SyncMath.soundsHere(group, devices.selfId.value)
        if (nowSilent && !silent) player.release()
        if (!nowSilent && silent) {
            mutableRemoteView.value = null
            forceLoad = true
            lastLoadKey = ""
        }
        silent = nowSilent
        if (role == SyncRole.None) forceLoad = false
        if (nowSilent) remoteTick()
    }

    // ── Leader ───────────────────────────────────────────────────────────

    private fun emitState() {
        val player = port ?: return
        val current = group ?: return
        if (role != SyncRole.Leader) return
        val song = player.currentSong ?: return
        devices.sendLeaderState(
            SyncState(
                group = current.id,
                track = song,
                index = player.currentIndex,
                positionSeconds = player.positionSeconds,
                atMs = serverNow(),
                playing = player.isPlaying,
                latencySeconds = player.outputLatencySeconds.coerceIn(0.0, MAX_LATENCY),
                // The instant sent is when the position was read, not when it leaves the speaker.
                out = false,
            ),
        )
    }

    // ── Follower ─────────────────────────────────────────────────────────

    /** The successor asks to lead once the leader has been silent too long. */
    private fun watchLeader() {
        val self = devices.selfId.value ?: return
        if (SyncMath.successorId(group) != self) return
        val now = clock.nowMs()
        if (!SyncMath.leaderSilent(lastState, lastStateAt, now)) return
        if (now - lastLeadAt < SyncMath.LEADER_SILENCE_MS) return
        lastLeadAt = now
        scope?.launch { devices.lead(self) }
    }

    private fun userDelaySeconds() = SyncMath.delaySeconds(settings.syncDelayMs.value)

    private fun align() {
        if (role != SyncRole.Follower) return
        val player = port ?: return
        val state = lastState ?: return
        watchLeader()
        if (silent) {
            remoteTick()
            return
        }
        if (forceLoad || !SyncMath.sameTrack(player.currentSong, state.track)) {
            loadLeaderSong(player, state)
            return
        }
        if (!state.playing) {
            errHistory = emptyList()
            if (player.isPlaying) player.pause()
            player.setRate(1f)
            if (abs(player.positionSeconds - state.positionSeconds) > PAUSED_TOLERANCE) {
                player.seekExact(state.positionSeconds)
            }
            return
        }
        correct(player, state)
    }

    private fun loadLeaderSong(player: SyncPlayerPort, state: SyncState) {
        val key = state.track.file ?: state.track.trackId.orEmpty()
        if (key == lastLoadKey) return
        lastLoadKey = key
        forceLoad = false
        val at = if (state.playing) {
            SyncMath.expectedPosition(state, serverNow(), player.outputLatencySeconds, userDelaySeconds())
        } else {
            state.positionSeconds
        }
        // A song the library doesn't know can't be loaded: nothing to do but wait for the next one.
        if (player.load(state.track, at, state.playing)) {
            lastSeekAt = clock.nowMs()
            errHistory = emptyList()
        }
    }

    private fun correct(player: SyncPlayerPort, state: SyncState) {
        val now = clock.nowMs()
        val expected = SyncMath.expectedPosition(state, serverNow(), player.outputLatencySeconds, userDelaySeconds())
        if (player.isEnded && SyncMath.leaderSilent(state, lastStateAt, now)) {
            goOnWithQueue(player)
            return
        }
        // Free-wheeling past the end of a song the leader never reported ending.
        val length = state.track.durationSeconds
        if (length > 0 && expected > length) return
        // A song that ended here a little before the leader's: wait for the leader's next one.
        if (player.isEnded && length > 0 && expected >= length - 1) return
        // No correction while the audio settles after a jump or while it buffers: its position lies.
        if (player.isBuffering) {
            lastSeekAt = now
            return
        }
        val settled = now - lastSeekAt > SEEK_SETTLE_MS
        val raw = player.positionSeconds - expected
        val smooth = SyncMath.smoothError(errHistory, raw)
        errHistory = smooth.history
        val fix = if (abs(raw) > SyncMath.SEEK_THRESHOLD) {
            SyncMath.correction(raw, expected)
        } else {
            SyncMath.correction(smooth.value, expected, smooth.deadZone)
        }
        if (!player.isPlaying) {
            if (settled) {
                player.seekExact(maxOf(0.0, expected + SyncMath.SEEK_LEAD))
                lastSeekAt = now
                errHistory = emptyList()
            }
            player.play()
            return
        }
        val seek = fix.seek
        if (seek != null && settled) {
            player.seekExact(seek)
            lastSeekAt = now
            errHistory = emptyList()
        }
        player.setRate(fix.rate.toFloat())
    }

    /** The leader is silent and a song ended here: go on with its last known queue. */
    private fun goOnWithQueue(player: SyncPlayerPort) {
        val leaderId = group?.leader?.id ?: return
        val queue = devices.sessions.value.firstOrNull { it.id == leaderId }?.queue ?: return
        val upcoming = queue.items.drop(queue.index + 1).firstOrNull { !it.file.isNullOrEmpty() } ?: return
        if (upcoming.file == lastLoadKey) return
        lastLoadKey = upcoming.file.orEmpty()
        player.load(upcoming, 0.0, true)
    }

    /** Shows the leader's playback here, extrapolated from its last state, on a member that doesn't sound. */
    private fun remoteTick() {
        val state = lastState
        if (state == null) {
            mutableRemoteView.value = null
            return
        }
        val elapsed = if (state.playing) (serverNow() - state.atMs) / MS else 0.0
        mutableRemoteView.value = RemoteView(
            song = state.track,
            positionSeconds = maxOf(0.0, state.positionSeconds + elapsed),
            playing = state.playing,
            leaderName = deviceName(group?.leader?.id),
        )
    }

    private companion object {
        const val ALIGN_MS = 250L
        const val EMIT_MS = 1000L
        const val CLOCK_MS = 2000L
        const val PINGS = 8
        const val PING_GAP_MS = 100L
        const val SEEK_SETTLE_MS = 1000.0
        const val MAX_LATENCY = 1.0
        const val PAUSED_TOLERANCE = 0.05
        const val MS = 1000.0
        const val EVENT_BUFFER = 4

        /** A change the user asked for (Play here, claim, take, leaving) is no news. */
        val ASKED = setOf(HandoverReason.Output, HandoverReason.Claim, HandoverReason.Take, HandoverReason.Leave)
    }
}
