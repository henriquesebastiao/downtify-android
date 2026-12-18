package com.henriquesebastiao.downtify.core.player

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.cast.Cast
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * Google Cast: playing on a Chromecast or a speaker with Cast. It needs Google Play services, so
 * phones without them (and tests) simply never see it: [available] stays false and the service
 * plays locally as before.
 */
@OptIn(UnstableApi::class)
@Singleton
class CastSupport @Inject constructor(@ApplicationContext private val context: Context) {
    @Volatile
    private var initialized = false

    /** Whether the cast button and remote playback can be offered. */
    val available: Boolean
        get() = initialized && Cast.getSingletonInstance(context).castContextLoadFailure == null

    /** From `Application.onCreate`, as Cast asks: the default media receiver. */
    fun initialize() {
        initialized = try {
            Cast.getSingletonInstance(context).initialize()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Log.i(TAG, "Cast is not available on this device", e)
            false
        }
    }

    /**
     * [local] wrapped so that a Cast session takes the queue and position to the receiver and
     * hands them back when it ends; [local] itself when Cast isn't [available].
     */
    internal fun player(
        local: Player,
        converter: CastMediaItemConverter,
        seekBackMs: Long,
        seekForwardMs: Long,
    ): Player {
        if (!available) return local
        return try {
            val remote = RemoteCastPlayer.Builder(context)
                .setMediaItemConverter(converter)
                .setSeekBackIncrementMs(seekBackMs)
                .setSeekForwardIncrementMs(seekForwardMs)
                .build()
            CastPlayer.Builder(context).setLocalPlayer(local).setRemotePlayer(remote).build()
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Log.w(TAG, "Couldn't set up Cast", e)
            local
        }
    }

    private companion object {
        const val TAG = "CastSupport"
    }
}

/** Whether [player] is playing on a receiver right now. */
internal val Player.isRemote: Boolean get() = deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
