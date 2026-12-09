package com.henriquesebastiao.downtify.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.component.PageHeader
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.SectionCard
import com.henriquesebastiao.downtify.core.designsystem.component.Tag
import com.henriquesebastiao.downtify.core.designsystem.component.TagTone
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.ListStyle
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

/** Everything the devices screen can ask for. */
data class DevicesActions(
    val onBack: () -> Unit = {},
    val onThisVolume: (Float) -> Unit = {},
    val onContinueHere: (String) -> Unit = {},
    val onPlayHere: () -> Unit = {},
    val onPlayThere: (String) -> Unit = {},
    val onPlayOnAll: () -> Unit = {},
    val onLeaveGroup: () -> Unit = {},
    val onDeviceVolume: (String, Float) -> Unit = { _, _ -> },
    val onTogglePlay: (String, Boolean) -> Unit = { _, _ -> },
    val onNext: (String) -> Unit = {},
    val onPrevious: (String) -> Unit = {},
    val onDismissFailed: () -> Unit = {},
)

@Composable
fun DevicesRoute(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: DevicesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DevicesScreen(
        state = state,
        actions = DevicesActions(
            onBack = onBack,
            onThisVolume = viewModel::setThisVolume,
            onContinueHere = viewModel::continueHere,
            onPlayHere = viewModel::playHere,
            onPlayThere = viewModel::playThere,
            onPlayOnAll = viewModel::playOnAll,
            onLeaveGroup = viewModel::leaveGroup,
            onDeviceVolume = viewModel::setVolume,
            onTogglePlay = viewModel::togglePlay,
            onNext = viewModel::next,
            onPrevious = viewModel::previous,
            onDismissFailed = viewModel::dismissFailed,
        ),
        modifier = modifier,
    )
}

/**
 * The account's players: this device with its own volume, then each other device with what it plays,
 * "Continue here", a volume slider (only when it told its volume) and a small remote. In a
 * synchronized group the sound can be moved here, there or to every device, and the group left.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DevicesScreen(state: DevicesUiState, actions: DevicesActions, modifier: Modifier = Modifier) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    val failedText = stringResource(R.string.devices_continue_failed)
    LaunchedEffect(state.failed) {
        if (state.failed) {
            snackbar.showSnackbar(failedText)
            actions.onDismissFailed()
        }
    }
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PageHeader(
                title = stringResource(R.string.devices_title),
                onBack = actions.onBack,
                backLabel = stringResource(R.string.action_back),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (!state.loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.sm).plusBottomBars(),
            verticalArrangement = Arrangement.spacedBy(ListStyle.Separated.gap),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item(key = "self") { ThisDeviceCard(state, actions) }
            if (state.empty) {
                item(key = "empty") {
                    EmptyState(
                        icon = DowntifyIcons.Devices,
                        title = stringResource(R.string.devices_empty),
                        body = stringResource(R.string.devices_empty_body),
                        hero = true,
                    )
                }
            } else {
                item(key = "others") {
                    Text(
                        stringResource(R.string.devices_other_devices),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = Spacing.md, start = Spacing.xs),
                    )
                }
                items(state.devices, key = { it.id }) { device -> DeviceCard(device, state.inGroup, actions) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThisDeviceCard(state: DevicesUiState, actions: DevicesActions) {
    SectionCard(
        icon = DowntifyIcons.Devices,
        title = stringResource(R.string.devices_this_device),
        modifier = Modifier.fillMaxWidth(),
    ) {
        state.remoteLeader?.let { Text(stringResource(R.string.devices_remote_listening, it)) }
        if (state.thisTitle.isNotBlank()) {
            Text(state.thisTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        VolumeRow(state.thisVolume, actions.onThisVolume)
        if (state.inGroup) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                ChoiceButton(stringResource(R.string.devices_play_here), state.onlyHere, actions.onPlayHere)
                ChoiceButton(stringResource(R.string.devices_play_all), state.onAll, actions.onPlayOnAll)
                OutlinedButton(onClick = actions.onLeaveGroup) { Text(stringResource(R.string.devices_leave_group)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceCard(device: DeviceRow, inGroup: Boolean, actions: DevicesActions) {
    SectionCard(
        icon = DowntifyIcons.Devices,
        title = device.name.ifBlank { stringResource(R.string.devices_connected_device) },
        trailing = if (device.silent) {
            { Tag(stringResource(R.string.devices_silent), tone = TagTone.Secondary, small = true) }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = device.song?.let { song -> songLine(song) } ?: stringResource(R.string.devices_nothing_playing),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        device.volume?.let { volume -> VolumeRow(volume) { actions.onDeviceVolume(device.id, it) } }
        if (device.hasSession) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleButton(
                    DowntifyIcons.Previous,
                    stringResource(R.string.player_previous),
                    { actions.onPrevious(device.id) },
                )
                CircleButton(
                    if (device.playing) DowntifyIcons.Pause else DowntifyIcons.Play,
                    stringResource(if (device.playing) R.string.player_pause else R.string.player_play),
                    { actions.onTogglePlay(device.id, device.playing) },
                )
                CircleButton(DowntifyIcons.Next, stringResource(R.string.player_next), { actions.onNext(device.id) })
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (device.hasSession) {
                Button(onClick = { actions.onContinueHere(device.id) }) {
                    Text(stringResource(R.string.devices_continue_here))
                }
            }
            if (inGroup) {
                ChoiceButton(stringResource(R.string.devices_play_there), device.sounding) {
                    actions.onPlayThere(device.id)
                }
            }
        }
    }
}

/** A choice among the group's outputs: filled while it is the one in force. */
@Composable
private fun ChoiceButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick) { Text(label) }
    } else {
        FilledTonalButton(onClick = onClick) { Text(label) }
    }
}

