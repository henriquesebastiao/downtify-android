package com.henriquesebastiao.downtify.core.network.dto

import com.henriquesebastiao.downtify.core.model.MusicVideo
import com.henriquesebastiao.downtify.core.model.SavedMusicVideo
import com.henriquesebastiao.downtify.core.model.VideoCrop
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `crop` of a music video: the picture's box when black bars are burnt into the video. */
@Serializable
data class VideoCropDto(
    val x: Int = 0,
    val y: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    @SerialName("video_width") val videoWidth: Int = 0,
    @SerialName("video_height") val videoHeight: Int = 0,
) {
    fun toModel() = VideoCrop(x, y, width, height, videoWidth, videoHeight)
}

/** `GET /api/music-video?file=`: a library song's music video (404 when it has none). */
@Serializable
data class MusicVideoDto(val url: String = "", val crop: VideoCropDto? = null) {
    fun toModel(): MusicVideo? = url.takeIf { it.isNotBlank() }?.let { MusicVideo(it, crop?.toModel()) }
}

/** `GET /api/music-videos`. */
@Serializable
data class MusicVideosDto(val videos: List<SavedMusicVideoDto> = emptyList())

@Serializable
data class SavedMusicVideoDto(
    val file: String = "",
    val url: String = "",
    val poster: String = "",
    val crop: VideoCropDto? = null,
    val duration: Double? = null,
    val song: VideoSongDto? = null,
) {
    /** [trackIdOf] finds the library song by its path: the row carries none of the app's ids. */
    fun toModel(trackIdOf: (String) -> String?): SavedMusicVideo? {
        if (file.isBlank() || url.isBlank()) return null
        return SavedMusicVideo(
            file = file,
            path = url,
            posterPath = poster,
            title = song?.title.orEmpty().ifBlank { file.substringAfterLast('/').substringBeforeLast('.') },
            artist = song?.artist.orEmpty(),
            album = song?.album.orEmpty(),
            trackId = trackIdOf(file),
            durationSeconds = duration,
            crop = crop?.toModel(),
        )
    }
}

/** The song a saved video belongs to, as `GET /tracks` lists it: read leniently. */
@Serializable
data class VideoSongDto(val title: String = "", val artist: String = "", val album: String = "")
