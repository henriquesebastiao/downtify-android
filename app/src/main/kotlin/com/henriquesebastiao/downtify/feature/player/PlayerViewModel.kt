package com.henriquesebastiao.downtify.feature.player

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.data.catalog.ServerQueueRepository
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.lyrics.LyricsSettingsRepository
import com.henriquesebastiao.downtify.core.data.lyrics.LyricsTranslationException
import com.henriquesebastiao.downtify.core.data.lyrics.LyricsTranslationRepository
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.Lyrics
import com.henriquesebastiao.downtify.core.model.LyricsTranslationHelper
import com.henriquesebastiao.downtify.core.model.LyricsTranslationKind
import com.henriquesebastiao.downtify.core.model.LyricsTranslationResult
import com.henriquesebastiao.downtify.core.model.PlaybackSpeeds
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.ServerJob
import com.henriquesebastiao.downtify.core.model.ServerJobStatus
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.CatalogJson
import com.henriquesebastiao.downtify.core.player.PlayerController
import com.henriquesebastiao.downtify.core.player.PlayerEvent
import com.henriquesebastiao.downtify.core.player.PlayerState
import com.henriquesebastiao.downtify.core.player.PlayingStream
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Lyrics of the current track, loaded when the lyrics sheet opens. */
sealed interface LyricsState {
    data object Loading : LyricsState
    data class Loaded(val trackId: String, val lyrics: Lyrics) : LyricsState
}

/** Translation state shown alongside the lyrics. */
data class LyricsTranslationUiState(
    val enabled: Boolean = false,
    val targetTag: String? = null,
    val synced: LyricsTranslationResult = LyricsTranslationResult.NotNeeded,
    val plain: LyricsTranslationResult = LyricsTranslationResult.NotNeeded,
)

