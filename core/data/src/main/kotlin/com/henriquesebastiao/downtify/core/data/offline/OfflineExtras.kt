package com.henriquesebastiao.downtify.core.data.offline

import android.util.Log
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.ServerUrls
import com.henriquesebastiao.downtify.core.network.di.StreamingClient
import com.henriquesebastiao.downtify.core.network.dto.LyricsDto
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException

/**
 * The extras a song has on the server besides its audio - its lyrics and its
 * cover - pinned to the phone with the offline copy, so the lyrics sheet and
 * every album or artist picture keep working without the server.
 */
@Singleton
class OfflineExtras @Inject constructor(
    private val library: LibraryRepository,
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    private val artwork: OfflineArtwork,
    @StreamingClient private val client: OkHttpClient,
) {
    /** Bumped when a pinned cover is added or dropped, so the UI loads covers again. */
    val changes: StateFlow<Long> = artwork.changes

    /** Whether [trackId]'s extras were fetched (possibly to find there are none). */
    fun pinned(trackId: String): Boolean = artwork.pinned(trackId)

    /** The cover pinned under [key] (a track id, `album:<id>` or `artist:<id>`). */
    fun cover(key: String): String? = artwork.cover(key)

    /** Forgets [trackId]'s extras. */
    fun delete(trackId: String) = artwork.delete(trackId)

    /** Drops the extras of every track no longer kept offline. */
    fun sweep(tracks: Collection<Track>) {
        val keys = tracks.flatMapTo(mutableSetOf()) { track ->
            listOfNotNull(track.id, albumKey(track), artistKey(track))
        }
        artwork.sweep(keys)
    }

    /** Fetches and pins [track]'s lyrics and cover; false when the server couldn't answer. */
    @Suppress("TooGenericExceptionCaught") // Best effort: the audio is kept and the extras retried next run.
    suspend fun pin(track: Track): Boolean {
        val session = sessions.current ?: return false
        return try {
            val lyrics = lyrics(session.baseUrl, track.id)
            val cover = coverOf(track, session.baseUrl)
            artwork.store(track.id, lyrics.synced, lyrics.plain, cover)
            // A single copy of the album's and the artist's picture, whichever track carried it.
            albumKey(track)?.let { artwork.storeCover(it, cover) }
            artistKey(track)?.let { artwork.storeCover(it, cover) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not pin the lyrics and cover of ${track.id}", e)
            false
        }
    }

    private suspend fun lyrics(baseUrl: String, trackId: String): LyricsDto = try {
        apis.create(baseUrl).lyrics(trackId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        if (e.code() == HTTP_NOT_FOUND) LyricsDto() else throw e
    }

    /** [track]'s album art: the copy already pinned for its album, else its cover track's. */
    private suspend fun coverOf(track: Track, baseUrl: String): ByteArray? {
        albumKey(track)?.let { artwork.coverBytes(it) }?.let { return it }
        val coverTrackId = coverTrackId(track) ?: return null
        return withContext(Dispatchers.IO) { downloadCover(baseUrl, coverTrackId) }
    }

    /** The track whose cover stands for [track]'s album: itself, else the album's cover track. */
    private fun coverTrackId(track: Track): String? {
        if (track.hasCover) return track.id
        return library.library.value?.albumsById?.get(track.albumId)?.coverTrackId
    }

    private fun downloadCover(baseUrl: String, trackId: String): ByteArray? {
        val url = ServerUrls.cover(baseUrl, trackId, ServerUrls.COVER_LARGE)
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.code == HTTP_NOT_FOUND) return null
            if (!response.isSuccessful) throw IOException("Cover of $trackId: HTTP ${response.code}")
            if (response.body.contentType()?.type != "image") return null
            val bytes = response.body.bytes()
            return bytes.takeIf { it.isNotEmpty() && it.size <= MAX_COVER_BYTES }
        }
    }

    private fun albumKey(track: Track): String? = track.albumId.takeIf { it.isNotBlank() }?.let { "album:$it" }

    private fun artistKey(track: Track): String? = track.artistId.takeIf { it.isNotBlank() }?.let { "artist:$it" }

    private companion object {
        const val TAG = "Offline"
        const val HTTP_NOT_FOUND = 404
        const val MAX_COVER_BYTES = 8 * 1024 * 1024
    }
}
