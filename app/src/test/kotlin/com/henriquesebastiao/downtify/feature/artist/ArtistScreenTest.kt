package com.henriquesebastiao.downtify.feature.artist

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.model.ArtistDiscover
import com.henriquesebastiao.downtify.core.model.CatalogSource
import com.henriquesebastiao.downtify.core.model.RemoteAlbum
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.ui.common.PreviewData
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(qualifiers = "w360dp-h800dp")
@RunWith(AndroidJUnit4::class)
class ArtistScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val artist = PreviewData.artists.first()

    private val remoteSong = RemoteSong(
        id = "remote-song-id",
        title = "Remote Song",
        artists = listOf(artist.name),
        album = "Remote Album",
        coverUrl = "",
        durationSeconds = 200,
        url = "https://music.youtube.com/watch?v=remote_song",
        source = CatalogSource.YouTube,
        previewUrl = "",
        year = "",
        raw = "{}",
    )

    private val remoteAlbum = RemoteAlbum(
        id = "remote-album-id",
        title = "Remote Album",
        artist = artist.name,
        coverUrl = "",
        year = "2024",
        url = "https://music.youtube.com/browse/remote_album",
        releaseType = "Album",
    )

    private fun show(state: ArtistUiState) {
        compose.setContent {
            DowntifyTheme {
                ArtistScreen(
                    state = state,
                    onBack = {},
                    onAlbum = {},
                    onOpenLink = {},
                    onSimilar = { _, _ -> },
                    onPlay = {},
                    onPlayOrPause = {},
                    onShuffle = {},
                    discoverActions = ArtistViewModel.DiscoverActions(),
                )
            }
        }
    }

    @Test
    fun theMoreFromSectionShowsSongsAndAlbums() {
        val discover = ArtistDiscover(
            remoteName = artist.name,
            coverUrl = null,
            songs = listOf(remoteSong),
            albums = listOf(remoteAlbum),
        )
        val rows = listOf(DiscoverSongRow(remoteSong, job = null, isPlaying = false, isResolving = false))
        show(
            ArtistUiState(
                loading = false,
                artist = artist.copy(albums = emptyList(), tracks = emptyList()),
                songs = emptyList(),
                discover = ArtistDiscoverState.Ready(discover, rows, emptyMap()),
            ),
        )
        compose.onNodeWithText("Remote Song").assertExists()
        compose.onNodeWithText("Remote Album").assertExists()
    }

    @Test
    fun theMoreFromSectionIsHiddenWhenNull() {
        show(
            ArtistUiState(
                loading = false,
                artist = artist.copy(albums = emptyList(), tracks = emptyList()),
                songs = emptyList(),
                discover = null,
            ),
        )
        compose.onNodeWithText("More from").assertDoesNotExist()
    }

    @Test
    fun theMoreFromSectionShowsRetryWhenFailed() {
        show(
            ArtistUiState(
                loading = false,
                artist = artist.copy(albums = emptyList(), tracks = emptyList()),
                songs = emptyList(),
                discover = ArtistDiscoverState.Failed(null),
            ),
        )
        compose.onNodeWithText("Try again").assertExists()
    }

    @Test
    fun aRemoteSongOffersDownloadWhenNotInLibrary() {
        val discover = ArtistDiscover(
            remoteName = artist.name,
            coverUrl = null,
            songs = listOf(remoteSong),
            albums = emptyList(),
        )
        val rows = listOf(DiscoverSongRow(remoteSong, job = null, isPlaying = false, isResolving = false))
        show(
            ArtistUiState(
                loading = false,
                artist = artist.copy(albums = emptyList(), tracks = emptyList()),
                songs = emptyList(),
                discover = ArtistDiscoverState.Ready(discover, rows, emptyMap()),
            ),
        )
        compose.onNodeWithContentDescription("More options for Remote Song").performClick()
        compose.onNodeWithText("Download Remote Song to the server").assertExists()
    }
}
