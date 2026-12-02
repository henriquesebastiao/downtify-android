package com.henriquesebastiao.downtify.core.player

import com.henriquesebastiao.downtify.core.network.dto.RadioStatusDto

/** Uses the media clock so a stall cannot advance the artwork ahead of the audio. */
internal class RadioTrackTimeline {
    private data class TrackKey(val id: String?, val title: String?, val artist: String?, val start: Long?)
    private data class Cue(val position: Long, val track: RadioStatusDto)
    private val pending = ArrayDeque<Cue>()
    private var last: TrackKey? = null

    fun offer(track: RadioStatusDto, position: Long, waitMs: Long) {
        val key = TrackKey(track.trackId, track.title, track.artist, track.trackStartedAt)
        if (key == last) return
        last = key
        if (waitMs <= 0L) pending.clear()
        pending.addLast(Cue(position + waitMs.coerceIn(0, MAX_WAIT_MS), track))
    }

    fun advance(position: Long): RadioStatusDto? {
        var audible: RadioStatusDto? = null
        while (pending.firstOrNull()?.let { position >= it.position } == true) {
            audible = pending.removeFirst().track
        }
        return audible
    }

    fun checkAgain(position: Long): Long =
        pending.firstOrNull()?.let { (it.position - position).coerceIn(250, 1_000) } ?: 8_000

    private companion object {
        const val MAX_WAIT_MS = 60_000L
    }
}
