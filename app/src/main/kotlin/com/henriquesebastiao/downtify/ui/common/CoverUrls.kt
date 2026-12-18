package com.henriquesebastiao.downtify.ui.common

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.ServerUrls

/**
 * Builds cover URLs: a cover pinned with an offline download first, the paired
 * server otherwise. Previews get one that returns null (placeholders).
 */
@Stable
class CoverUrls(private val baseUrl: String?, private val pinned: (String) -> String? = { null }) {
    /** `/api/v1/tracks/{id}/cover?size=` — 150 or 300 in lists, 600 or full (null) in Now Playing. */
    fun track(trackId: String?, size: Int? = ServerUrls.COVER_MEDIUM): String? {
        if (trackId == null) return null
        pinned(trackId)?.let { return it }
        return baseUrl?.let { ServerUrls.cover(it, trackId, size) }
    }

    /** A library track's picture: pinned with its offline copy first, else its server cover. */
    fun track(track: Track, size: Int? = ServerUrls.COVER_MEDIUM): String? {
        pinned(track.id)?.let { return it }
        return if (track.hasCover) this.track(track.id, size) else null
    }

    /** An album's picture: pinned with any of its offline tracks, else [coverTrackId]'s. */
    fun album(albumId: String?, coverTrackId: String?, size: Int? = ServerUrls.COVER_MEDIUM): String? {
        albumId?.let { pinned("album:$it") }?.let { return it }
        return track(coverTrackId, size)
    }

    /** An artist's picture: pinned with any of their offline tracks, else [coverTrackId]'s. */
    fun artist(artistId: String?, coverTrackId: String?, size: Int? = ServerUrls.COVER_MEDIUM): String? {
        artistId?.let { pinned("artist:$it") }?.let { return it }
        return track(coverTrackId, size)
    }

    /** A playlist's own cover when the server has one, else [fallbackTrackId]'s. */
    fun playlist(playlist: Playlist, fallbackTrackId: String?, size: Int = ServerUrls.COVER_MEDIUM): String? = when {
        baseUrl == null || playlist.cover.isBlank() -> track(fallbackTrackId, size)
        else -> ServerUrls.playlistCover(baseUrl, playlist.cover)
    }

    companion object {
        val None = CoverUrls(null)
    }
}

val LocalCoverUrls = staticCompositionLocalOf { CoverUrls.None }
