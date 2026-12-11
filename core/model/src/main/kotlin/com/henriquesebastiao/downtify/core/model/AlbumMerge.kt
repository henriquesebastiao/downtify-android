package com.henriquesebastiao.downtify.core.model

/**
 * One row of a merged album tracklist: either a local track the server already
 * has, or an external song that could be downloaded.
 */
sealed interface AlbumRow {
    data class Local(val track: Track, val localIndex: Int) : AlbumRow
    data class External(val song: RemoteSong) : AlbumRow
}

/**
 * Merges [localTracks] with the server's external album order ([external]).
 *
 * The external order is the canonical spine: each external song is matched to
 * a local track by folded title when possible, and any local tracks left over
 * are appended at the end so nothing on the server is lost.
 */
fun mergedAlbumRows(localTracks: List<Track>, external: List<RemoteSong>): List<AlbumRow> {
    if (external.isEmpty()) {
        return localTracks.mapIndexed { index, track -> AlbumRow.Local(track, index) }
    }
    val matched = BooleanArray(localTracks.size)
    val rows = mutableListOf<AlbumRow>()
    external.forEach { song ->
        val index = localTracks
            .asSequence()
            .withIndex()
            .firstOrNull { !matched[it.index] && it.value.displayTitle.foldTitle() == song.title.foldTitle() }
            ?.index ?: -1
        if (index >= 0) {
            matched[index] = true
            rows += AlbumRow.Local(localTracks[index], index)
        } else {
            rows += AlbumRow.External(song)
        }
    }
    localTracks.forEachIndexed { index, track ->
        if (!matched[index]) rows += AlbumRow.Local(track, index)
    }
    return rows
}

private fun String.foldTitle(): String = lowercase().filter { it.isLetterOrDigit() }
