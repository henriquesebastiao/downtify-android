package com.henriquesebastiao.downtify.feature.radio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.PageHeader
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.player.PlayingRadio
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

@Composable
fun RadioRoute(onBack: () -> Unit, viewModel: RadioViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.refresh() }
    RadioScreen(state, playback.radio, viewModel::listen, viewModel::stop, viewModel::refresh, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioScreen(
    state: RadioUiState,
    playing: PlayingRadio?,
    onListen: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier, topBar = {
        PageHeader(
            stringResource(R.string.radio_title),
            onBack = onBack,
            backLabel = stringResource(R.string.action_back),
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState())
                .padding(PaddingValues(Spacing.screen).plusBottomBars()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Button(onClick = if (playing == null) onListen else onStop, enabled = !state.connecting) {
                Text(
                    stringResource(
                        if (state.connecting) {
                            R.string.radio_starting
                        } else if (playing != null) {
                            R.string.radio_stop
                        } else {
                            R.string.radio_listen
                        },
                    ),
                )
            }
            Artwork(
                playing?.coverUrl,
                contentDescription = null,
                modifier = Modifier.sizeIn(maxWidth = 320.dp).fillMaxWidth().aspectRatio(1f),
            )
            Text(playing?.title ?: stringResource(R.string.radio_title), style = MaterialTheme.typography.headlineSmall)
            playing?.artist?.takeIf { it.isNotBlank() }?.let { Text(it) }
            if (state.problem != null) {
                Text(
                    stringResource(
                        when (state.problem) {
                            RadioProblem.Unavailable -> R.string.radio_unavailable
                            RadioProblem.Permission -> R.string.radio_permission
                            RadioProblem.Network -> R.string.radio_failed
                        },
                    ),
                )
                TextButton(onClick = onRetry) { Text(stringResource(R.string.radio_retry)) }
            }
            Spacer(Modifier.padding(bottom = Spacing.xl))
        }
    }
}

@PhonePreviews
@Composable
private fun RadioPreview() {
    DowntifyTheme { RadioScreen(RadioUiState(), null, {}, {}, {}, {}) }
}
