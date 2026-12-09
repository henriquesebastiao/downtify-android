package com.henriquesebastiao.downtify.core.network.live

import com.henriquesebastiao.downtify.core.model.Handover
import com.henriquesebastiao.downtify.core.model.HandoverReason
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.RemoteCommand
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncMember
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.network.NetworkJson
import com.henriquesebastiao.downtify.core.network.dto.HandoverDto
import com.henriquesebastiao.downtify.core.network.dto.PlaybackSessionDto
import com.henriquesebastiao.downtify.core.network.dto.PresenceDeviceDto
import com.henriquesebastiao.downtify.core.network.dto.QueueDto
import com.henriquesebastiao.downtify.core.network.dto.SyncGroupDto
import com.henriquesebastiao.downtify.core.network.dto.SyncMemberDto
import com.henriquesebastiao.downtify.core.network.dto.SyncOutputRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncStateDto
import com.henriquesebastiao.downtify.core.network.dto.SyncedSongDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Playback frames of `WS /api/ws`, both ways, and the DTO to model mapping the REST calls share. */
object PlaybackFrames {
    /** The most a leader says its output latency is: the server keeps it in a similar bound. */
    const val MAX_LATENCY_SECONDS = 1.0

    private val TYPES = setOf(
        "playback_transferred",
        "playback_command",
        "playback_state",
        "playback_sync",
        "presence",
        "sync_state",
        "clock_pong",
    )

    /** Whether [type] is one of the frames this decodes. */
    fun isPlayback(type: String?): Boolean = type in TYPES

    /**
     * The event [json] stands for, or null for a malformed frame. [receivedMs] is this device's clock when
     * the frame arrived (the `t3` of a `clock_pong`).
     */
    fun decode(type: String, json: JsonObject, receivedMs: Double = 0.0): PlaybackLiveEvent? = runCatching {
        when (type) {
            "playback_transferred" -> PlaybackLiveEvent.Transferred(
                sessionId = json.string("id"),
                player = json.string("player"),
                to = json.string("to"),
            )

            "playback_command" -> command(json)

            "playback_state" -> state(json)

            "playback_sync" -> PlaybackLiveEvent.Sync(
                group = json.obj("group")?.let { decode<SyncGroupDto>(it).toModel() },
                handover = json.obj("handover")?.let { decode<HandoverDto>(it).toModel() },
            )

            "presence" -> PlaybackLiveEvent.Presence(
                (json["devices"] as? JsonArray).orEmpty().map { decode<PresenceDeviceDto>(it).toModel() },
            )

            "sync_state" -> PlaybackLiveEvent.LeaderState(decode<SyncStateDto>(json).toModel())

            "clock_pong" -> PlaybackLiveEvent.ClockPong(
                t0 = json.number("t0") ?: return@runCatching null,
                t1 = json.number("t1") ?: json.number("server") ?: return@runCatching null,
                t2 = json.number("t2") ?: json.number("t1") ?: json.number("server") ?: return@runCatching null,
                t3 = receivedMs,
            )

            else -> null
        }
    }.getOrNull()

    private fun command(json: JsonObject): PlaybackLiveEvent.Command? {
        val action = remoteAction(json.string("action")) ?: return null
        return PlaybackLiveEvent.Command(
            sessionId = json.string("id"),
            player = json.string("player"),
            command = RemoteCommand(
                action = action,
                from = json.string("from"),
                positionSeconds = json.number("position"),
                queue = json.obj("queue")?.let { decode<QueueDto>(it).toModel() },
                level = json.number("level")?.toFloat(),
            ),
        )
    }

    private fun state(json: JsonObject): PlaybackLiveEvent? {
        val session = json.obj("session")
        if (session != null) return PlaybackLiveEvent.SessionUpdated(decode<PlaybackSessionDto>(session).toModel())
        val stopped = (json["stopped"] as? JsonPrimitive)?.let { runCatching { it.boolean }.getOrNull() } == true
        return if (stopped) PlaybackLiveEvent.SessionStopped(json.string("id")) else null
    }

    // ---- Frames this app sends ----

