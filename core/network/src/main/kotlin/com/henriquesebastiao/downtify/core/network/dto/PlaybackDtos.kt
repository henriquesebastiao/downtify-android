package com.henriquesebastiao.downtify.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** A song of a session, a queue or a `sync_state`: the playback report's `track` shape. */
@Serializable
data class SyncedSongDto(
    @SerialName("track_id") val trackId: String? = null,
    val file: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val duration: Double? = null,
)

@Serializable
data class QueueDto(val items: List<SyncedSongDto> = emptyList(), val index: Int = 0)

/** An item of `GET /api/playback/sessions`, or the `session` of a `playback_state` frame. */
@Serializable
data class PlaybackSessionDto(
    val id: String = "",
    val player: String = "",
    val client: String = "",
    val track: SyncedSongDto = SyncedSongDto(),
    val paused: Boolean = false,
    val position: Double = 0.0,
    val volume: Float? = null,
    val queue: QueueDto? = null,
    val current: Boolean = false,
)

/** An entry of the `presence` frame's `devices`. */
@Serializable
data class PresenceDeviceDto(
    val id: String = "",
    val player: String = "",
    @SerialName("auto_sync") val autoSync: Boolean = true,
    val label: String = "",
    val volume: Float? = null,
)

/** A group member; `output` is absent on older servers (it sounds). */
@Serializable
data class SyncMemberDto(val id: String = "", val player: String = "", val output: Boolean = true)

@Serializable
data class SyncGroupDto(
    val id: String = "",
    val leader: SyncMemberDto = SyncMemberDto(),
    val members: List<SyncMemberDto> = emptyList(),
)

/** `sync_state` as the leader sends it and the server relays it (also in a handover). */
@Serializable
data class SyncStateDto(
    val group: String = "",
    val track: SyncedSongDto = SyncedSongDto(),
    val index: Int? = null,
    val position: Double = 0.0,
    val at: Double = 0.0,
    val playing: Boolean = false,
    val latency: Double = 0.0,
    val out: Boolean = false,
)

@Serializable
data class HandoverDto(
    val from: String = "",
    val reason: String = "",
    val queue: QueueDto? = null,
    val state: SyncStateDto? = null,
)

/** `POST /api/playback/transfer`. */
@Serializable
data class TransferRequest(val id: String)

/** `POST /api/playback/command`; only the fields the [action] needs are sent. */
@Serializable
data class CommandRequest(
    val id: String,
    val action: String,
    val position: Double? = null,
    val queue: QueueDto? = null,
    val level: Float? = null,
)

/** `POST /api/playback/sync`. */
@Serializable
data class SyncStartRequest(val leader: String, val members: List<String>)

/** `POST /api/playback/sync/leave`. */
@Serializable
data class SyncLeaveRequest(val id: String)

/** `POST /api/playback/sync/lead`; [take] and [claim] are left out (false) for a plain lead request. */
@Serializable
data class SyncLeadRequest(val id: String, val take: Boolean? = null, val claim: Boolean? = null)

/** `POST /api/playback/sync/output`: [ids] is a JSON array of member ids, or the string `"all"`. */
@Serializable
data class SyncOutputRequest(val ids: JsonElement) {
    companion object {
        val All = SyncOutputRequest(JsonPrimitive("all"))
    }
}
