package com.henriquesebastiao.downtify.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.devices.DevicesRepository
import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.player.PlayerController
import com.henriquesebastiao.downtify.core.player.sync.SyncEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The devices screen: the account's other players, their remote control, and the synchronized group. */
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val devices: DevicesRepository,
    private val player: PlayerController,
    engine: SyncEngine,
) : ViewModel() {
    private val loaded = MutableStateFlow(false)
    private val failed = MutableStateFlow(false)

    private val network = combine(devices.sessions, devices.present, devices.group, devices.selfId) { s, p, g, id ->
        Network(s, p, g, id)
    }

    private val local = combine(
        player.volume,
        player.state.map { state -> state.track?.displayTitle ?: state.stream?.title ?: state.episode?.title.orEmpty() }
            .distinctUntilChanged(),
        engine.remoteView,
        combine(loaded, failed, ::Pair),
    ) { volume, title, remote, (isLoaded, hasFailed) ->
        Local(volume, title, remote?.leaderName, isLoaded, hasFailed)
    }

    val uiState: StateFlow<DevicesUiState> = combine(network, local) { net, loc ->
        val self = net.group?.let { g -> (g.members + g.leader).firstOrNull { it.id == net.selfId } }
        val others = net.group?.let { g -> (g.members + g.leader).distinctBy { it.id }.filter { it.id != net.selfId } }
            .orEmpty()
        DevicesUiState(
            loaded = loc.loaded,
            thisTitle = loc.title,
            thisVolume = loc.volume,
            devices = mergeDevices(net.sessions, net.present, net.group, net.selfId),
            inGroup = net.group != null,
            onlyHere = self?.output == true && others.isNotEmpty() && others.none { it.output },
            onAll = net.group != null && self?.output != false && others.all { it.output },
            remoteLeader = loc.remoteLeader,
            failed = loc.failed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DevicesUiState())

    init {
        viewModelScope.launch {
            devices.refresh()
            loaded.value = true
        }
    }

    fun setThisVolume(level: Float) = player.setVolume(level)

    /** Loads the device's queue where it was, then asks the server to move the playback here. */
    fun continueHere(id: String) {
        val session: PlaybackSession = devices.sessions.value.firstOrNull { it.id == id } ?: return
        val queue = session.queue ?: QueueRef(listOf(session.track), 0)
        player.loadQueue(queue, session.positionSeconds)
        viewModelScope.launch { if (!devices.transfer(id)) failed.value = true }
    }

    fun dismissFailed() {
        failed.value = false
    }

    fun playHere() = withSelf { devices.setOutput(listOf(it)) }
    fun playThere(id: String) = launch { devices.setOutput(listOf(id)) }
    fun playOnAll() = launch { devices.setOutput(null) }
    fun leaveGroup() = withSelf { devices.leave(it) }

    fun setVolume(id: String, level: Float) = launch { devices.command(id, RemoteAction.Volume, level = level) }
    fun togglePlay(id: String, playing: Boolean) =
        launch { devices.command(id, if (playing) RemoteAction.Pause else RemoteAction.Play) }
    fun next(id: String) = launch { devices.command(id, RemoteAction.Next) }
    fun previous(id: String) = launch { devices.command(id, RemoteAction.Previous) }

    private fun withSelf(block: suspend (String) -> Unit) {
        val self = devices.selfId.value ?: return
        launch { block(self) }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private class Network(
        val sessions: List<PlaybackSession>,
        val present: List<PresenceDevice>,
        val group: SyncGroup?,
        val selfId: String?,
    )

    private class Local(
        val volume: Float,
        val title: String,
        val remoteLeader: String?,
        val loaded: Boolean,
        val failed: Boolean,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
