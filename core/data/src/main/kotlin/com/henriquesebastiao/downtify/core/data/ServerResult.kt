package com.henriquesebastiao.downtify.core.data

import android.util.Log
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.PodcastSessionApi
import com.henriquesebastiao.downtify.core.network.WebApi
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/** What asking the server for something came to. */
sealed interface ServerResult<out T> {
    data class Ok<T>(val value: T) : ServerResult<T>

    /** The server can't be reached (offline, another network), or there's no server paired. */
    data object Unreachable : ServerResult<Nothing>

    /** It answered with an error, or something the app couldn't read. */
    data class Failed(val status: Int?) : ServerResult<Nothing>

    /** Sign-in or action was refused because the web session ended (401/403). */
    data object WebSessionExpired : ServerResult<Nothing>

    /** Too many failed sign-in attempts: the server sent a retry delay. */
    data class RateLimited(val retryAfterSeconds: Int) : ServerResult<Nothing>

    /** The show is already subscribed. */
    data object AlreadySubscribed : ServerResult<Nothing>
}

/**
 * Runs [block] against the paired server's web API. [patient] is for calls that answer only
 * when the server is done (it downloads an episode, or asks Deezer first).
 */
internal suspend fun <T> callServer(
    sessions: SessionStore,
    apis: ApiFactory,
    patient: Boolean = false,
    block: suspend (WebApi) -> T,
): ServerResult<T> {
    val session = sessions.current ?: return ServerResult.Unreachable
    val api = if (patient) apis.createWebPatient(session.baseUrl) else apis.createWeb(session.baseUrl)
    return try {
        ServerResult.Ok(block(api))
    } catch (e: HttpException) {
        Log.w(TAG, "Server answered ${e.code()}")
        ServerResult.Failed(e.code())
    } catch (e: SerializationException) {
        Log.w(TAG, "Unexpected answer", e)
        ServerResult.Failed(null)
    } catch (e: IOException) {
        Log.d(TAG, "Server unreachable", e)
        ServerResult.Unreachable
    }
}

/**
 * Runs [block] against the web-session API. A 401/403 means the cookie was rejected and is
 * cleared; a 409 from subscribe means the feed is already subscribed; a 429 carries a retry
 * delay. [patient] waits for the server to finish (initial sync after subscribing).
 */
internal suspend fun <T> callWebSession(
    sessions: SessionStore,
    apis: ApiFactory,
    patient: Boolean = false,
    block: suspend (PodcastSessionApi) -> T,
): ServerResult<T> {
    val session = sessions.current ?: return ServerResult.Unreachable
    val api = if (patient) apis.createWebSessionPatient(session.baseUrl) else apis.createWebSession(session.baseUrl)
    return try {
        ServerResult.Ok(block(api))
    } catch (e: HttpException) {
        Log.w(TAG, "Web session call answered ${e.code()}")
        when (e.code()) {
            401, 403 -> ServerResult.WebSessionExpired
            409 -> ServerResult.AlreadySubscribed
            429 -> ServerResult.RateLimited(e.retryAfterSeconds() ?: DEFAULT_RETRY_AFTER_SECONDS)
            else -> ServerResult.Failed(e.code())
        }
    } catch (e: SerializationException) {
        Log.w(TAG, "Unexpected web session answer", e)
        ServerResult.Failed(null)
    } catch (e: IOException) {
        Log.d(TAG, "Web session server unreachable", e)
        ServerResult.Unreachable
    }
}

/** `Retry-After` in seconds from an HTTP exception, when the server sent one. */
private fun HttpException.retryAfterSeconds(): Int? = response()?.headers()?.get("Retry-After")?.trim()?.toIntOrNull()

private const val TAG = "ServerCall"
private const val DEFAULT_RETRY_AFTER_SECONDS = 60
