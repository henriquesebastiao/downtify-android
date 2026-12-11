package com.henriquesebastiao.downtify.feature.artist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.ArtworkTone
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.SectionHeader
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.ListStyle
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.ArtistDiscover
import com.henriquesebastiao.downtify.core.model.CatalogSource
import com.henriquesebastiao.downtify.core.model.RemoteAlbum
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.network.ServerUrls
import com.henriquesebastiao.downtify.feature.search.RemoteAlbumRow
import com.henriquesebastiao.downtify.feature.search.RemoteSongRow
import com.henriquesebastiao.downtify.feature.trash.LocalMoveToTrash
import com.henriquesebastiao.downtify.ui.common.CoverCard
import com.henriquesebastiao.downtify.ui.common.LocalCoverUrls
import com.henriquesebastiao.downtify.ui.common.PreviewData
import com.henriquesebastiao.downtify.ui.common.TrackActions
import com.henriquesebastiao.downtify.ui.common.TrackItem
import com.henriquesebastiao.downtify.ui.common.artistSubtitle
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

@Composable
fun ArtistRoute(
    onBack: () -> Unit,
    onAlbum: (String) -> Unit,
    onOpenLink: (String) -> Unit = {},
    onSimilar: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    viewModel: ArtistViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ArtistScreen(
        state = state,
        onBack = onBack,
        onAlbum = onAlbum,
        onOpenLink = onOpenLink,
        onSimilar = onSimilar,
        onPlay = viewModel::play,
        onPlayOrPause = viewModel::playOrPause,
        onShuffle = viewModel::shuffle,
        trackActions = TrackActions(
            onToggleLike = viewModel::toggleLike,
            onAddToQueue = viewModel::addToQueue,
            onGoToAlbum = { onAlbum(it.albumId) },
            onMoveToTrash = LocalMoveToTrash.current,
        ),
        discoverActions = viewModel.discoverActions,
        modifier = modifier,
    )
}