@Composable
private fun songLine(song: SyncedSong): String = listOf(song.title, song.artist).filter { it.isNotBlank() }
    .joinToString(" · ")

/** A volume slider that follows the finger and sends its level once, when it is let go. */
@Composable
private fun VolumeRow(level: Float, onCommit: (Float) -> Unit) {
    var dragged by remember(level) { mutableFloatStateOf(level) }
    val label = stringResource(R.string.devices_volume)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Slider(
            value = dragged,
            onValueChange = { dragged = it },
            onValueChangeFinished = { onCommit(dragged) },
            valueRange = 0f..1f,
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
        )
    }
}

private val previewSong = SyncedSong("t1", "a.flac", "Midnight City", "M83", "Hurry Up, We're Dreaming", 243.0)

@PhonePreviews
@Composable
private fun DevicesPreview() {
    DowntifyTheme {
        DevicesScreen(
            state = DevicesUiState(
                loaded = true,
                thisTitle = "Midnight City",
                devices = listOf(
                    DeviceRow(
                        "a:1",
                        "Web (Firefox on Linux)",
                        previewSong,
                        playing = true,
                        volume = 0.6f,
                        hasSession = true,
                    ),
                    DeviceRow("b:2", "", volume = null),
                ),
            ),
            actions = DevicesActions(),
        )
    }
}

@PhonePreviews
@Composable
private fun DevicesGroupPreview() {
    DowntifyTheme {
        DevicesScreen(
            state = DevicesUiState(
                loaded = true,
                inGroup = true,
                onlyHere = true,
                devices = listOf(
                    DeviceRow("a:1", "Living room", previewSong, playing = true, hasSession = true, silent = true),
                ),
            ),
            actions = DevicesActions(),
        )
    }
}

@PhonePreviews
@Composable
private fun DevicesEmptyPreview() {
    DowntifyTheme { DevicesScreen(state = DevicesUiState(loaded = true), actions = DevicesActions()) }
}

@PhonePreviews
@Composable
private fun DevicesLoadingPreview() {
    DowntifyTheme { DevicesScreen(state = DevicesUiState(), actions = DevicesActions()) }
}
