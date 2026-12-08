package com.henriquesebastiao.downtify.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.player.PlayingRadio

@Composable
internal fun RadioNowPlaying(
    radio: PlayingRadio,
    actions: NowPlayingActions,
    modifier: Modifier = Modifier,
    coverModifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(Spacing.screen),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        CircleButton(DowntifyIcons.Collapse, stringResource(R.string.player_close), actions.onCollapse)
        Text(stringResource(R.string.radio_live), style = MaterialTheme.typography.labelLarge)
        Artwork(
            radio.coverUrl,
            contentDescription = null,
            modifier = Modifier.sizeIn(maxWidth = 400.dp).fillMaxWidth().aspectRatio(1f).then(coverModifier),
        )
        Text(radio.title, style = MaterialTheme.typography.headlineSmall)
        Text(radio.artist, style = MaterialTheme.typography.titleMedium)
        Button(onClick = actions.onStopRadio) { Text(stringResource(R.string.radio_stop)) }
    }
}
