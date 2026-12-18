package com.henriquesebastiao.downtify.core.model

/**
 * A path the server signs for a player that can't send the device token (`POST /api/v1/sign`):
 * [path] decoded, as the server checks it against the request's path, with its query [params].
 */
data class SignTarget(val path: String, val params: Map<String, String> = emptyMap())

/** What a Cast receiver gets: the server's addresses, signed, in a format every receiver plays. */
object CastMedia {
    /** AAC in MP4 plays on every receiver; the server sends the original when it already fits. */
    val quality = StreamQuality(StreamFormat.Aac, CAST_BITRATE)

    /** [quality]'s type, which also tells the default receiver it is music. */
    const val STREAM_MIME = "audio/mp4"

    private const val CAST_BITRATE = 256
    private const val COVER_SIZE = 600
    private const val VBR_MARGIN_PER_MILLE = 1100
    private val LOSSY_MIME = mapOf(
        "mp3" to "audio/mpeg",
        "aac" to "audio/mp4",
        "opus" to "audio/ogg",
        "vorbis" to "audio/ogg",
    )
    private val SIGNATURE = setOf("exp", "kid", "sig")
    private val SIGNABLE = listOf("/api/v1/tracks/", "/downloads/", "/media/")
    private val MIME_BY_EXTENSION = mapOf(
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "mp4" to "audio/mp4",
        "aac" to "audio/aac",
        "flac" to "audio/flac",
        "ogg" to "audio/ogg",
        "opus" to "audio/ogg",
        "wav" to "audio/wav",
    )

    fun stream(trackId: String): SignTarget = SignTarget(
        path = "/api/v1/tracks/$trackId/stream",
        params = mapOf("format" to quality.format.wireName, "bitrate" to quality.bitrate.toString()),
    )

    fun cover(trackId: String): SignTarget =
        SignTarget(path = "/api/v1/tracks/$trackId/cover", params = mapOf("size" to COVER_SIZE.toString()))

    /**
     * A server file the app plays by its address (a podcast episode), as a [SignTarget]; null
     * when [url] is not on the server at [baseUrl] or is not a path the server signs.
     */
    fun file(baseUrl: String, url: String): SignTarget? {
        val base = baseUrl.trimEnd('/')
        if (!url.startsWith("$base/")) return null
        val rest = url.substring(base.length)
        val path = decode(rest.substringBefore('?'))
        if (SIGNABLE.none(path::startsWith) || ".." in path) return null
        return SignTarget(path, queryOf(rest.substringAfter('?', "")))
    }

    /** The receiver's address for a URL the server signed: its path encoded again, under [baseUrl]. */
    fun absolute(baseUrl: String, signed: String): String {
        val path = signed.substringBefore('?')
        val query = signed.substringAfter('?', "")
        val encoded = path.split('/').joinToString("/") { encodeSegment(it) }
        return baseUrl.trimEnd('/') + encoded + if (query.isEmpty()) "" else "?$query"
    }

    /** [url] without the signature the server added, so the phone can play it again itself. */
    fun unsigned(url: String): String {
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return url
        val kept = query.split('&').filter { it.substringBefore('=') !in SIGNATURE }
        val path = url.substringBefore('?')
        return if (kept.isEmpty()) path else path + "?" + kept.joinToString("&")
    }

    /**
     * The type of [stream]'s answer for a song of [codec] at [bitrateBps]: the server sends a
     * lossy file at or below the asked-for bitrate (10 % margin for VBR) as it is, and AAC otherwise.
     */
    fun streamMime(codec: String, bitrateBps: Int): String {
        val original = LOSSY_MIME[codec.lowercase()] ?: return STREAM_MIME
        val fits = bitrateBps > 0 && bitrateBps <= quality.bitrate * VBR_MARGIN_PER_MILLE
        return if (fits) original else STREAM_MIME
    }

    /** The audio type of a file by its extension, for the receiver; null when unknown. */
    fun mimeOf(path: String): String? =
        MIME_BY_EXTENSION[path.substringBefore('?').substringAfterLast('.', "").lowercase()]

    private fun queryOf(query: String): Map<String, String> = if (query.isEmpty()) {
        emptyMap()
    } else {
        query.split('&').filter(String::isNotEmpty).associate { pair ->
            decode(pair.substringBefore('=')) to decode(pair.substringAfter('=', ""))
        }
    }

    private fun decode(value: String): String = java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

    private fun encodeSegment(value: String): String = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
