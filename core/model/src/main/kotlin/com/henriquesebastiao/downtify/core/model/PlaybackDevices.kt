package com.henriquesebastiao.downtify.core.model

/**
 * A song as the playback endpoints and frames carry it. [trackId] and [file] are both filled in when the
 * library knows the song; an app loads a queue by [trackId] and ignores what it doesn't have.
 */
data class SyncedSong(
    val trackId: String?,
    val file: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationSeconds: Double,
)

/** A player's queue (500 songs at most on the server) and which one plays. */
data class QueueRef(val items: List<SyncedSong>, val index: Int)

/** One of the account's players, from `GET /api/playback/sessions` or a `playback_state` frame. */
data class PlaybackSession(
    /** `<device id>:<player id>`. */
    val id: String,
    /** The player id the device reports itself as (this install's `clientId`). */
    val player: String,
    /** The device's name (`Pixel 8`, `Web (Firefox on Linux)`). */
    val client: String,
    val track: SyncedSong,
    val paused: Boolean,
    /** Where the song should be now, extrapolated by the server. */
    val positionSeconds: Double,
    /** 0..1, null for a player that never said. */
    val volume: Float?,
    /** Null for a `playback_state` frame (it carries none) and for a player that sent none. */
    val queue: QueueRef?,
    /** This install's own entry: leave it out of the list. */
    val current: Boolean,
)

/** A connected device, from the `presence` frame; it may play nothing. */
data class PresenceDevice(
    val id: String,
    val player: String,
    val autoSync: Boolean,
    /** The name to show; may be empty. */
    val label: String,
    val volume: Float?,
)

enum class RemoteAction { Play, Pause, Next, Previous, Seek, Load, Volume }

/** A `playback_command` frame: [from] is the sender's device name. */
data class RemoteCommand(
    val action: RemoteAction,
    val from: String,
    val positionSeconds: Double?,
    val queue: QueueRef?,
    val level: Float?,
)

/** A member of a synchronized group; [output] false means it follows without sounding. */
data class SyncMember(val id: String, val player: String, val output: Boolean = true)

data class SyncGroup(val id: String, val leader: SyncMember, val members: List<SyncMember>)

/**
 * The leader's `sync_state`. [atMs] is the server clock in ms; [out] true means [atMs] is the instant the
 * sound of [positionSeconds] leaves the leader's speaker, so followers don't subtract its latency again.
 */
data class SyncState(
    val group: String,
    val track: SyncedSong,
    val index: Int?,
    val positionSeconds: Double,
    val atMs: Double,
    val playing: Boolean,
    val latencySeconds: Double,
    val out: Boolean,
)

enum class HandoverReason { Gone, Leave, Take, Claim, Output }

/** Who led before, why the lead moved, and what to carry on with. */
data class Handover(val from: String, val reason: HandoverReason, val queue: QueueRef?, val state: SyncState?)

/** What the playback frames of `WS /api/ws` mean, once decoded. */
sealed interface PlaybackLiveEvent {
    /** `playback_transferred`: another device took over [sessionId]; pause if [player] is this install. */
    data class Transferred(val sessionId: String, val player: String, val to: String) : PlaybackLiveEvent

    data class Command(val sessionId: String, val player: String, val command: RemoteCommand) : PlaybackLiveEvent

    data class SessionUpdated(val session: PlaybackSession) : PlaybackLiveEvent

    data class SessionStopped(val sessionId: String) : PlaybackLiveEvent

    data class Presence(val devices: List<PresenceDevice>) : PlaybackLiveEvent

    /** `playback_sync`: [group] is null when there is none; [handover] only when the leader changed. */
    data class Sync(val group: SyncGroup?, val handover: Handover?) : PlaybackLiveEvent

    data class LeaderState(val state: SyncState) : PlaybackLiveEvent

    /** `clock_pong`: t0 echoed, t1/t2 server stamps, t3 this device's clock on arrival (all ms). */
    data class ClockPong(val t0: Double, val t1: Double, val t2: Double, val t3: Double) : PlaybackLiveEvent
}

/** A monotonic clock in milliseconds, for the NTP-style exchange with the server. */
interface MonotonicClock {
    fun nowMs(): Double
}

/** This device's part in a synchronized group. */
enum class SyncRole { None, Leader, Follower }

/** What `POST /api/playback/sync/lead` answered. */
enum class LeadResult { Granted, Refused, Failed }
