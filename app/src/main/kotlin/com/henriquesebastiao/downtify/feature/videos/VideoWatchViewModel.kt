package com.henriquesebastiao.downtify.feature.videos

import androidx.lifecycle.ViewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.video.MusicVideoRepository
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.SavedMusicVideo
import com.henriquesebastiao.downtify.core.player.MusicVideoPlayers
import com.henriquesebastiao.downtify.core.player.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A video being watched: the list it was opened from, which one plays, and its [player]. */
data class Watching(
    val videos: List<SavedMusicVideo>,
    val index: Int,
    val player: Player,
    /** The video couldn't play (gone, or the server refused). */
    val failed: Boolean = false,
) {
    val video: SavedMusicVideo get() = videos[index]
    val hasSong: Boolean get() = video.trackId != null
}

/**
 * Watching music videos on their own, full screen and with their sound, as the web app's Videos tab
 * does: the music pauses meanwhile and carries on once the video is closed. The list it was opened
 * from plays on, one video after another.
 */
@HiltViewModel
class VideoWatchViewModel @Inject constructor(
    private val players: MusicVideoPlayers,
    private val videos: MusicVideoRepository,
    private val player: PlayerController,
    private val library: LibraryRepository,
) : ViewModel() {
    private val mutableWatching = MutableStateFlow<Watching?>(null)
    val watching: StateFlow<Watching?> = mutableWatching.asStateFlow()

    /** The music was playing when the video opened: it resumes when the video closes. */
    private var resumeMusic = false

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val target = mutableWatching.value ?: return
            mutableWatching.update { it?.copy(index = target.player.currentMediaItemIndex, failed = false) }
        }

        override fun onPlayerError(error: PlaybackException) {
            mutableWatching.update { it?.copy(failed = true) }
        }
    }

    fun open(list: List<SavedMusicVideo>, index: Int) {
        if (list.isEmpty() || index !in list.indices) return
        val items = list.mapNotNull { video ->
            videos.urlOf(video.path)?.let { MediaItem.Builder().setMediaId(video.file).setUri(it).build() }
        }
        if (items.size != list.size) return
        if (mutableWatching.value == null) {
            resumeMusic = player.state.value.isPlaying
            player.pause()
        }
        val target = mutableWatching.value?.player ?: players.watching().also { it.addListener(listener) }
        target.setMediaItems(items, index, 0L)
        target.prepare()
        target.play()
        mutableWatching.value = Watching(list, index, target)
    }

    fun close() {
        release()
        if (resumeMusic) player.resume()
        resumeMusic = false
    }

    /** Plays the song of the video watched, through the media session, and closes the video. */
    fun listen() {
        val video = mutableWatching.value?.video ?: return
        val track = video.trackId?.let { library.library.value?.byId?.get(it) } ?: return
        release()
        resumeMusic = false
        player.play(listOf(track), 0, PlaybackContext(PlaybackContextType.Songs, "", ""))
    }

    fun retry() {
        val target = mutableWatching.value ?: return
        mutableWatching.update { it?.copy(failed = false) }
        target.player.prepare()
        target.player.play()
    }

    private fun release() {
        mutableWatching.value?.player?.let {
            it.removeListener(listener)
            it.release()
        }
        mutableWatching.value = null
    }

    override fun onCleared() {
        release()
    }
}
