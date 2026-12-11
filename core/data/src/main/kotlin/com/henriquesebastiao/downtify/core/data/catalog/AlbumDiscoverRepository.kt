package com.henriquesebastiao.downtify.core.data.catalog

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callServer
import com.henriquesebastiao.downtify.core.model.AlbumDiscover
import com.henriquesebastiao.downtify.core.model.LinkKind
import com.henriquesebastiao.downtify.core.model.RemoteAlbum
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.CatalogJson
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The full tracklist of an album from the server's external search, merged
 * into the album page. On library-only servers the routes answer 409, so
 * callers gate this with [ServerInfo.libraryOnly].
 */
@Singleton
class AlbumDiscoverRepository @Inject constructor(private val sessions: SessionStore, private val apis: ApiFactory) {

    /**
     * Searches for [albumTitle] (with [albumArtist] if known), picks the best
     * matching album, then resolves it for its tracks. The resolve can be slow
     * for YouTube Music, so it uses the patient web client.
     */
    suspend fun tracksFor(albumTitle: String, albumArtist: String?): ServerResult<AlbumDiscover> =
        callServer(sessions, apis) { api ->
            val query = buildString {
                append(albumTitle)
                if (!albumArtist.isNullOrBlank()) {
                    append(" ")
                    append(albumArtist)
                }
            }.trim()
            val albums = CatalogJson.albums(api.searchAlbums(query, ALBUM_LIMIT))
            pickAlbum(albums, albumTitle, albumArtist)
        }.flatMap { chosen ->
            if (chosen == null) return@flatMap ServerResult.Failed(null)
            callServer(sessions, apis, patient = true) { api ->
                CatalogJson.resolved(chosen.url, api.resolve(chosen.url))
            }.flatMap { resolved ->
                if (resolved.kind != LinkKind.Album) {
                    ServerResult.Failed(null)
                } else {
                    ServerResult.Ok(
                        AlbumDiscover(
                            remoteTitle = resolved.name,
                            remoteArtist = resolved.subtitle.takeIf { it.isNotBlank() },
                            coverUrl = resolved.coverUrl.takeIf { it.isNotBlank() },
                            year = resolved.year.takeIf { it.isNotBlank() },
                            tracks = resolved.tracks.distinctBy { it.id },
                        ),
                    )
                }
            }
        }

    private fun pickAlbum(albums: List<RemoteAlbum>, title: String, artist: String?): RemoteAlbum? {
        if (albums.isEmpty()) return null
        val targetTitle = fold(title)
        val targetArtist = artist?.let(::fold).orEmpty()
        return albums.firstOrNull {
            fold(it.title) == targetTitle && (targetArtist.isEmpty() || fold(it.artist) == targetArtist)
        } ?: albums.first()
    }

    private fun fold(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    private inline fun <T, R> ServerResult<T>.flatMap(transform: (T) -> ServerResult<R>): ServerResult<R> =
        when (this) {
            is ServerResult.Ok -> transform(value)
            ServerResult.Unreachable -> ServerResult.Unreachable
            is ServerResult.Failed -> ServerResult.Failed(status)
            ServerResult.WebSessionExpired -> ServerResult.WebSessionExpired
            ServerResult.AlreadySubscribed -> ServerResult.AlreadySubscribed
            is ServerResult.RateLimited -> ServerResult.RateLimited(retryAfterSeconds)
        }

    private companion object {
        const val ALBUM_LIMIT = 10
    }
}
