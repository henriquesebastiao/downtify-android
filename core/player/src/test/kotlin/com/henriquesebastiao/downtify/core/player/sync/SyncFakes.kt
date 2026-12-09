package com.henriquesebastiao.downtify.core.player.sync

import com.henriquesebastiao.downtify.core.data.devices.DevicesRepository
import com.henriquesebastiao.downtify.core.model.LeadResult
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncMember
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.SyncedSong
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

fun song(file: String, duration: Double = 200.0) =
    SyncedSong(trackId = "id-$file", file = file, title = file, artist = "X", album = "Y", durationSeconds = duration)

fun group(leader: String, vararg ids: String, silent: Set<String> = emptySet()): SyncGroup {
    fun member(id: String) = SyncMember(id, id, output = id !in silent)
    return SyncGroup("g1", member(leader), ids.map(::member))
}

data class Command(val sessionId: String, val action: RemoteAction, val positionSeconds: Double?, val queue: QueueRef?)

class FakeDevices : DevicesRepository {
    override val sessions = MutableStateFlow<List<PlaybackSession>>(emptyList())
    override val present = MutableStateFlow<List<PresenceDevice>>(emptyList())
    override val group = MutableStateFlow<SyncGroup?>(null)
    override val selfId = MutableStateFlow<String?>("me")
    private val events = MutableSharedFlow<PlaybackLiveEvent>(extraBufferCapacity = 64)
    override val liveEvents: SharedFlow<PlaybackLiveEvent> = events

    val sentStates = mutableListOf<SyncState>()
    val pings = mutableListOf<Double>()
    val leads = mutableListOf<String>()
    val commands = mutableListOf<Command>()
    var commandResult = true

    fun emit(event: PlaybackLiveEvent) {
        events.tryEmit(event)
    }

    override suspend fun refresh() = Unit

    override suspend fun transfer(sessionId: String) = true

    override suspend fun command(
        sessionId: String,
        action: RemoteAction,
        positionSeconds: Double?,
        queue: QueueRef?,
        level: Float?,
    ): Boolean {
        commands += Command(sessionId, action, positionSeconds, queue)
        return commandResult
    }

    override suspend fun startSync(leaderId: String, memberIds: List<String>) = true

    override suspend fun leave(id: String) = true

    override suspend fun endSync() = true

    override suspend fun lead(id: String, take: Boolean, claim: Boolean): LeadResult {
        leads += id
        return LeadResult.Refused
    }

    override suspend fun setOutput(ids: List<String>?) = true

    override fun announcePresence(volume: Float?) = Unit

    override fun sendLeaderState(state: SyncState): Boolean {
        sentStates += state
        return true
    }

    override fun sendClockPing(t0: Double): Boolean {
        pings += t0
        return true
    }

    override fun dispatch(event: PlaybackLiveEvent) = emit(event)

    override fun onSocketOpened() = Unit
}

internal class FakePort : SyncPlayerPort {
    override var listener: SyncPlayerPort.Listener? = null
    override var currentSong: SyncedSong? = null
    override var currentIndex = 0
    override var positionSeconds = 0.0
    override var isPlaying = true
    override var isBuffering = false
    override var isEnded = false
    override var outputLatencySeconds = 0.0

    val seeks = mutableListOf<Double>()
    val rates = mutableListOf<Float?>()
    val loads = mutableListOf<Triple<SyncedSong, Double, Boolean>>()
    val queues = mutableListOf<Pair<List<SyncedSong>, Int>>()
    val adopted = mutableListOf<Pair<List<SyncedSong>, Int>>()
    var pauses = 0
    var plays = 0
    var releases = 0

    override fun play() {
        plays++
        isPlaying = true
    }

    override fun pause() {
        pauses++
        isPlaying = false
    }

    override fun seekExact(seconds: Double) {
        seeks += seconds
        positionSeconds = seconds
    }

    override fun setRate(rate: Float?) {
        rates += rate
    }

    override fun load(song: SyncedSong, positionSeconds: Double, play: Boolean): Boolean {
        loads += Triple(song, positionSeconds, play)
        currentSong = song
        this.positionSeconds = positionSeconds
        isPlaying = play
        return true
    }

    override fun loadQueue(songs: List<SyncedSong>, index: Int, positionSeconds: Double, play: Boolean): Boolean {
        queues += songs to index
        currentSong = songs[index]
        this.positionSeconds = positionSeconds
        isPlaying = play
        return true
    }

    override fun adoptQueue(songs: List<SyncedSong>, index: Int) {
        adopted += songs to index
    }

    override fun release() {
        releases++
        currentSong = null
        isPlaying = false
    }
}
