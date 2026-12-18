package com.henriquesebastiao.downtify.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.data.video.MusicVideoRepository
import com.henriquesebastiao.downtify.core.model.MusicVideo
import com.henriquesebastiao.downtify.core.model.VideoSync
import com.henriquesebastiao.downtify.core.player.MusicVideoPlayers
import com.henriquesebastiao.downtify.core.player.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The video behind Now Playing: the [player] to draw, once its first picture is in ([ready]). */
data class MusicVideoLayer(val player: Player, val video: MusicVideo, val ready: Boolean)

/**
 * Plays the music video of the song playing, silent, behind Now Playing, as the web app does: only
 * while Now Playing is open ([attach]/[detach]) and the setting is on, following the song's
 * position, play state and speed ([VideoSync]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MusicVideoViewModel @Inject constructor(
    private val player: PlayerController,
    private val videos: MusicVideoRepository,
    private val players: MusicVideoPlayers,
    settings: SettingsRepository,
) : ViewModel() {
    private val attached = MutableStateFlow(false)
    private val mutableLayer = MutableStateFlow<MusicVideoLayer?>(null)
    val layer: StateFlow<MusicVideoLayer?> = mutableLayer.asStateFlow()

    private var videoPlayer: Player? = null
    private var sync: Job? = null

    private val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            mutableLayer.value = mutableLayer.value?.copy(ready = true)
        }
    }

    init {
        val file = player.state.map { it.track?.file }.distinctUntilChanged()
        val wanted = combine(attached, settings.settings.map { it.playMusicVideos }.distinctUntilChanged()) { a, on ->
            a && on
        }.distinctUntilChanged()
        viewModelScope.launch {
            combine(wanted, file, ::Pair)
                .flatMapLatest { (want, path) -> if (want && path != null) videoOf(path) else flowOf(null) }
                .distinctUntilChanged()
                .collect(::show)
        }
    }

    /** Now Playing is on screen. */
    fun attach() {
        attached.value = true
    }

    /** Now Playing closed, or the app went to the background: the video player goes. */
    fun detach() {
        attached.value = false
    }

    /** The song's video, asked again every half minute while it has none (one may be saved meanwhile). */
    private fun videoOf(file: String) = flow {
        while (true) {
            val video = videos.videoFor(file)
            emit(video)
            if (video != null) break
            delay(MusicVideoRepository.RECHECK_MS)
        }
    }

    private fun show(video: MusicVideo?) {
        val url = video?.let { videos.urlOf(it.path) }
        if (video == null || url == null) {
            release()
            return
        }
        val target = videoPlayer ?: players.background().also {
            it.addListener(listener)
            videoPlayer = it
        }
        mutableLayer.value = MusicVideoLayer(target, video, ready = false)
        target.setMediaItem(MediaItem.fromUri(url))
        target.prepare()
        sync?.cancel()
        sync = viewModelScope.launch {
            while (isActive) {
                follow(target)
                delay(SYNC_MS)
            }
        }
    }

    private fun follow(video: Player) {
        val state = player.state.value
        val songMs = player.positionNow()
        val durationMs = video.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        if (VideoSync.needsSeek(songMs, video.currentPosition, durationMs)) {
            video.seekTo(VideoSync.target(songMs, durationMs))
        }
        video.playWhenReady = VideoSync.plays(state.isPlaying, songMs, durationMs)
        if (video.playbackParameters.speed != state.speed) video.setPlaybackSpeed(state.speed)
    }

    private fun release() {
        sync?.cancel()
        sync = null
        mutableLayer.value = null
        videoPlayer?.let {
            it.removeListener(listener)
            it.release()
        }
        videoPlayer = null
    }

    override fun onCleared() {
        release()
    }

    private companion object {
        /** How often the video is checked against the song: often enough to follow a seek at once. */
        const val SYNC_MS = 250L
    }
}
