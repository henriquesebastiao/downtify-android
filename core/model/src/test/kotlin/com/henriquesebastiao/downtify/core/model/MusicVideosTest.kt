package com.henriquesebastiao.downtify.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicVideosTest {
    private fun assertPlacement(expected: VideoPlacement, actual: VideoPlacement?) {
        checkNotNull(actual)
        assertEquals(expected.left, actual.left, DELTA)
        assertEquals(expected.top, actual.top, DELTA)
        assertEquals(expected.width, actual.width, DELTA)
        assertEquals(expected.height, actual.height, DELTA)
    }

    @Test
    fun `a widescreen video fills a phone's height, its sides cut evenly`() {
        // 1920 × 1080 in a 1080 × 2400 box: as tall as the box, centred.
        val placed = VideoFill.cover(1920, 1080, null, 1080f, 2400f)
        val width = 1920f * 2400f / 1080f
        assertPlacement(VideoPlacement((1080f - width) / 2, 0f, width, 2400f), placed)
    }

    @Test
    fun `burnt-in bars are zoomed out of view`() {
        // A 4:3 picture (480 × 360 at x 80) inside a 640 × 360 frame, in a box of that 4:3 shape.
        val crop = VideoCrop(x = 80, y = 0, width = 480, height = 360, videoWidth = 640, videoHeight = 360)
        val placed = VideoFill.cover(640, 360, crop, 480f, 360f)
        // At scale 1 the picture is exactly the box: the bars sit outside it.
        assertPlacement(VideoPlacement(-80f, 0f, 640f, 360f), placed)
    }

    @Test
    fun `the crop follows the video when it is decoded at another size`() {
        val crop = VideoCrop(x = 80, y = 0, width = 480, height = 360, videoWidth = 640, videoHeight = 360)
        val placed = VideoFill.cover(1280, 720, crop, 480f, 360f)
        assertPlacement(VideoPlacement(-80f, 0f, 640f, 360f), placed)
    }

    @Test
    fun `to watch it, the whole picture shows, bars still zoomed away`() {
        val crop = VideoCrop(x = 80, y = 0, width = 480, height = 360, videoWidth = 640, videoHeight = 360)
        // A 4:3 picture on a 1080 × 2400 phone: as wide as the screen, centred in its height.
        val placed = VideoFill.fit(640, 360, crop, 1080f, 2400f)
        val scale = 1080f / 480f
        assertPlacement(VideoPlacement(-80f * scale, (2400f - 360f * scale) / 2, 640f * scale, 360f * scale), placed)
    }

    @Test
    fun `an unknown size places nothing`() {
        assertNull(VideoFill.cover(0, 0, null, 100f, 100f))
        assertNull(VideoFill.cover(640, 360, null, 0f, 100f))
    }

    @Test
    fun `the video follows the song and holds its last frame after its end`() {
        assertEquals(12_000L, VideoSync.target(12_000, 200_000))
        assertEquals(199_999L, VideoSync.target(230_000, 200_000))
        assertEquals(5_000L, VideoSync.target(5_000, 0)) // Its length isn't known yet.
        assertFalse(VideoSync.plays(songPlaying = true, songMs = 230_000, videoDurationMs = 200_000))
        assertTrue(VideoSync.plays(songPlaying = true, songMs = 10_000, videoDurationMs = 200_000))
        assertFalse(VideoSync.plays(songPlaying = false, songMs = 10_000, videoDurationMs = 200_000))
    }

    @Test
    fun `a small drift is left alone, a seek is followed`() {
        assertFalse(VideoSync.needsSeek(songMs = 10_000, videoMs = 10_300, videoDurationMs = 200_000))
        assertTrue(VideoSync.needsSeek(songMs = 60_000, videoMs = 10_300, videoDurationMs = 200_000))
        // Past the video's end, it waits on its last frame rather than seeking again and again.
        assertFalse(VideoSync.needsSeek(songMs = 230_000, videoMs = 199_900, videoDurationMs = 200_000))
    }

    private companion object {
        const val DELTA = 0.5f
    }
}
