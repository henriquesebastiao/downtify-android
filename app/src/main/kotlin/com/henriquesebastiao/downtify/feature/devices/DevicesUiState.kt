package com.henriquesebastiao.downtify.feature.devices

import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncedSong

/**
 * One of the account's other devices: what it plays (when it says), and what can be done with it.
 * [name] is empty when neither the player nor its presence gave one (the screen then says "Connected device").
 */
data class DeviceRow(
    val id: String,
    val name: String,
    val song: SyncedSong? = null,
    val playing: Boolean = false,
    /** 0..1; null for a device that never said, which hides its slider. */
    val volume: Float? = null,
    /** A session with a song to pick up: "Continue here" and the remote control only exist then. */
    val hasSession: Boolean = false,
    /** A member of the synchronized group that follows without sounding. */
    val silent: Boolean = false,
    /** A member of the synchronized group whose sound is on. */
    val sounding: Boolean = false,
)

/** What the group's sound is doing, for the "Play here / there / on all" buttons. */
data class DevicesUiState(
    /** False until the first answer of the server: the screen shows its loading indicator. */
    val loaded: Boolean = false,
    val thisTitle: String = "",
    val thisVolume: Float = 1f,
    val devices: List<DeviceRow> = emptyList(),
    /** This device belongs to a synchronized group. */
    val inGroup: Boolean = false,
    /** The group plays on this device alone. */
    val onlyHere: Boolean = false,
    /** The group plays on every member. */
    val onAll: Boolean = false,
    /** This device follows a group without sounding (its player shows a remote). */
    val remoteLeader: String? = null,
    /** The last "Continue here" didn't work: a message to show once. */
    val failed: Boolean = false,
) {
    val empty: Boolean get() = devices.isEmpty()
}

/** Merges the sessions and the presences by id (a device may be in only one of them), this install left out. */
fun mergeDevices(
    sessions: List<PlaybackSession>,
    present: List<PresenceDevice>,
    group: SyncGroup?,
    selfId: String?,
): List<DeviceRow> {
    val members = group?.let { (it.members + it.leader).associateBy { member -> member.id } }.orEmpty()
    val byId = linkedMapOf<String, DeviceRow>()
    present.filter { it.id != selfId }.forEach { device ->
        byId[device.id] = DeviceRow(id = device.id, name = device.label, volume = device.volume)
    }
    sessions.filter { it.id != selfId && !it.current }.forEach { session ->
        val before = byId[session.id]
        byId[session.id] = DeviceRow(
            id = session.id,
            name = session.client.ifBlank { before?.name.orEmpty() },
            song = session.track,
            playing = !session.paused,
            volume = session.volume ?: before?.volume,
            hasSession = true,
        )
    }
    return byId.values.map { row ->
        val member = members[row.id]
        row.copy(silent = member?.output == false, sounding = member?.output == true)
    }
}
