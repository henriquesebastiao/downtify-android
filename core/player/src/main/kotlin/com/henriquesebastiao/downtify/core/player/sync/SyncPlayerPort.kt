package com.henriquesebastiao.downtify.core.player.sync

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.player.MediaItems
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the sync engine needs of the audio player, kept apart from Media3 so the engine is tested with a
 * fake. Every call happens on the player's thread (the main thread).
 */
internal interface SyncPlayerPort {
    fun interface Listener {
        /** Play, pause, seek, song or state change: a leader reports its state again. */
        fun onPlayerChanged()
    }

    var listener: Listener?

    /** The library song loaded now; null for nothing, a stream or an episode. */
    val currentSong: SyncedSong?
    val currentIndex: Int
    val positionSeconds: Double

    /** Whether the player is meant to sound (playing or about to). */
    val isPlaying: Boolean
    val isBuffering: Boolean
    val isEnded: Boolean

    /** Output latency in seconds; 0 when unknown (the user's sync delay covers the rest). */
    val outputLatencySeconds: Double

    fun play()

    fun pause()

    /** Jumps to [seconds] exactly (no snapping to a key frame). */
    fun seekExact(seconds: Double)

    /** Speed with the pitch kept; null gives the user's own speed back. */
    fun setRate(rate: Float?)

    /** Loads [song] alone at [positionSeconds]; false when the library doesn't know it. */
    fun load(song: SyncedSong, positionSeconds: Double, play: Boolean): Boolean

    /** Loads [songs] (those the library knows) starting at [songs] `[index]`; false when none plays. */
    fun loadQueue(songs: List<SyncedSong>, index: Int, positionSeconds: Double, play: Boolean): Boolean

    /** Swaps the queue around the song that sounds, leaving the sound alone. */
    fun adoptQueue(songs: List<SyncedSong>, index: Int)

    /** Stops and empties the player: a member that doesn't sound holds no audio. */
    fun release()
}

internal fun interface SyncPlayerPortFactory {
    fun create(player: ExoPlayer): SyncPlayerPort
}

@Singleton
internal class ExoSyncPlayerPortFactory @Inject constructor(
    private val library: LibraryRepository,
    private val sessions: SessionStore,
) : SyncPlayerPortFactory {
    override fun create(player: ExoPlayer): SyncPlayerPort = ExoSyncPlayerPort(player, library, sessions)
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class SyncPortBindings {
    @Binds
    abstract fun portFactory(factory: ExoSyncPlayerPortFactory): SyncPlayerPortFactory
}

@OptIn(UnstableApi::class)
internal class ExoSyncPlayerPort(
    private val player: ExoPlayer,
    private val library: LibraryRepository,
    private val sessions: SessionStore,
) : SyncPlayerPort {
    private var userParameters: PlaybackParameters? = null
    override var listener: SyncPlayerPort.Listener? = null
        set(value) {
            field = value
            if (value == null) player.removeListener(playerListener) else player.addListener(playerListener)
        }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            listener?.onPlayerChanged()
        }
    }

    init {
        player.setSeekParameters(SeekParameters.EXACT)
    }

    private fun find(song: SyncedSong): Track? {
        val all = library.library.value ?: return null
        song.trackId?.let { id -> all.byId[id]?.let { return it } }
        val file = song.file ?: return null
        return all.tracks.firstOrNull { it.file == file }
    }

    private fun Track.toSong() = SyncedSong(id, file, displayTitle, displayArtist, album, duration)

    override val currentSong: SyncedSong?
        get() = player.currentMediaItem?.mediaId?.let { id -> library.library.value?.byId?.get(id)?.toSong() }
    override val currentIndex: Int get() = player.currentMediaItemIndex.coerceAtLeast(0)
    override val positionSeconds: Double get() = player.currentPosition / MS
    override val isPlaying: Boolean
        get() = player.playWhenReady &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
    override val isBuffering: Boolean get() = player.playbackState == Player.STATE_BUFFERING
    override val isEnded: Boolean get() = player.playbackState == Player.STATE_ENDED
    override val outputLatencySeconds: Double get() = 0.0

    override fun play() {
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    override fun pause() = player.pause()

    override fun seekExact(seconds: Double) {
        player.seekTo((seconds * MS).toLong().coerceAtLeast(0L))
    }

    override fun setRate(rate: Float?) {
        if (rate == null) {
            userParameters?.let { player.playbackParameters = it }
            userParameters = null
            return
        }
        if (userParameters == null) userParameters = player.playbackParameters
        if (player.playbackParameters.speed != rate) player.playbackParameters = PlaybackParameters(rate, 1f)
    }

    private fun items(songs: List<SyncedSong>): List<Pair<SyncedSong, androidx.media3.common.MediaItem>> {
        val baseUrl = sessions.current?.baseUrl
        return songs.mapNotNull { song -> find(song)?.let { song to MediaItems.from(it, baseUrl) } }
    }

    override fun load(song: SyncedSong, positionSeconds: Double, play: Boolean): Boolean =
        loadQueue(listOf(song), 0, positionSeconds, play)

    override fun loadQueue(songs: List<SyncedSong>, index: Int, positionSeconds: Double, play: Boolean): Boolean {
        val known = items(songs)
        if (known.isEmpty()) return false
        val wanted = songs.getOrNull(index)
        var start = known.indexOfFirst { it.first == wanted }
        if (start < 0) start = known.indexOfFirst { pair -> songs.indexOf(pair.first) >= index }.takeIf { it >= 0 } ?: 0
        player.setMediaItems(known.map { it.second }, start, (positionSeconds * MS).toLong().coerceAtLeast(0L))
        player.prepare()
        player.playWhenReady = play
        return true
    }

    override fun adoptQueue(songs: List<SyncedSong>, index: Int) {
        val current = player.currentMediaItemIndex
        if (current < 0 || player.mediaItemCount == 0) return
        val before = items(songs.take(index)).map { it.second }
        val after = items(songs.drop(index + 1)).map { it.second }
        if (current + 1 < player.mediaItemCount) player.removeMediaItems(current + 1, player.mediaItemCount)
        if (current > 0) player.removeMediaItems(0, current)
        player.addMediaItems(0, before)
        player.addMediaItems(after)
    }

    override fun release() {
        player.stop()
        player.clearMediaItems()
    }

    private companion object {
        const val MS = 1000.0
    }
}
