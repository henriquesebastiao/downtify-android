package com.henriquesebastiao.downtify.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.CoverTheme
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.MarqueeText
import com.henriquesebastiao.downtify.core.designsystem.component.MiniPlayerButton
import com.henriquesebastiao.downtify.core.designsystem.component.MiniPlayerCard
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.PlaybackControls
import com.henriquesebastiao.downtify.core.designsystem.component.PlaybackLabels
import com.henriquesebastiao.downtify.core.designsystem.component.WavySeekBar
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.model.formatDuration
import com.henriquesebastiao.downtify.core.player.sync.RemoteView

/** What the remote Now Playing asks for: the leader's transport, listening here, the devices screen. */
data class RemoteActions(
    val onCollapse: () -> Unit = {},
    val onTogglePlay: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onListenHere: () -> Unit = {},
    val onOpenDevices: () -> Unit = {},
)

/**
 * The mini player of a device that follows a group without sounding: what the leader plays and its
 * transport, sent to the leader. Tapping the card opens [RemoteNowPlaying], where listening here is offered.
 */
@Composable
fun RemoteMiniPlayer(
    view: RemoteView,
    coverUrl: String?,
    onOpen: () -> Unit,
    actions: RemoteActions,
    modifier: Modifier = Modifier,
    attached: Boolean = false,
    coverModifier: Modifier = Modifier,
) {
    CoverTheme(coverUrl) {
        MiniPlayerCard(
            title = view.song.title,
            subtitle = stringResource(R.string.devices_remote_listening, view.leaderName),
            coverUrl = coverUrl,
            onOpen = onOpen,
            openLabel = stringResource(R.string.player_open),
            attached = attached,
            coverModifier = coverModifier,
            modifier = modifier,
        ) {
            MiniPlayerButton(DowntifyIcons.Previous, stringResource(R.string.player_previous), actions.onPrevious)
            MiniPlayerButton(
                if (view.playing) DowntifyIcons.Pause else DowntifyIcons.Play,
                stringResource(if (view.playing) R.string.player_pause else R.string.player_play),
                actions.onTogglePlay,
                main = true,
                playing = view.playing,
            )
            MiniPlayerButton(DowntifyIcons.Next, stringResource(R.string.player_next), actions.onNext)
        }
    }
}

/**
 * Now Playing as a remote control: the leader's song, its place and its transport (every press goes to
 * the leader), and the invitation to listen on this device, which moves the sound here.
 */
@Composable
fun RemoteNowPlaying(
    view: RemoteView,
    coverUrl: String?,
    actions: RemoteActions,
    modifier: Modifier = Modifier,
    coverModifier: Modifier = Modifier,
) {
    CoverTheme(coverUrl) {
        val scheme = MaterialTheme.colorScheme
        Surface(
            color = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
            modifier = modifier.fillMaxSize(),
        ) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = Spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                RemoteHeader(view.leaderName, actions)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Artwork(
                        url = coverUrl,
                        contentDescription = null,
                        shape = DowntifyShape.Artwork,
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .fillMaxWidth()
                            .aspectRatio(1f, matchHeightConstraintsFirst = true)
                            .then(coverModifier),
                    )
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    MarqueeText(view.song.title, style = MaterialTheme.typography.headlineMedium)
                    MarqueeText(
                        view.song.artist,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.alpha(0.8f),
                    )
                }
                val duration = view.song.durationSeconds.coerceAtLeast(1.0)
                WavySeekBar(
                    progress = (view.positionSeconds / duration).toFloat(),
                    onSeek = {},
                    playing = view.playing,
                    timeAt = { formatDuration(it * duration) },
                    duration = formatDuration(view.song.durationSeconds),
                    contentDescription = stringResource(R.string.player_seek),
                    enabled = false,
                )
                PlaybackControls(
                    playing = view.playing,
                    onTogglePlay = actions.onTogglePlay,
                    onPrevious = actions.onPrevious,
                    onNext = actions.onNext,
                    labels = PlaybackLabels(
                        play = stringResource(R.string.player_play),
                        pause = stringResource(R.string.player_pause),
                        previous = stringResource(R.string.player_previous),
                        next = stringResource(R.string.player_next),
                    ),
                )
                FilledTonalButton(onClick = actions.onListenHere, modifier = Modifier.padding(bottom = Spacing.md)) {
                    Text(stringResource(R.string.devices_tap_to_listen))
                }
            }
        }
    }
}

@Composable
private fun RemoteHeader(leaderName: String, actions: RemoteActions) {
    Row(
        Modifier.fillMaxWidth().height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        CircleButton(
            DowntifyIcons.Collapse,
            stringResource(R.string.player_close),
            actions.onCollapse,
            containerColor = playerTint(),
            contentColor = playerContent(),
        )
        Text(
            stringResource(R.string.devices_remote_listening, leaderName),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        CircleButton(
            DowntifyIcons.Devices,
            stringResource(R.string.nav_devices),
            actions.onOpenDevices,
            containerColor = playerTint(),
            contentColor = playerContent(),
        )
    }
}

private val previewView = RemoteView(
    song = SyncedSong("t1", "a.flac", "Midnight City", "M83", "Hurry Up, We're Dreaming", 243.0),
    positionSeconds = 70.0,
    playing = true,
    leaderName = "Living room",
)

@PhonePreviews
@Composable
private fun RemoteNowPlayingPreview() {
    DowntifyTheme { RemoteNowPlaying(previewView, coverUrl = null, actions = RemoteActions()) }
}

@PhonePreviews
@Composable
private fun RemoteMiniPlayerPreview() {
    DowntifyTheme {
        Surface {
            RemoteMiniPlayer(
                previewView,
                coverUrl = null,
                onOpen = {},
                actions = RemoteActions(),
                modifier = Modifier.padding(Spacing.screen),
            )
        }
    }
}
