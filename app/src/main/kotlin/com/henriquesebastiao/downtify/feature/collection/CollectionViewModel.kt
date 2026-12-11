package com.henriquesebastiao.downtify.feature.collection

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.catalog.AlbumDiscoverRepository
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.data.catalog.ServerQueueRepository
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.LibrarySnapshot
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.model.AlbumDiscover
import com.henriquesebastiao.downtify.core.model.AlbumRow
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.ServerInfo
import com.henriquesebastiao.downtify.core.model.ServerJob
import com.henriquesebastiao.downtify.core.model.StreamVideo
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.model.mergedAlbumRows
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
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class CollectionKind { Album, Playlist, Liked }

data class CollectionUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val kind: CollectionKind = CollectionKind.Album,
    val albumId: String? = null,
    val title: String = "",
    val artist: String = "",
    val artistId: String = "",
    val year: String = "",
    val tracks: List<Track> = emptyList(),
    val coverTrackId: String? = null,
    /** For a playlist with its own cover on the server. */
    val playlist: Playlist? = null,
    val currentTrackId: String? = null,
    val isPlaying: Boolean = false,
    /** This album/playlist is what's loaded in the player. */
    val isCurrentContext: Boolean = false,
    val likedIds: Set<String> = emptySet(),
    val offline: CollectionOffline = CollectionOffline(),
    val favoriteBusy: Boolean = false,
    val favoriteError: Boolean = false,
    /** Full album tracklist from the server, merged with local tracks. */
    val discover: AlbumDiscoverState? = null,
    val streamVideoId: String? = null,
) {
    val durationSeconds: Double get() = tracks.sumOf { it.duration }
}

sealed interface AlbumDiscoverState {
    data object Idle : AlbumDiscoverState
    data object Loading : AlbumDiscoverState
    data class Ready(
        val discover: AlbumDiscover,
        val rows: List<AlbumRow>,
        val extras: Map<String, AlbumDiscoverRowExtra>,
    ) : AlbumDiscoverState

    data class Failed(val status: Int?) : AlbumDiscoverState
}

data class AlbumDiscoverRowExtra(val job: ServerJob?, val isPlaying: Boolean, val isResolving: Boolean)

/** Whether this collection is kept on the phone, and how far its download got. */
data class CollectionOffline(
    val kept: Boolean = false,
    val downloaded: Int = 0,
    val total: Int = 0,
    /** Tracks of this collection with a copy on the phone (kept here or by another collection). */
    val downloadedIds: Set<String> = emptySet(),
) {
    val isComplete: Boolean get() = kept && total > 0 && downloaded == total
}

