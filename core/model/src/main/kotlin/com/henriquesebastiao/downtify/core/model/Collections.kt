package com.henriquesebastiao.downtify.core.model

/** Tracks grouped by `album_id`: album artist + album title, case-insensitive. */
data class Album(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val year: String,
    val tracks: List<Track>,
    /** Unix seconds: when the newest of its tracks was added. */
    val added: Long,
) {
    val trackCount: Int get() = tracks.size
    val duration: Double get() = tracks.sumOf { it.duration }

    /** A track whose cover stands for the album, or null when none has one. */
    val coverTrackId: String? get() = tracks.firstOrNull { it.hasCover }?.id
}

/** Tracks grouped by `artist_id`: the album artist. */
data class Artist(val id: String, val name: String, val albums: List<Album>, val tracks: List<Track>) {
    val coverTrackId: String? get() = albums.firstNotNullOfOrNull { it.coverTrackId }
        ?: tracks.firstOrNull { it.hasCover }?.id
}

/** A playlist the server lists, with its tracks in playlist order. */
data class Playlist(
    val name: String,
    val liked: Boolean,
    /** Server path for `GET /playlist-cover?file=`, or blank. */
    val cover: String,
    val trackIds: List<String>,
    val favorite: Boolean = false,
    val displayName: String = "",
    val favoriteSupported: Boolean = false,
    /**
     * A playlist made in the library's own list. Only these can be edited by track ID: the write
     * routes refuse an imported playlist with `403`.
     */
    val manual: Boolean = false,
    /** The caller owns it (only then may it be renamed). An admin owns everything. */
    val mine: Boolean = true,
    /** The owner's username; blank on servers without accounts. */
    val owner: String = "",
    val visibility: PlaylistVisibility = PlaylistVisibility.Private,
    /** Someone else's public playlist the caller follows: it stays in their lists. */
    val followed: Boolean = false,
    /** Shared with the caller by name. */
    val sharedWithMe: Boolean = false,
    /** Shared with the caller and not opened yet (`POST /api/v1/playlists/seen` clears it). */
    val isNew: Boolean = false,
    /** How many songs the owner hid from this imported playlist of theirs. */
    val hiddenCount: Int = 0,
) {
    val title: String get() = displayName.ifBlank { name }

    /** Which of the library's playlist sections it belongs in. */
    val section: PlaylistSection
        get() = when {
            mine -> PlaylistSection.Mine
            sharedWithMe -> PlaylistSection.SharedWithMe
            else -> PlaylistSection.Public
        }

    /** Someone else's public playlist, not shared with the caller by name: one they may follow. */
    val canFollow: Boolean get() = !mine && !sharedWithMe && visibility == PlaylistVisibility.Public

    /**
     * Songs can be hidden from it: an imported playlist of the caller's (its watch or link would
     * bring them back otherwise). Not a Library playlist (remove the song instead), nor the likes.
     */
    val canHideSongs: Boolean get() = mine && !manual && !liked
}

/** Who sees a playlist besides its owner (and admins). */
enum class PlaylistVisibility(val wireName: String) {
    Private("private"),
    Shared("shared"),
    Public("public"),
    ;

    companion object {
        fun of(wire: String?): PlaylistVisibility = entries.firstOrNull { it.wireName == wire } ?: Private
    }
}

/** The library's playlist sections: the user's own, then other people's, kept apart as the web app does. */
enum class PlaylistSection { Mine, SharedWithMe, Public }

/** A song the owner hid from an imported playlist (`GET /api/v1/playlists/hidden`). */
data class HiddenPlaylistSong(
    /** What `show` takes to put it back. */
    val key: String,
    val label: String,
    /** Blank once the file is gone from the library. */
    val trackId: String,
)
