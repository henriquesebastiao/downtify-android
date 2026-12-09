package com.henriquesebastiao.downtify.core.data.activity

import android.util.Log
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.dto.ActivityTrackDto
import com.henriquesebastiao.downtify.core.network.dto.PlaybackActivityRequest
import com.henriquesebastiao.downtify.core.network.live.toDto
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.HttpException

/** What the player is doing, as `POST /api/activity/playback` names it. */
enum class PlaybackActivityState(val wireName: String) {
    Playing("playing"),
    Paused("paused"),
    Stopped("stopped"),
}

/** The song [PlaybackActivityReporter] reports; null fields are left out. */
data class ActivityTrack(
    /** A library song's id; null for a podcast episode, which is named by [file]. */
    val trackId: String?,
    val file: String? = null,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationSeconds: Int?,
)

/**
 * Tells the server what this phone is playing, for the admins' Activity page
 * (server 3.2+). Best effort and online only, as the contract asks: a failed
 * report is dropped, never queued — unlike listens.
 */
@Singleton
class PlaybackActivityReporter @Inject constructor(
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    private val settings: SettingsRepository,
) {
    /**
     * [queue] only when the queue or the song changed (the server keeps the last one, heartbeats leave
     * it out); [volume] is this player's own, 0..1, sent with every report (the saved one when null).
     */
    suspend fun report(
        state: PlaybackActivityState,
        track: ActivityTrack?,
        positionSeconds: Double,
        queue: QueueRef? = null,
        volume: Float? = null,
    ) {
        val session = sessions.current ?: return
        val request = PlaybackActivityRequest(
            player = settings.clientId(),
            state = state.wireName,
            track = if (state == PlaybackActivityState.Stopped || track == null) {
                ActivityTrackDto()
            } else {
                ActivityTrackDto(
                    trackId = track.trackId,
                    file = track.file,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    duration = track.durationSeconds,
                )
            },
            position = positionSeconds.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
            queue = queue?.let(::cappedQueue)?.toDto(),
            volume = (volume ?: settings.playerVolume.value).coerceIn(0f, 1f),
        )
        try {
            val response = apis.create(session.baseUrl).reportPlayback(request)
            // 404: a server before 3.2 has no Activity page. Nothing to do about it.
            if (!response.isSuccessful && response.code() != HTTP_NOT_FOUND) {
                Log.d(TAG, "Activity report refused: ${response.code()}")
            }
        } catch (e: IOException) {
            Log.d(TAG, "Activity report not sent", e)
        } catch (e: HttpException) {
            Log.d(TAG, "Activity report refused", e)
        }
    }

    private companion object {
        const val MAX_QUEUE = 500

        /** The server keeps 500 songs around the playing one: send no more than that. */
        fun cappedQueue(queue: QueueRef): QueueRef {
            if (queue.items.size <= MAX_QUEUE) return queue
            val start = (queue.index - MAX_QUEUE / 2).coerceIn(0, queue.items.size - MAX_QUEUE)
            return QueueRef(queue.items.subList(start, start + MAX_QUEUE), queue.index - start)
        }

        const val TAG = "PlaybackActivity"
        const val HTTP_NOT_FOUND = 404
    }
}