    /** `presence`: [autoSync] is the _Sync automatically_ switch, [volume] this player's own (0..1). */
    fun presence(autoSync: Boolean, volume: Float?): String = buildJsonObject {
        put("type", "presence")
        put("auto_sync", autoSync)
        if (volume != null) put("volume", Math.round(volume.coerceIn(0f, 1f) * 100) / 100.0)
    }.toString()

    /** `clock_ping`: [t0Ms] is this device's monotonic clock. */
    fun clockPing(t0Ms: Double): String = buildJsonObject {
        put("type", "clock_ping")
        put("t0", t0Ms)
    }.toString()

    /** `sync_state`, from the leader; the latency is capped, `out` only goes out when it is true. */
    fun syncState(state: SyncState): String = buildJsonObject {
        put("type", "sync_state")
        put("group", state.group)
        put("track", NetworkJson.encodeToJsonElement(SyncedSongDto.serializer(), state.track.toDto()))
        state.index?.let { put("index", it) }
        put("position", state.positionSeconds)
        put("at", state.atMs)
        put("playing", state.playing)
        put("latency", state.latencySeconds.coerceIn(0.0, MAX_LATENCY_SECONDS))
        if (state.out) put("out", true)
    }.toString()

    // ---- DTO <-> model ----

    fun remoteAction(wire: String): RemoteAction? = RemoteAction.entries.firstOrNull { it.wireName == wire }

    fun handoverReason(wire: String): HandoverReason = when (wire) {
        "leave" -> HandoverReason.Leave
        "take" -> HandoverReason.Take
        "claim" -> HandoverReason.Claim
        "output" -> HandoverReason.Output
        else -> HandoverReason.Gone
    }

    /** The group a REST answer carries: null for JSON `null` (no group) or anything but an object. */
    fun group(body: Any?): SyncGroup? =
        (body as? JsonObject)?.let { runCatching { decode<SyncGroupDto>(it).toModel() }.getOrNull() }

    /** `POST /api/playback/sync/output`: the members that sound, or every one for null. */
    fun outputRequest(ids: List<String>?): SyncOutputRequest =
        if (ids == null) SyncOutputRequest.All else SyncOutputRequest(JsonArray(ids.map(::JsonPrimitive)))

    private inline fun <reified T> decode(element: JsonElement): T = NetworkJson.decodeFromJsonElement<T>(element)

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
}

/** The word the server uses for this action in `playback_command` and `POST /api/playback/command`. */
val RemoteAction.wireName: String
    get() = name.lowercase()

fun SyncedSongDto.toModel() = SyncedSong(
    trackId = trackId,
    file = file,
    title = title.orEmpty(),
    artist = artist.orEmpty(),
    album = album.orEmpty(),
    durationSeconds = duration ?: 0.0,
)

fun SyncedSong.toDto() = SyncedSongDto(
    trackId = trackId,
    file = file,
    title = title.ifEmpty { null },
    artist = artist.ifEmpty { null },
    album = album.ifEmpty { null },
    duration = durationSeconds.takeIf { it > 0.0 },
)

fun QueueDto.toModel() = QueueRef(items.map { it.toModel() }, index)

fun QueueRef.toDto() = QueueDto(items.map { it.toDto() }, index)

fun PlaybackSessionDto.toModel() = PlaybackSession(
    id = id,
    player = player,
    client = client,
    track = track.toModel(),
    paused = paused,
    positionSeconds = position,
    volume = volume,
    queue = queue?.toModel(),
    current = current,
)

fun PresenceDeviceDto.toModel() = PresenceDevice(id, player, autoSync, label, volume)

fun SyncMemberDto.toModel() = SyncMember(id, player, output)

fun SyncGroupDto.toModel() = SyncGroup(id, leader.toModel(), members.map { it.toModel() })

fun SyncStateDto.toModel() = SyncState(
    group = group,
    track = track.toModel(),
    index = index,
    positionSeconds = position,
    atMs = at,
    playing = playing,
    latencySeconds = latency,
    out = out,
)

fun HandoverDto.toModel() = Handover(
    from = from,
    reason = PlaybackFrames.handoverReason(reason),
    queue = queue?.toModel(),
    state = state?.toModel(),
)
