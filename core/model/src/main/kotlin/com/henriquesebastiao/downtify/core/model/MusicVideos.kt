package com.henriquesebastiao.downtify.core.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The picture's box inside a music video with black bars burnt into it (`crop` in
 * `GET /api/music-video`), measured on a frame of [videoWidth] × [videoHeight].
 */
data class VideoCrop(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val videoWidth: Int,
    val videoHeight: Int,
)

/** A library song's music video: [path] streams it (relative to the server), [crop] when it has bars. */
data class MusicVideo(val path: String, val crop: VideoCrop? = null)

/** A saved music video, as the Library's Videos tab lists it (`GET /api/music-videos`). */
data class SavedMusicVideo(
    /** The song's library path, which names the video on the server. */
    val file: String,
    /** Streams the video, relative to the server. */
    val path: String,
    /** A frame of it as a picture, relative to the server. */
    val posterPath: String,
    val title: String,
    val artist: String,
    val album: String,
    /** The song in the library, to play it or open its album. */
    val trackId: String?,
    /** Null until the server has looked at the video. */
    val durationSeconds: Double?,
    val crop: VideoCrop?,
)

/** Where to draw a video, in the box's own units, so that its picture fills the box. */
data class VideoPlacement(val left: Float, val top: Float, val width: Float, val height: Float)

object VideoFill {
    /**
     * Places a [videoWidth] × [videoHeight] video so that its picture covers a [boxWidth] ×
     * [boxHeight] box, edges cropped like a cover image: the picture is the whole frame, or the
     * [crop]'s box when black bars are burnt in, which this zooms out of view (as the web app does).
     * Null while the video's size isn't known.
     */
    fun cover(
        videoWidth: Int,
        videoHeight: Int,
        crop: VideoCrop?,
        boxWidth: Float,
        boxHeight: Float,
    ): VideoPlacement? = place(videoWidth, videoHeight, crop, boxWidth, boxHeight, ::max)

    /**
     * Places the video so that its whole picture shows inside the box, centred (to watch it): bars
     * burnt into it are still zoomed away, the box's own spare room stays empty.
     */
    fun fit(videoWidth: Int, videoHeight: Int, crop: VideoCrop?, boxWidth: Float, boxHeight: Float): VideoPlacement? =
        place(videoWidth, videoHeight, crop, boxWidth, boxHeight, ::min)

    @Suppress("LongParameterList")
    private fun place(
        videoWidth: Int,
        videoHeight: Int,
        crop: VideoCrop?,
        boxWidth: Float,
        boxHeight: Float,
        pick: (Float, Float) -> Float,
    ): VideoPlacement? {
        if (videoWidth <= 0 || videoHeight <= 0) return null
        if (boxWidth <= 0f || boxHeight <= 0f) return null
        val picture = picture(crop)
        val scale = pick(boxWidth / (videoWidth * picture.width), boxHeight / (videoHeight * picture.height))
        val width = videoWidth * scale
        val height = videoHeight * scale
        return VideoPlacement(
            left = boxWidth / 2 - (picture.left + picture.width / 2) * width,
            top = boxHeight / 2 - (picture.top + picture.height / 2) * height,
            width = width,
            height = height,
        )
    }

    /**
     * The picture's box as fractions of the frame: the crop was measured on the file, which may be
     * decoded at another size. The whole frame without a (usable) crop.
     */
    private fun picture(crop: VideoCrop?): VideoPlacement {
        val usable = crop != null && crop.videoWidth > 0 && crop.videoHeight > 0
        if (!usable || crop.width <= 0 || crop.height <= 0) return VideoPlacement(0f, 0f, 1f, 1f)
        return VideoPlacement(
            left = crop.x.toFloat() / crop.videoWidth,
            top = crop.y.toFloat() / crop.videoHeight,
            width = crop.width.toFloat() / crop.videoWidth,
            height = crop.height.toFloat() / crop.videoHeight,
        )
    }
}

/**
 * Keeps a silent music video with its song: the video follows the song's position, play state and
 * speed, and holds its last frame when the song outlasts it. A duration of 0 or less is unknown.
 */
object VideoSync {
    /** How far the video may drift from the song before it is moved back: seeking a video stutters. */
    const val TOLERANCE_MS = 500L

    /** Where the video belongs while the song is at [songMs]. */
    fun target(songMs: Long, videoDurationMs: Long): Long {
        val position = songMs.coerceAtLeast(0)
        return if (videoDurationMs > 0) position.coerceAtMost(videoDurationMs - 1) else position
    }

    fun needsSeek(songMs: Long, videoMs: Long, videoDurationMs: Long): Boolean =
        abs(target(songMs, videoDurationMs) - videoMs) > TOLERANCE_MS

    /** The video runs while the song plays and hasn't gone past the video's end. */
    fun plays(songPlaying: Boolean, songMs: Long, videoDurationMs: Long): Boolean =
        songPlaying && (videoDurationMs <= 0 || songMs < videoDurationMs)
}