/** An album, a playlist or Liked songs: a header and its tracks. */
@HiltViewModel
class CollectionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val library: LibraryRepository,
    private val player: PlayerController,
    private val offline: OfflineRepository,
    private val server: ServerRepository,
    private val discoverRepo: AlbumDiscoverRepository,
    private val catalog: CatalogRepository,
    private val queue: ServerQueueRepository,
    private val remotePlayback: RemotePlayback,
) : ViewModel() {
    private val albumId: String? = savedState["albumId"]
    private val playlistName: String? = savedState["name"]
    private val kind = when {
        albumId != null -> CollectionKind.Album
        playlistName != null -> CollectionKind.Playlist
        else -> CollectionKind.Liked
    }

    private val contextType = when (kind) {
        CollectionKind.Album -> PlaybackContextType.Album
        CollectionKind.Playlist -> PlaybackContextType.Playlist
        CollectionKind.Liked -> PlaybackContextType.Liked
    }

    private val refId: String = albumId ?: playlistName.orEmpty()
    private val mutableFavoriteBusy = MutableStateFlow(false)
    val favoriteBusy = mutableFavoriteBusy.asStateFlow()
    private val mutableFavoriteError = MutableStateFlow(false)
    val favoriteError = mutableFavoriteError.asStateFlow()

    private val rawDiscoverState = MutableStateFlow<RawAlbumDiscoverState>(RawAlbumDiscoverState.Idle)
    private var discoverJob: Job? = null

    init {
        if (kind == CollectionKind.Album && albumId != null) {
            viewModelScope.launch {
                val info = server.serverInfo.first { it != null }
                if (info?.libraryOnly == true) return@launch
                val album = library.library.first { it?.albumsById?.get(albumId) != null }
                    ?.albumsById?.get(albumId) ?: return@launch
                loadDiscover(album.title, album.artist)
            }
        }
    }

    private data class CollectionRemoteState(
        val jobs: Map<String, ServerJob>,
        val resolvingId: String?,
        val serverInfo: ServerInfo?,
    )

    val uiState: StateFlow<CollectionUiState> = combine(
        combine(
            library.library,
            library.playlists,
            library.likedIds,
        ) { snapshot, playlists, liked ->
            Triple(snapshot, playlists, liked)
        },
        combine(
            player.nowPlaying,
            offline.state,
            rawDiscoverState,
        ) { playing, offlineState, discover ->
            Triple(playing, offlineState, discover)
        },
        combine(
            queue.jobs,
            remotePlayback.resolvingId,
            server.serverInfo,
        ) { jobs, resolving, info ->
            CollectionRemoteState(jobs, resolving, info)
        },
    ) { (snapshot, playlists, liked), (playing, offlineState, discover), remote ->
        if (snapshot == null) return@combine CollectionUiState(kind = kind)
        val base = CollectionUiState(
            loading = false,
            kind = kind,
            albumId = albumId,
            currentTrackId = playing.trackId,
            isPlaying = playing.isPlaying,
            likedIds = liked.toSet(),
            streamVideoId = playing.streamVideoId,
        )
        val state = when (kind) {
            CollectionKind.Album -> snapshot.albumsById[albumId]?.let { album ->
                base.copy(
                    title = album.title,
                    artist = album.artist,
                    artistId = album.artistId,
                    year = album.year,
                    tracks = album.tracks,
                    coverTrackId = album.coverTrackId,
                )
            }

            CollectionKind.Playlist -> playlists.firstOrNull { it.name == playlistName }?.let { p ->
                val tracks = snapshot.tracks(p.trackIds)
                base.copy(
                    title = p.title,
                    tracks = tracks,
                    playlist = p,
                    coverTrackId = tracks.firstOrNull { it.hasCover }?.id,
                )
            }

            CollectionKind.Liked -> {
                val tracks = snapshot.tracks(liked)
                base.copy(tracks = tracks, coverTrackId = tracks.firstOrNull { it.hasCover }?.id)
            }
        } ?: base.copy(notFound = true)
        val kept = remote.serverInfo?.let { offlineState?.kept(contextType, refId) }
        state.copy(
            isCurrentContext = playing.context == context(state.title),
            discover = if (kind != CollectionKind.Album || remote.serverInfo?.libraryOnly == true) {
                null
            } else {
                mapDiscover(
                    discover,
                    snapshot,
                    remote.jobs,
                    playing.streamVideoId,
                    remote.resolvingId,
                    playing.isPlaying,
                )
            },
            offline = CollectionOffline(
                kept = kept != null,
                downloaded = kept?.progress?.downloaded ?: 0,
                total = kept?.progress?.total ?: 0,
                downloadedIds = offlineState?.files?.keys?.let { ids ->
                    state.tracks.map { it.id }.filterTo(mutableSetOf()) { it in ids }
                } ?: emptySet(),
            ),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CollectionUiState(kind = kind))

    private fun mapDiscover(
        state: RawAlbumDiscoverState,
        snapshot: LibrarySnapshot,
        jobs: Map<String, ServerJob>,
        streamVideoId: String?,
        resolvingId: String?,
        isPlaying: Boolean,
    ): AlbumDiscoverState = when (state) {
        is RawAlbumDiscoverState.Idle -> AlbumDiscoverState.Idle

        is RawAlbumDiscoverState.Loading -> AlbumDiscoverState.Loading

        is RawAlbumDiscoverState.Failed -> AlbumDiscoverState.Failed(state.status)

        is RawAlbumDiscoverState.Ready -> {
            val tracks = state.discover.tracks
            val rows = mergedAlbumRows(snapshot.albumsById[albumId]?.tracks.orEmpty(), tracks)
            val extras = tracks.associate { song ->
                song.id to AlbumDiscoverRowExtra(
                    job = jobs[song.id],
                    isPlaying = streamVideoId != null &&
                        streamVideoId == StreamVideo.videoIdOf(song) &&
                        isPlaying,
                    isResolving = resolvingId == song.id,
                )
            }
            AlbumDiscoverState.Ready(state.discover, rows, extras)
        }
    }

    fun play(index: Int, shuffle: Boolean = false) {
        val state = uiState.value
        player.play(state.tracks, index, context(state.title), shuffle)
    }

    /** The big play button: pause/resume when this is what's playing, else play from the top. */
    fun playOrPause() {
        if (uiState.value.isCurrentContext) player.togglePlayPause() else play(0)
    }

    fun shuffle() = play(0, shuffle = true)

    fun addToQueue(track: Track) = player.addToQueue(track)

    fun toggleLike(track: Track) {
        viewModelScope.launch { library.setLiked(track.id, track.id !in uiState.value.likedIds) }
    }

    fun toggleFavorite() {
        val playlist = uiState.value.playlist ?: return
        if (!playlist.favoriteSupported || mutableFavoriteBusy.value) return
        mutableFavoriteBusy.value = true
        mutableFavoriteError.value = false
        viewModelScope.launch {
            try {
                mutableFavoriteError.value = !library.setPlaylistFavorite(playlist.name, !playlist.favorite)
            } finally {
                mutableFavoriteBusy.value = false
            }
        }
    }

    /** Keeps this collection on the phone, or removes its copies. */
    fun toggleOffline() {
        val keep = !uiState.value.offline.kept
        viewModelScope.launch { offline.setKept(contextType, refId, keep) }
    }

    /** Actions for the external tracks in the merged album tracklist. */
    val discoverActions = AlbumDiscoverActions(
        scope = viewModelScope,
        player = player,
        remotePlayback = remotePlayback,
        catalog = catalog,
        albumIdProvider = { albumId.orEmpty() },
        albumTitleProvider = { uiState.value.title },
        songsProvider = {
            (uiState.value.discover as? AlbumDiscoverState.Ready)?.discover?.tracks.orEmpty()
        },
        streamVideoIdProvider = { uiState.value.streamVideoId },
        onRetry = { loadDiscover(uiState.value.title, uiState.value.artist) },
    )

    class AlbumDiscoverActions(
        private val scope: CoroutineScope = CoroutineScope(Job()),
        private val player: PlayerController? = null,
        private val remotePlayback: RemotePlayback? = null,
        private val catalog: CatalogRepository? = null,
        private val albumIdProvider: () -> String = { "" },
        private val albumTitleProvider: () -> String = { "" },
        private val songsProvider: () -> List<RemoteSong> = { emptyList() },
        private val streamVideoIdProvider: () -> String? = { null },
        private val onRetry: () -> Unit = {},
    ) {
        fun retry() = onRetry()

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
                    PlaybackContext(PlaybackContextType.Album, albumIdProvider(), albumTitleProvider()),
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
    }

    private fun loadDiscover(title: String, artist: String) {
        if (discoverJob?.isActive == true) return
        rawDiscoverState.value = RawAlbumDiscoverState.Loading
        discoverJob = viewModelScope.launch {
            val result = discoverRepo.tracksFor(title, artist)
            rawDiscoverState.value = when (result) {
                is ServerResult.Ok -> RawAlbumDiscoverState.Ready(result.value)
                is ServerResult.Failed -> RawAlbumDiscoverState.Failed(result.status)
                ServerResult.Unreachable -> RawAlbumDiscoverState.Failed(null)
                ServerResult.WebSessionExpired -> RawAlbumDiscoverState.Failed(401)
                ServerResult.AlreadySubscribed -> RawAlbumDiscoverState.Failed(null)
                is ServerResult.RateLimited -> RawAlbumDiscoverState.Failed(null)
            }
        }
    }

    private fun context(title: String) = when (kind) {
        CollectionKind.Album -> PlaybackContext(PlaybackContextType.Album, albumId.orEmpty(), title)
        CollectionKind.Playlist -> PlaybackContext(PlaybackContextType.Playlist, playlistName.orEmpty(), title)
        CollectionKind.Liked -> PlaybackContext(PlaybackContextType.Liked, "", title)
    }

    private sealed interface RawAlbumDiscoverState {
        data object Idle : RawAlbumDiscoverState
        data object Loading : RawAlbumDiscoverState
        data class Ready(val discover: AlbumDiscover) : RawAlbumDiscoverState
        data class Failed(val status: Int?) : RawAlbumDiscoverState
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
