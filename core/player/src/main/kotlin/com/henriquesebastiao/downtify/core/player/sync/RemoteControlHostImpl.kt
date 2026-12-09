package com.henriquesebastiao.downtify.core.player.sync

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.henriquesebastiao.downtify.core.data.devices.DevicesRepository
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.RemoteCommand
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.player.PlayerEvent
import com.henriquesebastiao.downtify.core.player.QueueMapping
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * Carries out what other devices ask of this one (`playback_command` for this install's player id) and
 * pauses when another device took the session over (`playback_transferred`). Everything runs on the
 * dispatcher the player lives on (the main thread). A follower of a group hands transport commands to the
 * leader instead; the volume stays local. The player's own volume (the `playerVolume` setting) is applied
 * to the player from the moment it is attached.
 */
@Singleton
internal class RemoteControlHostImpl(
    private val devices: DevicesRepository,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val sessions: SessionStore,
    private val gate: SyncGate,
    scope: CoroutineScope,
    mainDispatcher: CoroutineDispatcher,
) : RemoteControlHost {
    @Inject
    constructor(
        devices: DevicesRepository,
        settings: SettingsRepository,
        library: LibraryRepository,
        sessions: SessionStore,
        gate: SyncGate,
        @ApplicationScope scope: CoroutineScope,
    ) : this(devices, settings, library, sessions, gate, scope, Dispatchers.Main.immediate)

    private val main = CoroutineScope(scope.coroutineContext + mainDispatcher)
    private val mutableEvents = MutableSharedFlow<PlayerEvent>(extraBufferCapacity = EVENT_BUFFER)
    private var jobs = emptyList<Job>()

    override val events: SharedFlow<PlayerEvent> = mutableEvents.asSharedFlow()

    override fun attach(player: ExoPlayer, reportNow: () -> Unit) {
        detach()
        jobs = listOf(
            main.launch { settings.playerVolume.collect { player.volume = it } },
            main.launch {
                devices.liveEvents.collect { event ->
                    when (event) {
                        is PlaybackLiveEvent.Command -> onCommand(player, event, reportNow)
                        is PlaybackLiveEvent.Transferred -> onTransferred(player, event, reportNow)
                        else -> Unit
                    }
                }
            },
        )
    }

    override fun detach() {
        jobs.forEach(Job::cancel)
        jobs = emptyList()
    }

    private suspend fun onTransferred(player: Player, event: PlaybackLiveEvent.Transferred, reportNow: () -> Unit) {
        if (event.player != settings.clientId()) return
        player.pause()
        mutableEvents.tryEmit(PlayerEvent.HandedOver(event.to))
        reportNow()
    }

    private suspend fun onCommand(player: Player, event: PlaybackLiveEvent.Command, reportNow: () -> Unit) {
        if (event.player != settings.clientId()) return
        val command = event.command
        if (command.action == RemoteAction.Volume) {
            setVolume(player, command.level)
        } else if (!relayed(command)) {
            run(player, command)
        }
        reportNow()
    }

    /** A follower's controls belong to the leader: true when it took the command. */
    private suspend fun relayed(command: RemoteCommand): Boolean =
        gate.inGroup && gate.relayToLeader(command.action, command.positionSeconds, command.queue)

    private suspend fun setVolume(player: Player, level: Float?) {
        // 0..1 or nothing: a stray value must not blast or mute the phone.
        if (level == null || level.isNaN() || level !in 0f..1f) return
        player.volume = level
        settings.setPlayerVolume(level)
    }

    private fun run(player: Player, command: RemoteCommand) {
        when (command.action) {
            RemoteAction.Play -> {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                player.play()
            }

            RemoteAction.Pause -> player.pause()

            RemoteAction.Next -> player.seekToNext()

            RemoteAction.Previous -> player.seekToPrevious()

            RemoteAction.Seek -> command.positionSeconds?.let { player.seekTo((it.coerceAtLeast(0.0) * MS).toLong()) }

            RemoteAction.Load -> load(player, command)

            RemoteAction.Volume -> Unit
        }
    }

    private fun load(player: Player, command: RemoteCommand) {
        val queue = command.queue ?: return
        val tracks = library.library.value?.tracks ?: return
        val resolved = QueueMapping.resolve(queue, tracks) ?: return
        QueueMapping.load(player, resolved, sessions.current?.baseUrl, command.positionSeconds ?: 0.0, play = true)
    }

    private companion object {
        const val EVENT_BUFFER = 4
        const val MS = 1000.0
    }
}
