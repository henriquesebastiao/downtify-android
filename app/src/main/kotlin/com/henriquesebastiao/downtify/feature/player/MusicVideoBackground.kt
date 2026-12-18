package com.henriquesebastiao.downtify.feature.player

import androidx.annotation.OptIn as MediaOptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.henriquesebastiao.downtify.core.model.VideoCrop
import com.henriquesebastiao.downtify.core.model.VideoFill
import kotlin.math.roundToInt

/**
 * The music video of the song playing, behind Now Playing (call it inside the cover's theme): it
 * plays only while this is on screen and [active] (lyrics or the queue aren't over it), and only
 * once the app is in front.
 */
@Composable
fun NowPlayingVideo(active: Boolean, viewModel: MusicVideoViewModel = hiltViewModel()) {
    LifecycleStartEffect(viewModel, active) {
        if (active) viewModel.attach() else viewModel.detach()
        onStopOrDispose { viewModel.detach() }
    }
    val layer by viewModel.layer.collectAsStateWithLifecycle()
    layer?.let { MusicVideoBackground(it.player, it.video.crop, it.ready) }
}

/**
 * A silent video filling its box like a cover image, edges and burnt-in bars cropped away
 * ([VideoFill]), fading in on its first picture under a veil of the cover's color that keeps the
 * title, the controls and the lyrics readable.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@MediaOptIn(UnstableApi::class)
@Composable
fun MusicVideoBackground(player: Player, crop: VideoCrop?, ready: Boolean, modifier: Modifier = Modifier) {
    var size by remember(player) { mutableStateOf(player.videoSize) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                size = videoSize
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val shown by animateFloatAsState(
        targetValue = if (ready) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "video",
    )
    val veil = MaterialTheme.colorScheme.primaryContainer
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().graphicsLayer { alpha = shown }) {
        val width = (size.width * size.pixelWidthHeightRatio).roundToInt()
        val placement = VideoFill.cover(
            width,
            size.height,
            crop,
            constraints.maxWidth.toFloat(),
            constraints.maxHeight.toFloat(),
        )
        // The surface is there from the start: without it the video never decodes, and its size never comes.
        PlayerSurface(
            player = player,
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(
                    placement?.let { Constraints.fixed(it.width.roundToInt(), it.height.roundToInt()) }
                        ?: constraints,
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(placement?.left?.roundToInt() ?: 0, placement?.top?.roundToInt() ?: 0)
                }
            },
        )
        Box(Modifier.fillMaxSize().background(veil.copy(alpha = VEIL_ALPHA)))
    }
}

/** How much of the cover's color lies over the video: the web app darkens it about as much. */
private const val VEIL_ALPHA = 0.72f
