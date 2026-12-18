package com.henriquesebastiao.downtify.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastMediaTest {
    private val base = "http://192.168.1.5:8000"

    @Test
    fun `a song streams as AAC and its cover at 600`() {
        assertEquals(
            SignTarget("/api/v1/tracks/t1/stream", mapOf("format" to "aac", "bitrate" to "256")),
            CastMedia.stream("t1"),
        )
        assertEquals(SignTarget("/api/v1/tracks/t1/cover", mapOf("size" to "600")), CastMedia.cover("t1"))
    }

    @Test
    fun `an episode is signed by its decoded path`() {
        val target = CastMedia.file(base, "$base/downloads/My%20Show/Ep%201.mp3")
        assertEquals(SignTarget("/downloads/My Show/Ep 1.mp3"), target)
    }

    @Test
    fun `only the server's signable paths`() {
        assertNull(CastMedia.file(base, "https://cdn.example.com/downloads/a.mp3"))
        assertNull(CastMedia.file(base, "$base/api/stream/file?video_id=abc"))
        assertNull(CastMedia.file(base, "$base/downloads/../secret"))
    }

    @Test
    fun `the receiver's address encodes the signed path again`() {
        val signed = "/downloads/My Show/Ep 1.mp3?exp=10&kid=d1&sig=abc"
        assertEquals(
            "$base/downloads/My%20Show/Ep%201.mp3?exp=10&kid=d1&sig=abc",
            CastMedia.absolute("$base/", signed),
        )
    }

    @Test
    fun `unsigning keeps the other parameters`() {
        assertEquals(
            "$base/api/v1/tracks/t1/stream?format=aac&bitrate=256",
            CastMedia.unsigned("$base/api/v1/tracks/t1/stream?format=aac&bitrate=256&exp=10&kid=d1&sig=abc"),
        )
        assertEquals("$base/downloads/a.mp3", CastMedia.unsigned("$base/downloads/a.mp3?exp=1&kid=d&sig=s"))
    }

    @Test
    fun `the type of a file`() {
        assertEquals("audio/mpeg", CastMedia.mimeOf("/downloads/a.MP3"))
        assertEquals("audio/mp4", CastMedia.mimeOf("/downloads/a.m4a?x=1"))
        assertNull(CastMedia.mimeOf("/downloads/a"))
    }

    @Test
    fun `a small lossy song keeps its own type`() {
        assertEquals("audio/mpeg", CastMedia.streamMime("mp3", 128_000))
        assertEquals("audio/mpeg", CastMedia.streamMime("MP3", 280_000))
        assertEquals("audio/mp4", CastMedia.streamMime("mp3", 320_000))
        assertEquals("audio/mp4", CastMedia.streamMime("flac", 900_000))
        assertEquals("audio/mp4", CastMedia.streamMime("opus", 0))
    }
}
