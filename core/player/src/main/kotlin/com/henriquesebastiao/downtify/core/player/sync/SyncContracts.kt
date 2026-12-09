package com.henriquesebastiao.downtify.core.player.sync

import androidx.media3.exoplayer.ExoPlayer
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncRole
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.player.PlayerEvent
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the player side asks about the synchronized group: whether this device leads, follows or is
 * out of it, and where the user's controls go when it follows.
 */
interface SyncGate {
    val role: StateFlow<SyncRole>

    /** True when this device is a member of a group (leader or follower). */
    val inGroup: Boolean get() = role.value != SyncRole.None

    /**
     * On a follower: sends [action] to the leader (`POST /api/playback/command`) instead of running it
     * here. True when it was relayed; false when this device isn't a follower (run it locally).
     */
    suspend fun relayToLeader(action: RemoteAction, positionSeconds: Double? = null, queue: QueueRef? = null): Boolean
}

/** Carries out the orders other devices send to this one (`playback_command`) and hands over on transfer. */
interface RemoteControlHost {
    /** [PlayerEvent.HandedOver] and [PlayerEvent.TookOver], re-emitted by `PlayerController.events`. */
    val events: SharedFlow<PlayerEvent>

    /**
     * Starts listening for commands on [player] (main thread). [reportNow] makes the activity tracker
     * report the current state at once, so the sender sees the result.
     */
    fun attach(player: ExoPlayer, reportNow: () -> Unit)

    fun detach()
}

/** Keeps this player aligned with the group's leader, or leads it. */
interface SyncEngine {
    fun attach(player: ExoPlayer)

    fun detach()

    /** What to show instead of the player when this device follows without sounding; null otherwise. */
    val remoteView: StateFlow<RemoteView?>

    /**
     * [PlayerEvent.TookOver], when the lead changed hands without this device asking for it (its `from` is
     * the new leader's name, empty for this device). `PlayerController.events` is to re-emit it.
     */
    val events: SharedFlow<PlayerEvent>
}

/** The shared playback shown as a remote control on a member that doesn't sound. */
data class RemoteView(val song: SyncedSong, val positionSeconds: Double, val playing: Boolean, val leaderName: String)
