package com.henriquesebastiao.downtify.feature.collection

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.PlaylistSharingRepository
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.model.HiddenPlaylistSong
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.player.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CollectionKind { Album, Playlist, Liked }

data class CollectionUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val kind: CollectionKind = CollectionKind.Album,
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
    /** A follow or unfollow on its way. */
    val followBusy: Boolean = false,
    /** The songs hidden from this playlist, while that sheet is open. */
    val hidden: HiddenSongsSheet? = null,
    /** What to tell the user once (a snackbar). */
    val message: CollectionMessage? = null,
) {
    val durationSeconds: Double get() = tracks.sumOf { it.duration }
}

/** The "hidden songs" sheet of an imported playlist: loading, the songs, or why not. */
data class HiddenSongsSheet(val songs: List<HiddenPlaylistSong>? = null, val failed: Boolean = false)

/** Something done on the playlist, to say in a snackbar. */
sealed interface CollectionMessage {
    data class Followed(val title: String, val followed: Boolean) : CollectionMessage

    /** A song hidden from [title]; [keys] show it again (the snackbar's undo). */
    data class Hidden(val title: String, val keys: List<String>) : CollectionMessage

    data class Shown(val title: String) : CollectionMessage

    /** The server refused or couldn't be reached. */
    data object Failed : CollectionMessage
}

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
    private val sharing: PlaylistSharingRepository,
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

    private val extras = MutableStateFlow(PlaylistExtras())

    /** Follow, the hidden songs sheet and the messages: kept apart from the library's own flows. */
    private data class PlaylistExtras(
        val followBusy: Boolean = false,
        val hidden: HiddenSongsSheet? = null,
        val message: CollectionMessage? = null,
    )

    private var seenSent = false

    val uiState: StateFlow<CollectionUiState> = combine(
        combine(library.library, extras, ::Pair),
        library.playlists,
        library.likedIds,
        player.nowPlaying,
        offline.state,
    ) { (snapshot, more), playlists, liked, playing, offlineState ->
        if (snapshot == null) return@combine CollectionUiState(kind = kind)
        val base = CollectionUiState(
            loading = false,
            kind = kind,
            currentTrackId = playing.trackId,
            isPlaying = playing.isPlaying,
            likedIds = liked.toSet(),
            followBusy = more.followBusy,
            hidden = more.hidden,
            message = more.message,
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
                if (p.isNew) markSeen(p.name)
                val tracks = snapshot.tracks(p.trackIds)
                base.copy(
                    title = p.title,
                    tracks = tracks,
                    playlist = p,
                    coverTrackId = tracks.firstOrNull {
                        it.hasCover
                    }?.id,
                )
            }

            CollectionKind.Liked -> {
                val tracks = snapshot.tracks(liked)
                base.copy(tracks = tracks, coverTrackId = tracks.firstOrNull { it.hasCover }?.id)
            }
        } ?: base.copy(notFound = true)
        val kept = offlineState?.kept(contextType, refId)
        state.copy(
            isCurrentContext = playing.context == context(state.title),
            offline = CollectionOffline(
                kept = kept != null,
                downloaded = kept?.progress?.downloaded ?: 0,
                total = kept?.progress?.total ?: 0,
                downloadedIds =
                    offlineState?.files?.keys?.let { ids ->
                        state.tracks.map { it.id }.filterTo(mutableSetOf()) {
                            it in
                                ids
                        }
                    }
                        ?: emptySet(),
            ),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CollectionUiState(kind = kind))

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

    /** Follows someone's public playlist so it stays in the user's lists, or stops. */
    fun toggleFollow() {
        val playlist = uiState.value.playlist ?: return
        if (!playlist.canFollow || extras.value.followBusy) return
        val follow = !playlist.followed
        extras.update { it.copy(followBusy = true) }
        viewModelScope.launch {
            val ok = sharing.setFollowed(playlist.name, follow) is ServerResult.Ok
            extras.update {
                it.copy(
                    followBusy = false,
                    message = if (ok) CollectionMessage.Followed(playlist.title, follow) else CollectionMessage.Failed,
                )
            }
        }
    }

    /** Hides [track] from this imported playlist: it stays out when the playlist syncs with its source. */
    fun hide(track: Track) {
        val playlist = uiState.value.playlist?.takeIf { it.canHideSongs } ?: return
        viewModelScope.launch {
            val result = sharing.hide(playlist.name, listOf(track.id))
            extras.update {
                it.copy(
                    message = if (result is ServerResult.Ok) {
                        CollectionMessage.Hidden(playlist.title, result.value)
                    } else {
                        CollectionMessage.Failed
                    },
                )
            }
        }
    }

    /** Shows hidden songs again: from the sheet, or the snackbar's undo. */
    fun show(keys: List<String>) {
        val playlist = uiState.value.playlist ?: return
        if (keys.isEmpty()) return
        viewModelScope.launch {
            val ok = sharing.show(playlist.name, keys) is ServerResult.Ok
            extras.update { extra ->
                extra.copy(
                    // The sheet goes once the last of them is back.
                    hidden = extra.hidden?.let { sheet ->
                        if (ok) sheet.copy(songs = sheet.songs?.filterNot { it.key in keys }) else sheet
                    }?.takeUnless { it.songs?.isEmpty() == true },
                    message = if (ok) CollectionMessage.Shown(playlist.title) else CollectionMessage.Failed,
                )
            }
        }
    }

    fun openHidden() {
        val playlist = uiState.value.playlist ?: return
        extras.update { it.copy(hidden = HiddenSongsSheet()) }
        viewModelScope.launch {
            val result = sharing.hiddenSongs(playlist.name)
            extras.update { extra ->
                if (extra.hidden == null) return@update extra
                extra.copy(
                    hidden = if (result is ServerResult.Ok) {
                        HiddenSongsSheet(result.value)
                    } else {
                        HiddenSongsSheet(failed = true)
                    },
                )
            }
        }
    }

    fun closeHidden() = extras.update { it.copy(hidden = null) }

    fun messageShown() = extras.update { it.copy(message = null) }

    /** Opening a playlist shared with the user clears its "New" marker, everywhere. */
    private fun markSeen(name: String) {
        if (seenSent) return
        seenSent = true
        viewModelScope.launch { sharing.markSeen(name) }
    }

    /** Keeps this collection on the phone, or removes its copies. */
    fun toggleOffline() {
        val keep = !uiState.value.offline.kept
        viewModelScope.launch { offline.setKept(contextType, refId, keep) }
    }

    private fun context(title: String) = when (kind) {
        CollectionKind.Album -> PlaybackContext(PlaybackContextType.Album, albumId.orEmpty(), title)
        CollectionKind.Playlist -> PlaybackContext(PlaybackContextType.Playlist, playlistName.orEmpty(), title)
        CollectionKind.Liked -> PlaybackContext(PlaybackContextType.Liked, "", title)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
