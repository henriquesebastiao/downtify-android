package com.henriquesebastiao.downtify.core.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.henriquesebastiao.downtify.core.model.RadioStation

/** Fixed logical address: controllers cannot supply an arbitrary stream URL. */
internal object RadioItems {
    const val ID = "radio:live"
    val uri: Uri get() = Uri.parse("downtify://radio/live")
    fun isRadio(id: String?) = id == ID
    fun url(baseUrl: String) = baseUrl.trimEnd('/') + "/api/v1/radio/stream"
    fun item(station: RadioStation = RadioStation(), baseUrl: String? = null): MediaItem {
        val cover = station.coverId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
        return MediaItem.Builder().setMediaId(ID).setUri(uri).setMimeType(MimeTypes.AUDIO_MPEG)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(station.title ?: "Radio")
                    .setArtist(station.artist.orEmpty())
                    .setAlbumTitle(station.theme.orEmpty())
                    .setArtworkUri(
                        if (cover != null && baseUrl != null) {
                            Uri.parse(baseUrl.trimEnd('/') + "/api/v1/radio/cover/" + cover)
                        } else {
                            null
                        },
                    )
                    .setIsPlayable(true).setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    .setExtras(Bundle().apply { putString("radio_track", station.trackId) })
                    .build(),
            ).build()
    }
}
