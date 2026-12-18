package com.henriquesebastiao.downtify.core.data.cast

import com.henriquesebastiao.downtify.core.model.CastMedia
import com.henriquesebastiao.downtify.core.model.SignTarget
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.dto.SignItemDto
import com.henriquesebastiao.downtify.core.network.dto.SignRequestDto
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * Signed addresses for a Cast receiver (`POST /api/v1/sign`), asked for in batches and kept
 * until shortly before they expire, so that handing a long queue to a receiver costs one
 * request per [BATCH] paths and a queue already handed over costs none.
 */
@Singleton
class CastUrlSigner @Inject constructor(private val sessions: SessionStore, private val apis: ApiFactory) {
    /** Epoch milliseconds; tests move it. */
    internal var clock: () -> Long = System::currentTimeMillis

    private data class Signed(val url: String, val expiresAtMs: Long)

    private val cache = HashMap<SignTarget, Signed>()
    private var cachedFor: String? = null

    /** The receiver's address for [target] if it was signed and is still good, else null. */
    @Synchronized
    fun cached(target: SignTarget): String? {
        val owner = owner() ?: return null
        if (owner != cachedFor) return null
        val signed = cache[target] ?: return null
        return signed.url.takeIf { signed.expiresAtMs - clock() > MARGIN_MS }
    }

    /**
     * Signs whatever of [targets] isn't [cached] yet and answers every one that has an address
     * now. Missing ones are left out: the server is unreachable or refused them (an older
     * server, a path it won't sign).
     */
    suspend fun sign(targets: Collection<SignTarget>): Map<SignTarget, String> {
        val session = sessions.current ?: return emptyMap()
        val missing = targets.distinct().filter { cached(it) == null }
        for (batch in missing.chunked(BATCH)) {
            // An unreachable server or one that won't sign: the rest wouldn't fare better.
            if (!signBatch(session.baseUrl, session.deviceId, batch)) break
        }
        return targets.mapNotNull { target -> cached(target)?.let { target to it } }.toMap()
    }

    private suspend fun signBatch(baseUrl: String, deviceId: String, batch: List<SignTarget>): Boolean {
        val answer = try {
            apis.createCast(baseUrl).sign(SignRequestDto(batch.map { SignItemDto(it.path, it.params) }, TTL_SECONDS))
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception) {
            return false
        }
        if (answer.urls.size != batch.size) return false
        val expires = if (answer.expiresAt > 0) answer.expiresAt * MILLIS else clock() + TTL_SECONDS * MILLIS
        store(baseUrl + "\u0000" + deviceId, batch, answer.urls, baseUrl, expires)
        return true
    }

    @Synchronized
    private fun store(owner: String, batch: List<SignTarget>, urls: List<String>, baseUrl: String, expiresAt: Long) {
        if (owner != cachedFor) {
            cache.clear()
            cachedFor = owner
        }
        batch.zip(urls).forEach { (target, url) -> cache[target] = Signed(CastMedia.absolute(baseUrl, url), expiresAt) }
    }

    private fun owner(): String? = sessions.current?.let { it.baseUrl + "\u0000" + it.deviceId }

    private companion object {
        /** The most the server signs in one request. */
        const val BATCH = 500

        /** The longest the server allows: a receiver may keep a queue for hours. */
        const val TTL_SECONDS = 24 * 60 * 60

        /** Asked again when less is left, so an address doesn't expire while a song plays. */
        const val MARGIN_MS = 60 * 60 * 1000L
        const val MILLIS = 1000L
    }
}
