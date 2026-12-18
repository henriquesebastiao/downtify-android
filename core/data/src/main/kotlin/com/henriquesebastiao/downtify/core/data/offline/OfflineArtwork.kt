package com.henriquesebastiao.downtify.core.data.offline

import android.content.Context
import android.net.Uri
import com.henriquesebastiao.downtify.core.model.LrcParser
import com.henriquesebastiao.downtify.core.model.Lyrics
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Lyrics and cover art pinned with the offline copies.
 *
 * They live in the app's own storage, not in the media folder: they are this
 * app's copy of the server's extras (an audio file already carries its own
 * tags), and an app-private file keeps its URI when the media folder is moved
 * or the user revokes access to it.
 */
@Singleton
class OfflineArtwork @Inject constructor(@ApplicationContext context: Context) {
    private var root: File = File(context.filesDir, DIRECTORY)

    internal constructor(context: Context, root: File) : this(context) {
        this.root = root
    }

    private val version = MutableStateFlow(0L)

    /** Bumped whenever a pinned cover is added or removed, so covers are loaded again. */
    val changes: StateFlow<Long> = version.asStateFlow()

    /** A `file://` URL for the cover pinned under [key], or null when there is none. */
    fun cover(key: String): String? = coverFile(key).takeIf { it.isFile }?.let { Uri.fromFile(it).toString() }

    /** The bytes of the cover pinned under [key], so one copy serves the whole album. */
    fun coverBytes(key: String): ByteArray? = try {
        coverFile(key).takeIf { it.isFile }?.readBytes()
    } catch (_: IOException) {
        null
    }

    /** The lyrics pinned for [trackId], or null until the track's extras are fetched. */
    fun lyrics(trackId: String): Lyrics? {
        val synced = read(lrcFile(trackId))
        val plain = read(textFile(trackId))
        if (synced == null && plain == null) return null
        return Lyrics(if (synced == null) emptyList() else LrcParser.parse(synced), plain.orEmpty())
    }

    /** Whether the extras of [trackId] were fetched (possibly to find there are none). */
    fun pinned(trackId: String): Boolean = marker(trackId).isFile

    /** Pins [trackId]'s lyrics and [cover], then marks its extras as fetched. */
    fun store(trackId: String, synced: String, plain: String, cover: ByteArray?) {
        writeText(lrcFile(trackId), synced)
        writeText(textFile(trackId), plain)
        writeCover(trackId, cover)
        write(marker(trackId), ByteArray(0))
    }

    /** Pins a cover under a shared key (an album or an artist), or drops it when [cover] is null. */
    fun storeCover(key: String, cover: ByteArray?) = writeCover(key, cover)

    /** Forgets everything pinned for [trackId]. */
    fun delete(trackId: String) {
        val covered = coverFile(trackId).exists()
        val deleted = listOf(coverFile(trackId), lrcFile(trackId), textFile(trackId), marker(trackId))
            .fold(false) { any, file -> file.delete() || any }
        if (deleted && covered) bump()
    }

    /** Drops the extras of every key not in [keepKeys], in one pass. */
    fun sweep(keepKeys: Set<String>) {
        val keep = keepKeys.mapTo(mutableSetOf(), OfflinePaths::hash)
        var covers = false
        root.walkTopDown().filter { it.isFile }.forEach { file ->
            if (file.name.substringBeforeLast('.', file.name) in keep) return@forEach
            if (file.parentFile?.name == COVERS) covers = true
            file.delete()
        }
        if (covers) bump()
    }

    private fun writeCover(key: String, cover: ByteArray?) {
        val current = coverFile(key)
        if (cover == null || cover.isEmpty()) {
            if (current.exists()) {
                current.delete()
                bump()
            }
            return
        }
        if (current.isFile && current.readBytes().contentEquals(cover)) return
        write(current, cover)
        bump()
    }

    private fun writeText(file: File, text: String) {
        if (text.isBlank()) {
            file.delete()
        } else if (read(file) != text) {
            write(file, text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun write(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun read(file: File): String? = try {
        if (file.isFile) file.readText(Charsets.UTF_8) else null
    } catch (_: IOException) {
        null
    }

    private fun coverFile(key: String) = File(dir(COVERS), OfflinePaths.hash(key) + ".jpg")

    private fun lrcFile(trackId: String) = File(dir(LYRICS), OfflinePaths.hash(trackId) + ".lrc")

    private fun textFile(trackId: String) = File(dir(LYRICS), OfflinePaths.hash(trackId) + ".txt")

    private fun marker(trackId: String) = File(dir(MARKERS), OfflinePaths.hash(trackId) + ".done")

    private fun dir(name: String) = File(root, name)

    private fun bump() = version.update { it + 1 }

    private companion object {
        const val DIRECTORY = "offline-artwork"
        const val COVERS = "covers"
        const val LYRICS = "lyrics"
        const val MARKERS = "markers"
    }
}
