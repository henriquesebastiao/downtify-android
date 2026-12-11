package com.henriquesebastiao.downtify.feature.artist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.catalog.ArtistDiscoverRepository
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.data.catalog.ServerQueueRepository
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.LibrarySnapshot
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.model.Artist
import com.henriquesebastiao.downtify.core.model.ArtistDiscover
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.RemoteAlbum
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.ServerDownloadProgress
import com.henriquesebastiao.downtify.core.model.ServerInfo
import com.henriquesebastiao.downtify.core.model.ServerJob
import com.henriquesebastiao.downtify.core.model.StreamVideo
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.player.NowPlayingRef
import com.henriquesebastiao.downtify.core.player.PlayerController
import com.henriquesebastiao.downtify.core.player.RemotePlayback
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ArtistDiscoverState {
    data object Idle : ArtistDiscoverState
    data object Loading : ArtistDiscoverState
    data class Ready(
        val discover: ArtistDiscover,
        val songs: List<DiscoverSongRow>,
        val albumProgress: Map<String, ServerDownloadProgress?>,
    ) : ArtistDiscoverState

    data class Failed(val status: Int?) : ArtistDiscoverState
}

data class DiscoverSongRow(val song: RemoteSong, val job: ServerJob?, val isPlaying: Boolean, val isResolving: Boolean)

data class ArtistUiState(
    val loading: Boolean = true,
    val artist: Artist? = null,
    /** Every song, album by album (newest album first), in track order. */
    val songs: List<Track> = emptyList(),
    val currentTrackId: String? = null,
    val isPlaying: Boolean = false,
    val isCurrentContext: Boolean = false,
    val likedIds: Set<String> = emptySet(),
    /** Null when the server is library-only: the whole "More from" section is hidden. */
    val discover: ArtistDiscoverState? = null,
    val streamVideoId: String? = null,
    val resolvingStreamId: String? = null,
)

