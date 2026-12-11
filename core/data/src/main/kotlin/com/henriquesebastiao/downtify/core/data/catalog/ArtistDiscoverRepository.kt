package com.henriquesebastiao.downtify.core.data.catalog

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callServer
import com.henriquesebastiao.downtify.core.model.ArtistDiscover
import com.henriquesebastiao.downtify.core.model.RemoteArtist
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.CatalogJson
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Songs and albums by an artist that aren't in the server's library, discovered
 * from the server's external search (YouTube Music). On library-only servers
 * the routes answer 409, so callers gate this with [ServerInfo.libraryOnly].
 */
@Singleton
class ArtistDiscoverRepository @Inject constructor(private val sessions: SessionStore, private val apis: ApiFactory) {

    /**
     * Searches for [artistName], picks the best matching YouTube Music channel,
     * then asks the server for that artist's top songs and full discography.
     * The discography resolve is slow for prolific artists, so it uses the
     * patient web client.
     */
    suspend fun moreFrom(artistName: String): ServerResult<ArtistDiscover> = callServer(sessions, apis) { api ->
        val artists = CatalogJson.artists(api.searchArtists(artistName))
        val chosen = pickArtist(artists, artistName)
        val top = if (chosen != null) {
            CatalogJson.topSongs(api.artistTopSongs(chosen.url))
        } else {
            emptyList()
        }
        chosen to top
    }.flatMap { (chosen, topSongs) ->
        if (chosen == null) {
            return@flatMap ServerResult.Failed(null)
        }
        callServer(sessions, apis, patient = true) { api ->
            CatalogJson.resolved(chosen.url, api.resolve(chosen.url))
        }.map { resolved ->
            ArtistDiscover(
                remoteName = chosen.name,
                coverUrl = chosen.coverUrl.takeIf { it.isNotBlank() },
                songs = topSongs.distinctBy(RemoteSong::id),
                albums = resolved.albums,
            )
        }
    }

    private fun pickArtist(artists: List<RemoteArtist>, name: String): RemoteArtist? {
        if (artists.isEmpty()) return null
        val target = foldName(name)
        return artists.firstOrNull { foldName(it.name) == target } ?: artists.first()
    }

    private fun foldName(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    private inline fun <T, R> ServerResult<T>.map(transform: (T) -> R): ServerResult<R> = when (this) {
        is ServerResult.Ok -> ServerResult.Ok(transform(value))
        ServerResult.Unreachable -> ServerResult.Unreachable
        is ServerResult.Failed -> ServerResult.Failed(status)
        ServerResult.WebSessionExpired -> ServerResult.WebSessionExpired
        ServerResult.AlreadySubscribed -> ServerResult.AlreadySubscribed
        is ServerResult.RateLimited -> ServerResult.RateLimited(retryAfterSeconds)
    }

    private inline fun <T, R> ServerResult<T>.flatMap(transform: (T) -> ServerResult<R>): ServerResult<R> =
        when (this) {
            is ServerResult.Ok -> transform(value)
            ServerResult.Unreachable -> ServerResult.Unreachable
            is ServerResult.Failed -> ServerResult.Failed(status)
            ServerResult.WebSessionExpired -> ServerResult.WebSessionExpired
            ServerResult.AlreadySubscribed -> ServerResult.AlreadySubscribed
            is ServerResult.RateLimited -> ServerResult.RateLimited(retryAfterSeconds)
        }
}
