package com.henriquesebastiao.downtify.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.MediaQueueItem
import com.henriquesebastiao.downtify.core.data.cast.CastUrlSigner
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.model.CastMedia
import com.henriquesebastiao.downtify.core.model.SignTarget
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The queue as a Cast receiver gets it. The receiver fetches the audio itself and can't send the
 * device token, so every server address becomes a signed one ([CastUrlSigner]) in a format any
 * receiver plays, with the cover signed too; coming back, an item turns into the phone's own again.
 *
 * Media3 converts on the player's thread and can't wait, so the addresses are signed ahead
 * ([prepare], for a queue started while casting) or, when Cast takes over a queue, all at once on
 * the first item that misses ([queue] gives the rest).
 */
@OptIn(UnstableApi::class)
internal class CastMediaItemConverter(
    private val signer: CastUrlSigner,
    private val sessions: SessionStore,
    private val library: LibraryRepository,
    private val queue: () -> List<MediaItem>,
) : MediaItemConverter {
    private val default = DefaultMediaItemConverter()

    /** When signing last failed: until [RETRY_MS] later, items go unsigned rather than wait again. */
    private var failedAt = Long.MIN_VALUE / 2

    /** What [item] needs from the server: its audio, its cover when it's the server's. */
    private data class Needs(val stream: SignTarget, val mime: String?, val cover: SignTarget?, val artwork: Uri?)

    override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem {
        val needs = needs(mediaItem) ?: return default.toMediaQueueItem(mediaItem)
        var urls = listOfNotNull(needs.stream, needs.cover).associateWith { signer.cached(it) }
        if (urls.values.any { it == null } && System.currentTimeMillis() - failedAt > RETRY_MS) {
            val everything = (queue().mapNotNull(::needs) + needs).flatMap { listOfNotNull(it.stream, it.cover) }
            urls = signNow(everything)
            if (urls[needs.stream] == null) failedAt = System.currentTimeMillis()
        }
        val stream = urls[needs.stream] ?: return default.toMediaQueueItem(mediaItem)
        val cast = mediaItem.buildUpon()
            .setUri(stream)
            .setMimeType(needs.mime)
            .setMediaMetadata(
                mediaItem.mediaMetadata.buildUpon()
                    .setArtworkUri(needs.cover?.let(urls::get)?.let(Uri::parse) ?: needs.artwork)
                    .build(),
            )
            .build()
        return default.toMediaQueueItem(cast)
    }

    override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem {
        val item = default.toMediaItem(mediaQueueItem)
        val baseUrl = sessions.current?.baseUrl
        library.library.value?.byId?.get(item.mediaId)?.let { track ->
            if (baseUrl != null) return MediaItems.from(track, baseUrl)
        }
        val uri = item.localConfiguration?.uri ?: return item
        val artwork = item.mediaMetadata.artworkUri
        return item.buildUpon()
            .setUri(CastMedia.unsigned(uri.toString()))
            .setMediaMetadata(
                item.mediaMetadata.buildUpon()
                    .setArtworkUri(artwork?.let { Uri.parse(CastMedia.unsigned(it.toString())) })
                    .build(),
            )
            .build()
    }

    /** Signs what [items] will need on the receiver, so converting them later doesn't wait. */
    suspend fun prepare(items: List<MediaItem>) {
        signer.sign(items.mapNotNull(::needs).flatMap { listOfNotNull(it.stream, it.cover) })
    }

    private fun needs(item: MediaItem): Needs? {
        val baseUrl = sessions.current?.baseUrl ?: return null
        val uri = item.localConfiguration?.uri ?: return null
        val original = MediaItems.originalArtwork(item)
        val trackId = MediaItems.trackIdOf(uri)
        if (trackId != null) {
            val track = library.library.value?.byId?.get(trackId)
            val ownCover = original?.toString()?.startsWith(baseUrl.trimEnd('/') + "/api/v1/tracks/") == true
            return Needs(
                stream = CastMedia.stream(trackId),
                mime = track?.let { CastMedia.streamMime(it.codec, it.bitrate) } ?: CastMedia.STREAM_MIME,
                cover = CastMedia.cover(trackId).takeIf { ownCover },
                artwork = original?.takeIf { !ownCover && it.isWeb() },
            )
        }
        // A podcast episode: the server's file by its address.
        val file = CastMedia.file(baseUrl, uri.toString()) ?: return null
        val cover = original?.let { CastMedia.file(baseUrl, it.toString()) }
        return Needs(
            stream = file,
            mime = CastMedia.mimeOf(file.path),
            cover = cover,
            artwork = original?.takeIf { cover == null && it.isWeb() },
        )
    }

    private fun signNow(targets: List<SignTarget>): Map<SignTarget, String> = runBlocking(Dispatchers.IO) {
        withTimeoutOrNull(SIGN_TIMEOUT_MS) { signer.sign(targets) }.orEmpty()
    }

    private fun Uri.isWeb(): Boolean = scheme == "http" || scheme == "https"

    private companion object {
        /** How long a hand-over to the receiver may wait for its addresses. */
        const val SIGN_TIMEOUT_MS = 8_000L
        const val RETRY_MS = 30_000L
    }
}
