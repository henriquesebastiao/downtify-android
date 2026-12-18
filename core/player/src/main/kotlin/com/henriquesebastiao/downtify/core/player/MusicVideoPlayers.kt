package com.henriquesebastiao.downtify.core.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Players for music videos, apart from the media session: they never reach the queue, the
 * notification, listens or activity reports. They load through the app's authenticated client,
 * so the video comes from the paired server like the songs do. The caller releases them.
 */
@OptIn(UnstableApi::class)
@Singleton
class MusicVideoPlayers @Inject constructor(
    @ApplicationContext private val context: Context,
    private val http: OkHttpDataSource.Factory,
) {
    /**
     * The silent video behind Now Playing: the song keeps playing through the session (its
     * equalizer, normalization and lyrics timing untouched), so this one decodes no sound at all.
     */
    fun background(): Player = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(http))
        .build()
        .apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
        }

    /**
     * A video watched on its own, with its sound: it takes audio focus, so the music pauses
     * while it plays, as the web app's video window does.
     */
    fun watching(): Player = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(http))
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()
}
