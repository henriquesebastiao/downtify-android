package com.henriquesebastiao.downtify.core.data.video

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callServer
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.model.MusicVideo
import com.henriquesebastiao.downtify.core.model.SavedMusicVideo
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.ServerUrls
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The music videos the server keeps next to library songs (`GET /api/music-video`,
 * `GET /api/music-videos`). A song's answer is kept for the session; "no video" is asked again
 * after [RECHECK_MS], so a video saved while its song plays shows up, as on the web.
 */
@Singleton
class MusicVideoRepository @Inject constructor(
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    private val library: LibraryRepository,
) {
    /** The time, in ms: tests move it on. */
    internal var clock: () -> Long = System::currentTimeMillis

    private class Known(val video: MusicVideo?, val at: Long)

    private val known = mutableMapOf<String, Known>()
    private val lock = Mutex()

    /** The music video of the library song at [file], null when it has none or the server can't say. */
    suspend fun videoFor(file: String): MusicVideo? {
        if (file.isBlank()) return null
        val now = clock()
        lock.withLock {
            known[key(file)]?.let { if (it.video != null || now - it.at < RECHECK_MS) return it.video }
        }
        val result = callServer(sessions, apis) { api -> api.musicVideo(file).toModel() }
        val video = when (result) {
            is ServerResult.Ok -> result.value

            // No video, or a server from before music videos: remembered like an empty answer.
            is ServerResult.Failed -> null

            // Unreachable: ask again next time.
            ServerResult.Unreachable -> return null
        }
        lock.withLock { known[key(file)] = Known(video, now) }
        return video
    }

    /** Every saved video the account may see, the latest first, each tied to its library song. */
    suspend fun allVideos(): ServerResult<List<SavedMusicVideo>> {
        val byFile = library.library.value?.tracks.orEmpty().associateBy { key(it.file) }
        return callServer(sessions, apis) { api ->
            api.musicVideos().videos.mapNotNull { row -> row.toModel { file -> byFile[key(file)]?.id } }
        }
    }

    /** An absolute link to a path the server gave (a video or its picture). */
    fun urlOf(path: String): String? = sessions.current?.let { ServerUrls.resolve(it.baseUrl, path) }

    private fun key(file: String) = file.replace('\\', '/')

    companion object {
        /** How long "this song has no video" holds before the server is asked again. */
        const val RECHECK_MS = 30_000L
    }
}
