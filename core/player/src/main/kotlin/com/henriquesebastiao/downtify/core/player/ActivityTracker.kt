package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.C
import androidx.media3.common.Player
import com.henriquesebastiao.downtify.core.data.activity.ActivityTrack
import com.henriquesebastiao.downtify.core.data.activity.PlaybackActivityReporter
import com.henriquesebastiao.downtify.core.data.activity.PlaybackActivityState
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.StreamIds
import com.henriquesebastiao.downtify.core.player.sync.SyncGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reports what's playing to the server's Activity page: when a song starts,
 * on pause/resume and stop, and every 30 seconds while playing. The queue goes along only when the song
 * or the queue changed, the player's own volume with every report. In a synchronized group nothing says
 * "stopped" (a song ending or changing is the group's business); the real stop of the service does.
 */
internal class ActivityTracker(
    private val player: Player,
    private val reporter: PlaybackActivityReporter,
    private val scope: CoroutineScope,
    private val gate: SyncGate,
) : Player.Listener {
    private var last: Pair<String?, PlaybackActivityState>? = null
    private var ticker: Job? = null

    /** The server believes something plays or is paused here (the last report wasn't "stopped"). */
    private var announced = false
    private var queueIds: List<String>? = null
    private var queueItemId: String? = null

    fun start() {
        player.addListener(this)
        send()
    }

    /** Reports the current state at once, whatever changed since the last report. */
    fun reportNow() = send(force = true)

    fun stop() {
        player.removeListener(this)
        ticker?.cancel()
        if (announced) {
            announced = false
            // The service's scope dies right after this: say it from one that outlives it, briefly.
            val reporter = reporter
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                withTimeoutOrNull(FINAL_TIMEOUT_MS) { reporter.report(PlaybackActivityState.Stopped, null, 0.0) }
            }
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED,
            )
        ) {
            send()
        }
        // The same song with another queue (a song added, removed, moved): say it.
        if (events.contains(Player.EVENT_TIMELINE_CHANGED) && announced && queueIds != QueueMapping.idsOf(player)) {
            send(force = true)
        }
    }

    private fun currentState(): PlaybackActivityState = when {
        player.currentMediaItem == null || player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED -> PlaybackActivityState.Stopped

        player.playWhenReady -> PlaybackActivityState.Playing

        else -> PlaybackActivityState.Paused
    }

    /** Reports a change of song or state (or anything when [force]); nothing when neither changed. */
    private fun send(force: Boolean = false) {
        val state = currentState()
        val key = player.currentMediaItem?.mediaId to state
        if (!force && key == last) return
        // Nothing was reported yet and nothing plays: no need to say "stopped".
        if (last == null && state == PlaybackActivityState.Stopped) return
        // Streams have no library row to report: keep quiet, like the web player does. In a group the
        // server keeps the last state: nothing says "stopped" (the real stop of the service does).
        if (StreamIds.isStream(player.currentMediaItem?.mediaId) ||
            (state == PlaybackActivityState.Stopped && gate.inGroup)
        ) {
            last = key
            ticker?.cancel()
            return
        }
        last = key
        post(state)
        ticker?.cancel()
        if (state == PlaybackActivityState.Playing) {
            ticker = scope.launch {
                while (isActive) {
                    delay(TICK_MS)
                    post(PlaybackActivityState.Playing)
                }
            }
        }
    }

    private fun post(state: PlaybackActivityState) {
        val item = player.currentMediaItem
        val meta = player.mediaMetadata
        val episode = item?.let(MediaItems::episodeOf)
        val track = item?.let {
            ActivityTrack(
                trackId = it.mediaId.takeIf { id -> episode == null && id.isNotEmpty() },
                file = episode?.file,
                title = meta.title?.toString(),
                artist = meta.artist?.toString(),
                album = meta.albumTitle?.toString(),
                durationSeconds = player.duration.takeIf { d -> d != C.TIME_UNSET }?.let { d -> (d / MS).toInt() },
            )
        }
        val position = player.currentPosition / MS.toDouble()
        val queue = if (state == PlaybackActivityState.Stopped) null else queueIfChanged(item?.mediaId)
        announced = state != PlaybackActivityState.Stopped
        val volume = player.volume
        scope.launch { reporter.report(state, track, position, queue, volume) }
    }

    /** The queue when it (or the playing song) isn't what the server was last told; null otherwise. */
    private fun queueIfChanged(itemId: String?): QueueRef? {
        val ids = QueueMapping.idsOf(player)
        if (ids == queueIds && itemId == queueItemId) return null
        queueIds = ids
        queueItemId = itemId
        return QueueMapping.currentQueue(player, null)
    }

    private companion object {
        const val TICK_MS = 30_000L
        const val MS = 1000L
        const val FINAL_TIMEOUT_MS = 3_000L
    }
}