/** Shared by the mini player and Now Playing (activity scope). */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val player: PlayerController,
    private val library: LibraryRepository,
    server: ServerRepository,
    private val catalog: CatalogRepository,
    queue: ServerQueueRepository,
    private val settings: SettingsRepository,
    private val lyricsSettings: LyricsSettingsRepository,
    private val translations: LyricsTranslationRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val state: StateFlow<PlayerState> = player.state

    val hasMedia: StateFlow<Boolean> = player.hasMedia

    val events: SharedFlow<PlayerEvent> = player.events

    /**
     * The library track behind the playing stream, once it has been
     * downloaded: matched by title and artist, so the player can offer
     * the library actions (like, lyrics) without switching playback.
     */
    val streamTrack: StateFlow<Track?> =
        combine(player.state, library.library) { s, snapshot ->
            val stream = s.stream ?: return@combine null
            snapshot?.findTrack(stream.title, stream.artist)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val isLiked: StateFlow<Boolean> =
        combine(player.state, library.likedIds, streamTrack) { s, liked, downloaded ->
            (s.track?.id ?: downloaded?.id)?.let { it in liked } == true
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    val serverName: StateFlow<String> = server.session.map { it?.serverName.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), "")

    /** The server's download job for the playing stream, if it asked for it. */
    val streamJob: StateFlow<ServerJob?> = combine(queue.jobs, player.state) { jobs, s ->
        val stream = s.stream ?: return@combine null
        jobs.values.firstOrNull { job ->
            job.status.isActive && (job.songId == stream.videoId || matches(stream, job))
        } ?: jobs.values.firstOrNull { job ->
            job.status == ServerJobStatus.Done && (job.songId == stream.videoId || matches(stream, job))
        } ?: jobs.values.firstOrNull { job ->
            job.status == ServerJobStatus.Error && (job.songId == stream.videoId || matches(stream, job))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val lyricsState = MutableStateFlow<LyricsState>(LyricsState.Loading)
    val lyrics: StateFlow<LyricsState> = lyricsState.asStateFlow()

    /** How much later than their LRC the shown lyrics run, as set for that track on this phone. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lyricsOffset: StateFlow<Long> = lyricsState
        .map { (it as? LyricsState.Loaded)?.trackId }
        .distinctUntilChanged()
        .flatMapLatest { id -> id?.let(library::lyricsOffset) ?: flowOf(0L) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 0L)

    /** On-device translation state for the loaded lyrics. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lyricsTranslation: StateFlow<LyricsTranslationUiState> =
        combine(lyricsState, settings.settings) { lyrics, prefs ->
            Triple(lyrics, prefs.lyricsTranslation, prefs.lyricsTargetLanguage)
        }
            .distinctUntilChanged()
            .flatMapLatest { (lyrics, enabled, targetSetting) ->
                if (!enabled || lyrics !is LyricsState.Loaded || lyrics.lyrics.isEmpty) {
                    return@flatMapLatest flowOf(LyricsTranslationUiState(enabled = enabled))
                }
                val trackId = lyrics.trackId
                val targetTag = resolveTargetLanguage(targetSetting)
                flow {
                    emit(LyricsTranslationUiState(enabled = true, targetTag = targetTag))
                    val lyrics = lyrics.lyrics
                    emit(
                        LyricsTranslationUiState(
                            enabled = true,
                            targetTag = targetTag,
                            synced = requestTranslation(
                                trackId,
                                lyrics.synced.map {
                                    it.text
                                },
                                LyricsTranslationKind.Synced,
                                targetTag,
                            ),
                            plain = if (lyrics.plain.isNotBlank()) {
                                requestTranslation(
                                    trackId,
                                    lyrics.plain.lines(),
                                    LyricsTranslationKind.Plain,
                                    targetTag,
                                )
                            } else {
                                LyricsTranslationResult.NotNeeded
                            },
                        ),
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LyricsTranslationUiState())

    private suspend fun requestTranslation(
        trackId: String,
        lines: List<String>,
        kind: LyricsTranslationKind,
        targetLanguage: String,
    ): LyricsTranslationResult = try {
        translations.translations(trackId, lines, kind, targetLanguage)
    } catch (e: CancellationException) {
        throw e
    } catch (e: LyricsTranslationException) {
        LyricsTranslationResult.Error(e.message)
    }

    private fun resolveTargetLanguage(setting: String?): String {
        if (setting != null) return LyricsTranslationHelper.normalizeLanguageTag(setting)
        val locales = context.resources.configuration.locales
        val locale = if (locales.isEmpty) Locale.getDefault() else locales[0]
        return LyricsTranslationHelper.normalizeLanguageTag(locale.toLanguageTag())
    }

    fun togglePlayPause() = player.togglePlayPause()
    fun next() = player.next()
    fun previous() = player.previous()
    fun seekTo(positionMs: Long) = player.seekTo(positionMs)
    fun skipBack() = player.skipBack()
    fun skipForward() = player.skipForward()
    fun cycleSpeed() = player.setSpeed(PlaybackSpeeds.next(state.value.speed))
    fun toggleShuffle() = player.toggleShuffle()
    fun cycleRepeat() = player.cycleRepeat()
    fun skipTo(index: Int) = player.skipTo(index)
    fun removeFromQueue(index: Int) = player.removeFromQueue(index)
    fun clearQueued() = player.clearQueued()
    fun moveInQueue(from: Int, after: Int, queued: Boolean) = player.moveInQueue(from, after, queued)
    fun dismissError() = player.dismissError()

    fun toggleLike() {
        val id = state.value.track?.id ?: streamTrack.value?.id ?: return
        val liked = isLiked.value
        viewModelScope.launch { library.setLiked(id, !liked) }
    }

    /** User-facing actions for the lyrics sheet. */
    val lyricsActions = LyricsActions(
        scope = viewModelScope,
        settings = settings,
        lyricsSettings = lyricsSettings,
        library = library,
        lyricsStateProvider = { lyricsState.value },
    )

    /** Asks the server to download the playing stream (it keeps streaming). */
    fun downloadStream() {
        val stream = state.value.stream ?: return
        val song = streamSong(stream) ?: return
        viewModelScope.launch { catalog.download(listOf(song)) }
    }

    private fun matches(stream: PlayingStream, job: ServerJob): Boolean =
        job.title.equals(stream.title, ignoreCase = true) &&
            job.artist.equals(stream.artist, ignoreCase = true)

    private fun streamSong(stream: PlayingStream): RemoteSong? = runCatching {
        CatalogJson.song(Json.parseToJsonElement(stream.raw) as JsonObject)
    }.getOrNull()

    /** Loads the lyrics of the current track (cached by the repository). */
    fun loadLyrics() {
        val id = state.value.track?.id ?: streamTrack.value?.id ?: return
        val current = lyricsState.value
        if (current is LyricsState.Loaded && current.trackId == id) return
        lyricsState.value = LyricsState.Loading
        viewModelScope.launch { lyricsState.value = LyricsState.Loaded(id, library.lyrics(id)) }
    }

    class LyricsActions(
        private val scope: CoroutineScope,
        private val settings: SettingsRepository,
        private val lyricsSettings: LyricsSettingsRepository,
        private val library: LibraryRepository,
        private val lyricsStateProvider: () -> LyricsState,
    ) {
        /** Turns on-device lyric translation on or off. */
        fun toggleLyricsTranslation() {
            scope.launch {
                val current = settings.settings.first().lyricsTranslation
                lyricsSettings.setLyricsTranslation(!current)
            }
        }

        /** Moves the shown lyrics [byMs] later (earlier when negative), for an LRC timed to another cut. */
        fun shiftLyrics(byMs: Long) {
            val id = (lyricsStateProvider() as? LyricsState.Loaded)?.trackId ?: return
            scope.launch { library.shiftLyrics(id, byMs) }
        }

        /** Puts the shown lyrics back on their LRC's times. */
        fun resetLyricsOffset() {
            val id = (lyricsStateProvider() as? LyricsState.Loaded)?.trackId ?: return
            scope.launch { library.resetLyricsOffset(id) }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
