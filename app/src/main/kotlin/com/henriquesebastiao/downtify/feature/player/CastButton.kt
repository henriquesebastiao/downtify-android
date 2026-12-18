package com.henriquesebastiao.downtify.feature.player

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.cast.MediaRouteButton
import androidx.media3.common.util.UnstableApi

/** Whether this phone can cast (Google Play services and the Cast framework are there). */
val LocalCastAvailable = staticCompositionLocalOf { false }

/**
 * The cast button, in the player header's tint: it lists the Chromecasts and Cast speakers on the
 * network, and shows when one is playing. Nothing where Cast isn't [LocalCastAvailable].
 */
@OptIn(UnstableApi::class)
@Composable
fun CastButton(modifier: Modifier = Modifier) {
    if (!LocalCastAvailable.current) return
    Surface(shape = CircleShape, color = playerTint(), modifier = modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides playerContent()) {
                MediaRouteButton()
            }
        }
    }
}
