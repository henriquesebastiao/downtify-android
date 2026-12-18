package com.henriquesebastiao.downtify.feature.videos

import androidx.annotation.OptIn as MediaOptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyDarkColors
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyType
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.designsystem.theme.amoled
import com.henriquesebastiao.downtify.core.model.SavedMusicVideo
import com.henriquesebastiao.downtify.core.model.VideoCrop
import com.henriquesebastiao.downtify.core.model.VideoFill
import com.henriquesebastiao.downtify.core.model.formatDuration
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Opens a list of music videos full screen at an index: null outside [VideoWatchHost]. */
val LocalWatchVideo = compositionLocalOf<((List<SavedMusicVideo>, Int) -> Unit)?> { null }

/** Provides [LocalWatchVideo] to [content] and shows the video over everything while one plays. */
@Composable
fun VideoWatchHost(content: @Composable () -> Unit) {
    val model: VideoWatchViewModel = hiltViewModel()
    val watching by model.watching.collectAsStateWithLifecycle()
    val open = remember(model) { { list: List<SavedMusicVideo>, index: Int -> model.open(list, index) } }
    CompositionLocalProvider(LocalWatchVideo provides open, content = content)
    watching?.let { now ->
        VideoWatchDialog(
            watching = now,
            onClose = model::close,
            onListen = model::listen,
            onRetry = model::retry,
        )
    }
}

/**
 * The video full screen, over everything and with the system bars out of the way: the picture as
 * large as fits (burnt-in bars zoomed away), the controls over it after a tap, gone again while it
 * plays.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VideoWatchDialog(watching: Watching, onClose: () -> Unit, onListen: () -> Unit, onRetry: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Immersive()
        // Pictures play on black, whatever the app's theme; the user's font stays.
        MaterialExpressiveTheme(
            colorScheme = DowntifyDarkColors.amoled(),
            motionScheme = MaterialTheme.motionScheme,
            shapes = MaterialTheme.shapes,
            typography = MaterialTheme.typography,
        ) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                VideoWatchScreen(watching, onClose, onListen, onRetry)
            }
        }
    }
}

/** Hides the status and navigation bars while the video shows; a swipe brings them back a moment. */
@Composable
private fun Immersive() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun VideoWatchScreen(watching: Watching, onClose: () -> Unit, onListen: () -> Unit, onRetry: () -> Unit) {
    val player = watching.player
    var controls by remember { mutableStateOf(true) }
    var playing by remember(player) { mutableStateOf(player.playWhenReady) }
    var positionMs by remember(player) { mutableLongStateOf(0L) }
    var durationMs by remember(player) { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (true) {
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            positionMs = player.currentPosition.coerceAtLeast(0)
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(TICK_MS)
        }
    }
    // The controls step aside a moment after the last touch while it plays.
    var touched by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controls, playing, touched) {
        if (controls && playing) {
            delay(HIDE_MS)
            controls = false
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                controls = !controls
                touched++
            },
    ) {
        VideoPicture(player, watching.video.crop)
        AnimatedVisibility(visible = controls || watching.failed, enter = fadeIn(), exit = fadeOut()) {
            VideoControls(
                watching = watching,
                playing = playing,
                positionMs = positionMs,
                durationMs = durationMs,
                onClose = onClose,
                onListen = onListen,
                onRetry = onRetry,
                onTouch = { touched++ },
            )
        }
    }
}

/** The video, centred and as large as fits, the bars burnt into it zoomed away. */
@MediaOptIn(UnstableApi::class)
@Composable
private fun VideoPicture(player: Player, crop: VideoCrop?) {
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
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val placement = VideoFill.fit(
            (size.width * size.pixelWidthHeightRatio).roundToInt(),
            size.height,
            crop,
            constraints.maxWidth.toFloat(),
            constraints.maxHeight.toFloat(),
        )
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
    }
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VideoControls(
    watching: Watching,
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    onClose: () -> Unit,
    onListen: () -> Unit,
    onRetry: () -> Unit,
    onTouch: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val player = watching.player
    val video = watching.video
    // While the thumb is held, it shows where it goes; the video moves on release.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shade = Brush.verticalGradient(
        listOf(
            scheme.scrim.copy(alpha = SHADE_ALPHA),
            scheme.scrim.copy(alpha = 0f),
            scheme.scrim.copy(alpha = SHADE_ALPHA),
        ),
    )
    Column(
        Modifier.fillMaxSize().background(shade).safeDrawingPadding().padding(Spacing.lg),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            CircleButton(DowntifyIcons.Back, stringResource(R.string.action_back), onClose)
            Column(Modifier.weight(1f)) {
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (video.artist.isNotBlank()) {
                    Text(
                        video.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (watching.hasSong) {
                TextButton(onClick = onListen) { Text(stringResource(R.string.videos_listen)) }
            }
        }
        if (watching.failed) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(stringResource(R.string.videos_failed), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xl, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        onTouch()
                        player.seekToPreviousMediaItem()
                    },
                    enabled = watching.index > 0,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(painterResource(DowntifyIcons.Previous), stringResource(R.string.videos_previous))
                }
                FilledIconButton(
                    onClick = {
                        onTouch()
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                        if (playing) player.pause() else player.play()
                    },
                    modifier = Modifier.size(72.dp),
                ) {
                    Icon(
                        painterResource(if (playing) DowntifyIcons.Pause else DowntifyIcons.Play),
                        stringResource(if (playing) R.string.player_pause else R.string.player_play),
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(
                    onClick = {
                        onTouch()
                        player.seekToNextMediaItem()
                    },
                    enabled = watching.index < watching.videos.lastIndex,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(painterResource(DowntifyIcons.Next), stringResource(R.string.videos_next))
                }
            }
        }
        Column {
            val seekLabel = stringResource(R.string.player_seek)
            Slider(
                value = dragging ?: if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
                onValueChange = {
                    onTouch()
                    dragging = it
                },
                onValueChangeFinished = {
                    dragging?.let { player.seekTo((it * durationMs).toLong()) }
                    dragging = null
                },
                enabled = durationMs > 0,
                modifier = Modifier.semantics { contentDescription = seekLabel },
            )
            Row(Modifier.fillMaxWidth()) {
                val shown = dragging?.let { (it * durationMs).toLong() } ?: positionMs
                Text(formatDuration(shown / MS), style = DowntifyType.dataSmall)
                Box(Modifier.weight(1f))
                Text(formatDuration(durationMs / MS), style = DowntifyType.dataSmall)
            }
        }
    }
}

private const val TICK_MS = 250L
private const val HIDE_MS = 3_000L
private const val SHADE_ALPHA = 0.6f
private const val MS = 1000.0