@HiltViewModel
class ArtistViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val library: LibraryRepository,
    private val player: PlayerController,
    private val server: ServerRepository,
    private val discoverRepo: ArtistDiscoverRepository,
    private val catalog: CatalogRepository,
    private val queue: ServerQueueRepository,
    private val remotePlayback: RemotePlayback,
) : ViewModel() {
    private val artistId: String = savedState["artistId"] ?: ""

    private val discoverState = MutableStateFlow<ArtistDiscoverState>(ArtistDiscoverState.Idle)
    private var discoverJob: Job? = null

    init {
        viewModelScope.launch {
            val info = server.serverInfo.first { it != null }
            if (info?.libraryOnly == true) return@launch
            val artist = library.library.first { it?.artistsById?.get(artistId) != null }
                ?.artistsById?.get(artistId) ?: return@launch
            loadDiscover(artist.name)
        }
    }

    private data class ArtistLocalState(
        val snapshot: LibrarySnapshot?,
        val likedIds: Set<String>,
        val nowPlaying: NowPlayingRef,
        val discover: ArtistDiscoverState,
    )

    private data class ArtistRemoteState(
        val jobs: Map<String, ServerJob>,
        val requestedAlbums: Map<String, List<String>>,
        val resolvingId: String?,
        val serverInfo: ServerInfo?,
    )

    val uiState: StateFlow<ArtistUiState> = combine(
        combine(
            library.library,
            library.likedIds,
            player.nowPlaying,
            discoverState,
        ) { snapshot, liked, playing, discover ->
            ArtistLocalState(snapshot, liked.toSet(), playing, discover)
        },
        combine(
            queue.jobs,
            catalog.requestedAlbums,
            remotePlayback.resolvingId,
            server.serverInfo,
        ) { jobs, requested, resolving, info ->
            ArtistRemoteState(jobs, requested, resolving, info)
        },
    ) { local, remote ->
        val artist = local.snapshot?.artistsById?.get(artistId)
        val inAlbums = artist?.albums.orEmpty().flatMap { it.tracks }
        val loose = artist?.tracks.orEmpty().filter { it.albumId.isEmpty() }
        val libraryOnly = remote.serverInfo?.libraryOnly == true
        ArtistUiState(
            loading = local.snapshot == null,
            artist = artist,
            songs = inAlbums + loose,
            currentTrackId = local.nowPlaying.trackId,
            isPlaying = local.nowPlaying.isPlaying,
            isCurrentContext =
                local.nowPlaying.context?.let {
                    it.type == PlaybackContextType.Artist && it.refId == artistId
                } == true,
            likedIds = local.likedIds,
            discover = if (libraryOnly || artist == null) {
                null
            } else {
                mapDiscover(
                    local.discover,
                    local.snapshot,
                    remote.jobs,
                    remote.requestedAlbums,
                    local.nowPlaying.streamVideoId,
                    remote.resolvingId,
                    local.nowPlaying.isPlaying,
                )
            },
            streamVideoId = local.nowPlaying.streamVideoId,
            resolvingStreamId = remote.resolvingId,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ArtistUiState())

    private fun mapDiscover(
        state: ArtistDiscoverState,
        snapshot: LibrarySnapshot,
        jobs: Map<String, ServerJob>,
        requested: Map<String, List<String>>,
        streamVideoId: String?,
        resolving: String?,
        isPlaying: Boolean,
    ): ArtistDiscoverState = when (state) {
        is ArtistDiscoverState.Idle,
        is ArtistDiscoverState.Loading,
        is ArtistDiscoverState.Failed,
        -> state

        is ArtistDiscoverState.Ready -> {
            val songs = state.discover.songs
                .filter { snapshot.findSong(it) == null }
                .map { song ->
                    DiscoverSongRow(
                        song = song,
                        job = jobs[song.id],
                        isPlaying = streamVideoId != null && streamVideoId == StreamVideo.videoIdOf(song) && isPlaying,
                        isResolving = resolving == song.id,
                    )
                }
            val progress = state.discover.albums.associate { album ->
                album.id to requested[album.id]?.let { ServerDownloadProgress.of(it, jobs) }
            }
            ArtistDiscoverState.Ready(
                discover = state.discover,
                songs = songs,
                albumProgress = progress,
            )
        }
    }

    fun play(index: Int, shuffle: Boolean = false) {
        val state = uiState.value
        val artist = state.artist ?: return
        player.play(state.songs, index, PlaybackContext(PlaybackContextType.Artist, artist.id, artist.name), shuffle)
    }

    fun playOrPause() {
        if (uiState.value.isCurrentContext) player.togglePlayPause() else play(0)
    }

    fun shuffle() = play(0, shuffle = true)

    fun addToQueue(track: Track) = player.addToQueue(track)

    fun toggleLike(track: Track) {
        viewModelScope.launch { library.setLiked(track.id, track.id !in uiState.value.likedIds) }
    }

    /** Actions for the "More from" section at the bottom of the artist page. */
    val discoverActions = DiscoverActions(
        scope = viewModelScope,
        player = player,
        remotePlayback = remotePlayback,
        catalog = catalog,
        artistIdProvider = { artistId },
        artistNameProvider = { uiState.value.artist?.name },
        songsProvider = {
            (uiState.value.discover as? ArtistDiscoverState.Ready)?.discover?.songs.orEmpty()
        },
        streamVideoIdProvider = { uiState.value.streamVideoId },
        onRetry = ::loadDiscover,
    )

    class DiscoverActions(
        private val scope: CoroutineScope = CoroutineScope(Job()),
        private val player: PlayerController? = null,
        private val remotePlayback: RemotePlayback? = null,
        private val catalog: CatalogRepository? = null,
        private val artistIdProvider: () -> String = { "" },
        private val artistNameProvider: () -> String? = { null },
        private val songsProvider: () -> List<RemoteSong> = { emptyList() },
        private val streamVideoIdProvider: () -> String? = { null },
        private val onRetry: (String) -> Unit = {},
    ) {
        fun retry() {
            val name = artistNameProvider() ?: return
            onRetry(name)
        }

        fun playRemote(song: RemoteSong) {
            val playback = remotePlayback ?: return
            val p = player ?: return
            val songs = songsProvider()
            if (songs.isEmpty()) return
            val streamVideoId = streamVideoIdProvider()
            if (streamVideoId != null && streamVideoId == StreamVideo.videoIdOf(song) && p.state.value.isPlaying) {
                p.pause()
                return
            }
            val at = songs.indexOf(song).coerceAtLeast(0)
            scope.launch {
                playback.play(
                    songs,
                    at,
                    PlaybackContext(PlaybackContextType.Artist, artistIdProvider(), artistNameProvider() ?: ""),
                )
            }
        }

        fun download(song: RemoteSong) {
            val repo = catalog ?: return
            scope.launch {
                try {
                    repo.download(listOf(song))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The queue will show no progress; the user can retry from the row menu.
                }
            }
        }

        fun downloadAlbum(album: RemoteAlbum) {
            val repo = catalog ?: return
            scope.launch {
                try {
                    repo.downloadAlbum(album)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Same as [download]: the queue is the source of truth.
                }
            }
        }
    }

    private fun loadDiscover(name: String) {
        if (discoverJob?.isActive == true) return
        discoverState.value = ArtistDiscoverState.Loading
        discoverJob = viewModelScope.launch {
            val result = discoverRepo.moreFrom(name)
            discoverState.value = when (result) {
                is ServerResult.Ok -> ArtistDiscoverState.Ready(result.value, emptyList(), emptyMap())
                is ServerResult.Failed -> ArtistDiscoverState.Failed(result.status)
                ServerResult.Unreachable -> ArtistDiscoverState.Failed(null)
                ServerResult.WebSessionExpired -> ArtistDiscoverState.Failed(401)
                ServerResult.AlreadySubscribed -> ArtistDiscoverState.Failed(null)
                is ServerResult.RateLimited -> ArtistDiscoverState.Failed(null)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
