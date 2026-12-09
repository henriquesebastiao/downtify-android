package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.henriquesebastiao.downtify.core.model.EpisodeIds
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.StreamIds
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.model.Track

/**
 * Turns the player's queue into the server's [QueueRef] and back. Only library songs count: streams and
 * episodes have no `track_id` the other devices could load.
 */
internal object QueueMapping {
    /** What the server keeps of a queue. */
    const val MAX_ITEMS = 500

    private const val MS = 1000.0

    /** A queue resolved against the library: [tracks] in order and the [index] of the one to start on. */
    class Resolved(val tracks: List<Track>, val index: Int)

    /**
     * Finds [queue]'s songs in the library, by `trackId` then by `file`; unknown ones are dropped and the
     * index follows the same song (the next known one when it is unknown). Null when nothing is known.
     */
    fun resolve(queue: QueueRef, library: List<Track>): Resolved? {
        if (queue.items.isEmpty()) return null
        val byId = library.associateBy { it.id }
        val byFile by lazy { library.associateBy { it.file } }
        val found = queue.items.map { song ->
            song.trackId?.let(byId::get) ?: song.file?.let { byFile[it] }
        }
        val known = found.filterNotNull()
        if (known.isEmpty()) return null
        val wanted = queue.index.coerceIn(found.indices)
        val target = found.drop(wanted).firstNotNullOfOrNull { it } ?: found.take(wanted).lastOrNull { it != null }
        return Resolved(known, known.indexOfFirst { it === target }.coerceAtLeast(0))
    }

    /**
     * Replaces [player]'s queue with [resolved], at [positionSeconds] of the start song; plays when [play].
     * Must run on the player's thread.
     */
    fun load(player: Player, resolved: Resolved, baseUrl: String?, positionSeconds: Double, play: Boolean) {
        val position = (positionSeconds.coerceAtLeast(0.0) * MS).toLong()
        player.setMediaItems(resolved.tracks.map { MediaItems.from(it, baseUrl) }, resolved.index, position)
        player.setPlaybackSpeed(1f)
        player.playlistMetadata = MediaMetadata.EMPTY
        player.prepare()
        player.playWhenReady = play
    }

    /**
     * [player]'s queue as library songs, at most [MAX_ITEMS] centred on the current one; null when it holds
     * no library song or the current one isn't. [library] gives the files; without it (or for a song it
     * lacks) the title and artist come from the item's metadata and the file stays unknown.
     */
    fun currentQueue(player: Player, library: Map<String, Track>?): QueueRef? {
        val songs = ArrayList<SyncedSong>()
        var current = -1
        val playing = player.currentMediaItemIndex
        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            val song = songOf(item, library?.get(item.mediaId)) ?: continue
            if (i == playing) current = songs.size
            songs += song
        }
        if (current < 0) return null
        val start = (current - MAX_ITEMS / 2).coerceIn(0, (songs.size - MAX_ITEMS).coerceAtLeast(0))
        val window = songs.subList(start, minOf(songs.size, start + MAX_ITEMS)).toList()
        return QueueRef(window, current - start)
    }

    /** The ids of [player]'s queue, to tell cheaply whether it changed. */
    fun idsOf(player: Player): List<String> = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }

    private fun songOf(item: MediaItem, track: Track?): SyncedSong? {
        val id = item.mediaId
        if (id.isBlank() || EpisodeIds.isEpisode(id) || StreamIds.isStream(id)) return null
        if (track != null) {
            return SyncedSong(
                track.id,
                track.file,
                track.displayTitle,
                track.displayArtist,
                track.album,
                track.duration,
            )
        }
        val meta = item.mediaMetadata
        val duration = meta.durationMs?.takeIf { it != C.TIME_UNSET }?.let { it / MS } ?: 0.0
        return SyncedSong(
            trackId = id,
            file = null,
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString().orEmpty(),
            durationSeconds = duration,
        )
    }
}
