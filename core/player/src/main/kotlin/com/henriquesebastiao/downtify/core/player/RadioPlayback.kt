package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import com.henriquesebastiao.downtify.core.data.radio.RadioRepository
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Owned by the MediaLibraryService, not a screen or a second player. */
@UnstableApi
internal class RadioPlayback(
    private val player: ExoPlayer,
    private val repository: RadioRepository,
    private val sessions: SessionStore,
    private val scope: CoroutineScope,
) : Player.Listener {
    private data class Queue(
        val items: List<MediaItem>,
        val index: Int,
        val position: Long,
        val order: IntArray,
        val shuffle: Boolean,
        val repeat: Int,
        val speed: Float,
        val metadata: MediaMetadata,
    )
    private var saved: Queue? = null
    private var poll: Job? = null
    private val mutex = Mutex()
    private var changing = false
    private var generation = 0
    init {
        player.addListener(this)
    }

    suspend fun start() = mutex.withLock {
        if (RadioItems.isRadio(player.currentMediaItem?.mediaId)) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
            return@withLock
        }
        val run = generation
        val expected = sessions.current ?: throw IOException("Not paired")
        repository.prepare()
        if (sessions.current != expected) throw IOException("Association changed")
        if (run != generation) return@withLock
        saved = Queue(
            (0 until player.mediaItemCount).map(player::getMediaItemAt),
            player.currentMediaItemIndex,
            player.currentPosition.coerceAtLeast(0),
            PlayOrder.shuffled(player.currentTimeline).toIntArray(),
            player.shuffleModeEnabled,
            player.repeatMode,
            player.playbackParameters.speed,
            player.playlistMetadata,
        )
        changing = true
        try {
            player.stop()
            player.setMediaItem(RadioItems.item())
            player.shuffleModeEnabled = false
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.setPlaybackSpeed(1f)
            player.playlistMetadata = MediaMetadata.EMPTY
            player.prepare()
            player.play()
        } finally {
            changing = false
        }
        observe()
    }

    fun stop() {
        generation++
        poll?.cancel()
        poll = null
        val queue = saved
        saved = null
        if (!RadioItems.isRadio(player.currentMediaItem?.mediaId)) return
        changing = true
        try {
            player.stop()
            player.clearMediaItems()
            if (queue != null && queue.items.isNotEmpty()) {
                player.setMediaItems(queue.items, queue.index.coerceIn(queue.items.indices), queue.position)
                player.setShuffleOrder(DefaultShuffleOrder(queue.order, 0L))
                player.shuffleModeEnabled = queue.shuffle
                player.repeatMode = queue.repeat
                player.setPlaybackSpeed(queue.speed)
                player.playlistMetadata = queue.metadata
            }
            player.playWhenReady = false
        } finally {
            changing = false
        }
    }

    fun close() {
        poll?.cancel()
        player.removeListener(this)
        saved = null
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (changing) return
        if (!RadioItems.isRadio(player.currentMediaItem?.mediaId)) {
            poll?.cancel()
            poll = null
            saved = null
        } else if (player.playWhenReady && poll?.isActive != true) {
            observe()
        }
    }

    private fun observe() {
        if (poll?.isActive == true) return
        poll = scope.launch {
            val timeline = RadioTrackTimeline()
            while (isActive && RadioItems.isRadio(player.currentMediaItem?.mediaId)) {
                if (!player.playWhenReady) {
                    delay(POLL_MS)
                    continue
                }
                refresh(timeline)
                var elapsed = 0L
                while (isActive && elapsed < POLL_MS) {
                    advance(timeline)
                    delay(METADATA_TICK_MS)
                    elapsed += METADATA_TICK_MS
                }
            }
        }
    }
    private suspend fun refresh(timeline: RadioTrackTimeline) {
        try {
            val track = repository.status()
            timeline.offer(track, player.currentPosition, track.transitionWaitMs ?: 0)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: IOException) { // Keep the existing stream when metadata is unavailable.
        } catch (_: retrofit2.HttpException) { }
    }

    private fun advance(timeline: RadioTrackTimeline) {
        if (!player.isPlaying || !RadioItems.isRadio(player.currentMediaItem?.mediaId)) return
        val track = timeline.advance(player.currentPosition) ?: return
        player.replaceMediaItem(0, RadioItems.item(track, sessions.current?.baseUrl))
    }

    private companion object {
        const val POLL_MS = 8_000L
        const val METADATA_TICK_MS = 500L
    }
}
