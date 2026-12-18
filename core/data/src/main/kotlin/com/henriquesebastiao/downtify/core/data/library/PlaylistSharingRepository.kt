package com.henriquesebastiao.downtify.core.data.library

import android.util.Log
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.model.HiddenPlaylistSong
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.PlaylistSharingApi
import com.henriquesebastiao.downtify.core.network.dto.HiddenSongsEditDto
import com.henriquesebastiao.downtify.core.network.dto.PlaylistNameDto
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * Other people's playlists (follow a public one, mark a shared one seen) and the songs hidden from
 * the user's own imported playlists. Each change refetches the playlists, so the library shows it
 * at once; other devices hear of it through `playlists_changed`.
 */
@Singleton
class PlaylistSharingRepository @Inject constructor(
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    private val library: LibraryRepository,
) {
    suspend fun setFollowed(name: String, followed: Boolean): ServerResult<Unit> = change {
        if (followed) it.follow(PlaylistNameDto(name)) else it.unfollow(name)
    }

    /** Clears the "New" marker of a playlist shared with the user, once they open it. */
    suspend fun markSeen(name: String): ServerResult<Unit> = change { it.markSeen(PlaylistNameDto(name)) }

    suspend fun hiddenSongs(name: String): ServerResult<List<HiddenPlaylistSong>> =
        call { it.hiddenSongs(name).toModel() }

    /** Hides [trackIds] from the imported playlist [name]; answers the keys that show them again (undo). */
    suspend fun hide(name: String, trackIds: List<String>): ServerResult<List<String>> =
        change { it.editHidden(HiddenSongsEditDto(name, hide = trackIds)).keys }

    suspend fun show(name: String, keys: List<String>): ServerResult<Unit> =
        change { it.editHidden(HiddenSongsEditDto(name, show = keys)) }

    private suspend fun <T> change(block: suspend (PlaylistSharingApi) -> T): ServerResult<T> {
        val result = call(block)
        if (result is ServerResult.Ok) library.refreshPlaylists()
        return result
    }

    private suspend fun <T> call(block: suspend (PlaylistSharingApi) -> T): ServerResult<T> =
        withContext(Dispatchers.IO) {
            val session = sessions.current ?: return@withContext ServerResult.Unreachable
            try {
                ServerResult.Ok(block(apis.createPlaylistSharing(session.baseUrl)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                Log.w(TAG, "Playlist request refused: ${e.code()}")
                ServerResult.Failed(e.code())
            } catch (e: SerializationException) {
                Log.w(TAG, "Unexpected answer", e)
                ServerResult.Failed(null)
            } catch (e: IOException) {
                Log.d(TAG, "Server unreachable", e)
                ServerResult.Unreachable
            }
        }

    private companion object {
        const val TAG = "PlaylistSharing"
    }
}