/**
 * An artist (v3): their picture in a Material shape (one of the few places a shape carries real
 * content), the name, play and shuffle, their albums as a carousel and their songs as cards.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtistScreen(
    state: ArtistUiState,
    onBack: () -> Unit,
    onAlbum: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onSimilar: (String, String) -> Unit,
    onPlay: (Int) -> Unit,
    onPlayOrPause: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    trackActions: TrackActions = TrackActions(),
    discoverActions: ArtistViewModel.DiscoverActions = ArtistViewModel.DiscoverActions(),
) {
    val covers = LocalCoverUrls.current
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    CircleButton(
                        DowntifyIcons.Back,
                        stringResource(R.string.action_back),
                        onBack,
                        Modifier.padding(start = Spacing.xs),
                    )
                },
            )
        },
    ) { padding ->
        val artist = state.artist
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }

            artist == null -> EmptyState(
                icon = DowntifyIcons.Artist,
                title = stringResource(R.string.collection_not_found),
                hero = true,
                modifier = Modifier.padding(padding),
            )

            else -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = Spacing.xl).plusBottomBars(),
                verticalArrangement = Arrangement.spacedBy(ListStyle.Separated.gap),
            ) {
                item(key = "header") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.xl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        Artwork(
                            url = covers.track(artist.coverTrackId, ServerUrls.COVER_LARGE),
                            contentDescription = null,
                            shape = MaterialShapes.Cookie9Sided.toShape(),
                            placeholderIcon = DowntifyIcons.Artist,
                            tone = ArtworkTone.Secondary,
                            modifier = Modifier.size(AVATAR_SIZE),
                        )
                        Text(
                            artist.name,
                            style = MaterialTheme.typography.headlineLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            artistSubtitle(artist),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "actions") { Actions(state, artist.name, onPlayOrPause, onShuffle) }
                if (artist.albums.isNotEmpty()) {
                    item(key = "albums-header") { SectionHeader(stringResource(R.string.artist_albums)) }
                    item(key = "albums") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = Spacing.screen),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            items(artist.albums, key = { it.id }) { album ->
                                CoverCard(
                                    title = album.title,
                                    subtitle = album.year.ifBlank { null },
                                    coverUrl = covers.track(album.coverTrackId),
                                    onClick = { onAlbum(album.id) },
                                    modifier = Modifier.width(148.dp),
                                )
                            }
                        }
                    }
                }
                item(key = "songs-header") {
                    SectionHeader(stringResource(R.string.artist_songs), modifier = Modifier.padding(top = Spacing.lg))
                }
                itemsIndexed(state.songs, key = { i, t -> "$i:${t.id}" }) { index, track ->
                    TrackItem(
                        track = track,
                        onClick = { onPlay(index) },
                        coverUrl = covers.track(track.id.takeIf { track.hasCover }, ServerUrls.COVER_SMALL),
                        isCurrent = track.id == state.currentTrackId,
                        isPlaying = state.isPlaying,
                        isLiked = track.id in state.likedIds,
                        actions = trackActions,
                        modifier = Modifier.padding(horizontal = Spacing.screen),
                    )
                }
                state.discover?.let { discover ->
                    item(key = "discover") {
                        DiscoverSection(
                            state = discover,
                            artistName = artist.name,
                            actions = discoverActions,
                            onOpenLink = onOpenLink,
                            onSimilar = onSimilar,
                            modifier = Modifier.padding(top = Spacing.lg),
                        )
                    }
                }
                // No navigation bar here: the list clears the system's, unless the mini player under it does.
                item(key = "system-bar") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Actions(state: ArtistUiState, name: String, onPlayOrPause: () -> Unit, onShuffle: () -> Unit) {
    val playing = state.isCurrentContext && state.isPlaying
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End),
    ) {
        CircleButton(DowntifyIcons.Shuffle, stringResource(R.string.collection_shuffle), onShuffle)
        FilledIconButton(
            onClick = onPlayOrPause,
            shapes = IconButtonShapes(shape = DowntifyShape.Fab, pressedShape = RoundedCornerShape(16.dp)),
            modifier = Modifier.size(64.dp),
        ) {
            Icon(
                painterResource(if (playing) DowntifyIcons.Pause else DowntifyIcons.Play),
                contentDescription = stringResource(
                    if (playing) R.string.collection_pause else R.string.collection_play,
                    name,
                ),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DiscoverSection(
    state: ArtistDiscoverState,
    artistName: String,
    actions: ArtistViewModel.DiscoverActions,
    onOpenLink: (String) -> Unit,
    onSimilar: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val header = when (state) {
        is ArtistDiscoverState.Idle,
        is ArtistDiscoverState.Loading,
        is ArtistDiscoverState.Ready,
        -> {
            val remoteName = (state as? ArtistDiscoverState.Ready)?.discover?.remoteName
            val sub = if (remoteName != null && remoteName != artistName) remoteName else null
            Quad(
                title = stringResource(R.string.artist_more_from),
                subtitle = sub,
                actionLabel = null,
                onAction = null,
            )
        }

        is ArtistDiscoverState.Failed -> Quad(
            title = stringResource(R.string.artist_more_from),
            subtitle = null,
            actionLabel = stringResource(R.string.action_retry),
            onAction = actions::retry,
        )
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(
            title = header.title,
            subtitle = header.subtitle,
            actionLabel = header.actionLabel,
            onAction = header.onAction,
        )
        when (state) {
            is ArtistDiscoverState.Idle,
            is ArtistDiscoverState.Loading,
            -> Box(Modifier.fillMaxWidth().padding(vertical = Spacing.lg), contentAlignment = Alignment.Center) {
                LoadingIndicator(Modifier.size(40.dp))
            }

            is ArtistDiscoverState.Failed -> Text(
                text = stringResource(R.string.artist_more_from_failed, artistName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.screen),
            )

            is ArtistDiscoverState.Ready -> ReadyDiscoverSection(
                state = state,
                artistName = artistName,
                actions = actions,
                onOpenLink = onOpenLink,
                onSimilar = onSimilar,
            )
        }
    }
}

private data class Quad(
    val title: String,
    val subtitle: String?,
    val actionLabel: String?,
    val onAction: (() -> Unit)?,
)

@Composable
private fun ReadyDiscoverSection(
    state: ArtistDiscoverState.Ready,
    artistName: String,
    actions: ArtistViewModel.DiscoverActions,
    onOpenLink: (String) -> Unit,
    onSimilar: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ListStyle.Separated.gap)) {
        if (state.songs.isNotEmpty()) {
            state.songs.forEach { row ->
                RemoteSongRow(
                    song = row.song,
                    job = row.job,
                    playing = row.isPlaying,
                    resolving = row.isResolving,
                    onPlay = { actions.playRemote(row.song) },
                    onSimilar = { onSimilar(row.song.artist, row.song.title) },
                    onDownload = { actions.download(row.song) },
                    modifier = Modifier.padding(horizontal = Spacing.screen),
                )
            }
        }
        if (state.discover.albums.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Spacing.screen),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                items(state.discover.albums, key = { it.id }) { album ->
                    RemoteAlbumRow(
                        album = album,
                        progress = state.albumProgress[album.id],
                        onDownload = { actions.downloadAlbum(album) },
                        onOpen = { onOpenLink(album.url) },
                        modifier = Modifier.width(148.dp),
                    )
                }
            }
        }
        if (state.songs.isEmpty() && state.discover.albums.isEmpty()) {
            Text(
                text = stringResource(R.string.artist_more_from_empty, artistName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.screen),
            )
        }
    }
}

private val AVATAR_SIZE = 184.dp

private fun sampleRemoteSong(artist: String) = RemoteSong(
    id = "remote-song",
    title = "Remote Song",
    artists = listOf(artist),
    album = "Remote Album",
    coverUrl = "",
    durationSeconds = 200,
    url = "https://music.youtube.com/watch?v=remote_song",
    source = CatalogSource.YouTube,
    previewUrl = "",
    year = "",
    raw = "{}",
)

private fun sampleRemoteAlbum(artist: String) = RemoteAlbum(
    id = "remote-album",
    title = "Remote Album",
    artist = artist,
    coverUrl = "",
    year = "2024",
    url = "https://music.youtube.com/browse/remote_album",
    releaseType = "Album",
)

@PhonePreviews
@Composable
private fun ArtistPreview() {
    val artist = PreviewData.artists.first()
    DowntifyTheme {
        ArtistScreen(
            state = ArtistUiState(loading = false, artist = artist, songs = artist.tracks),
            onBack = {},
            onAlbum = {},
            onOpenLink = {},
            onSimilar = { _, _ -> },
            onPlay = {},
            onPlayOrPause = {},
            onShuffle = {},
        )
    }
}

@PhonePreviews
@Composable
private fun ArtistDiscoverPreview() {
    val artist = PreviewData.artists.first()
    val discover = ArtistDiscover(
        remoteName = artist.name,
        coverUrl = null,
        songs = listOf(sampleRemoteSong(artist.name)),
        albums = listOf(sampleRemoteAlbum(artist.name)),
    )
    DowntifyTheme {
        ArtistScreen(
            state = ArtistUiState(
                loading = false,
                artist = artist,
                songs = artist.tracks,
                discover = ArtistDiscoverState.Ready(discover, emptyList(), emptyMap()),
            ),
            onBack = {},
            onAlbum = {},
            onOpenLink = {},
            onSimilar = { _, _ -> },
            onPlay = {},
            onPlayOrPause = {},
            onShuffle = {},
        )
    }
}

@PhonePreviews
@Composable
private fun ArtistDiscoverLoadingPreview() {
    val artist = PreviewData.artists.first()
    DowntifyTheme {
        ArtistScreen(
            state = ArtistUiState(
                loading = false,
                artist = artist,
                songs = artist.tracks,
                discover = ArtistDiscoverState.Loading,
            ),
            onBack = {},
            onAlbum = {},
            onOpenLink = {},
            onSimilar = { _, _ -> },
            onPlay = {},
            onPlayOrPause = {},
            onShuffle = {},
        )
    }
}

@PhonePreviews
@Composable
private fun ArtistDiscoverFailedPreview() {
    val artist = PreviewData.artists.first()
    DowntifyTheme {
        ArtistScreen(
            state = ArtistUiState(
                loading = false,
                artist = artist,
                songs = artist.tracks,
                discover = ArtistDiscoverState.Failed(null),
            ),
            onBack = {},
            onAlbum = {},
            onOpenLink = {},
            onSimilar = { _, _ -> },
            onPlay = {},
            onPlayOrPause = {},
            onShuffle = {},
        )
    }
}
