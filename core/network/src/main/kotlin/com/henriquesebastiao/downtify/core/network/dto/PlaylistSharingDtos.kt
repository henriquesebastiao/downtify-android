package com.henriquesebastiao.downtify.core.network.dto

import com.henriquesebastiao.downtify.core.model.HiddenPlaylistSong
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PlaylistNameDto(val name: String)

/** `GET /api/v1/playlists/hidden`. */
@Serializable
data class HiddenSongsDto(val name: String = "", val songs: List<HiddenSongDto> = emptyList()) {
    fun toModel() = songs.filter { it.key.isNotBlank() }.map { it.toModel() }
}

@Serializable
data class HiddenSongDto(
    val key: String = "",
    val label: String = "",
    @SerialName("track_id") val trackId: String = "",
) {
    fun toModel() = HiddenPlaylistSong(key, label, trackId)
}

/** `POST /api/v1/playlists/hidden`: track ids to hide, keys to show again. */
@Serializable
data class HiddenSongsEditDto(
    val name: String,
    val hide: List<String> = emptyList(),
    val show: List<String> = emptyList(),
)

/** What a hide answers; [keys] are what to send as `show` to undo it. */
@Serializable
data class HiddenSongsResultDto(val name: String = "", val keys: List<String> = emptyList(), val count: Int = 0)
