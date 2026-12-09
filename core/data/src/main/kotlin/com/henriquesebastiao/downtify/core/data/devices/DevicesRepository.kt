package com.henriquesebastiao.downtify.core.data.devices

import com.henriquesebastiao.downtify.core.model.LeadResult
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The account's other players and the synchronized group: what Continue here, the remote control and
 * synchronized playback read and do. Calls answer false (or [LeadResult.Failed]) when the server
 * doesn't offer the feature (404, no accounts) or can't be reached.
 */
@Suppress("TooManyFunctions")
interface DevicesRepository {
    /** The account's players, this install's own entry left out. */
    val sessions: StateFlow<List<PlaybackSession>>

    /** The connected devices, playing or not. */
    val present: StateFlow<List<PresenceDevice>>

    val group: StateFlow<SyncGroup?>

    /** This install's own id in the group (`<device id>:<client id>`), once `presence` told it. */
    val selfId: StateFlow<String?>

    /** Every playback frame, as it arrives, for the player side (commands, handovers, leader states). */
    val liveEvents: SharedFlow<PlaybackLiveEvent>

    suspend fun refresh()

    suspend fun transfer(sessionId: String): Boolean

    suspend fun command(
        sessionId: String,
        action: RemoteAction,
        positionSeconds: Double? = null,
        queue: QueueRef? = null,
        level: Float? = null,
    ): Boolean

    suspend fun startSync(leaderId: String, memberIds: List<String>): Boolean

    suspend fun leave(id: String): Boolean

    suspend fun endSync(): Boolean

    suspend fun lead(id: String, take: Boolean = false, claim: Boolean = false): LeadResult

    /** Chooses who sounds: [ids], or everyone when null (`"all"`). */
    suspend fun setOutput(ids: List<String>?): Boolean

    /** Tells the server this device is connected (`presence`), with its volume. */
    fun announcePresence(volume: Float?)

    /** Sends the leader's `sync_state` on the socket; false when it can't be sent. */
    fun sendLeaderState(state: SyncState): Boolean

    /** Sends a `clock_ping` stamped [t0] (this device's monotonic clock, ms). */
    fun sendClockPing(t0: Double): Boolean

    /** Hands a decoded frame to the repository (called by `SyncCoordinator`). */
    fun dispatch(event: PlaybackLiveEvent)

    /** The WebSocket (re)opened: announce presence, fetch the sessions and the group again. */
    fun onSocketOpened()
}
