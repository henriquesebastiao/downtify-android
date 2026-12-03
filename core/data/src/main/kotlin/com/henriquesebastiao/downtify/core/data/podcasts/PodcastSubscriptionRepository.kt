package com.henriquesebastiao.downtify.core.data.podcasts

import android.util.Log
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callServer
import com.henriquesebastiao.downtify.core.data.callWebSession
import com.henriquesebastiao.downtify.core.model.PodcastShow
import com.henriquesebastiao.downtify.core.model.ResolvedShow
import com.henriquesebastiao.downtify.core.model.SearchResultShow
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.dto.PodcastEditRequest
import com.henriquesebastiao.downtify.core.network.dto.PodcastSubscribeRequest
import com.henriquesebastiao.downtify.core.network.dto.WebLoginRequest
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.WebSession
import com.henriquesebastiao.downtify.core.network.session.WebSessionSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cookie
import retrofit2.HttpException

/** Whether the app has a web session for subscription writes. */
sealed interface WebSessionState {
    data object SignedOut : WebSessionState
    data class SignedIn(val username: String) : WebSessionState
}

/**
 * Web-session operations for podcast subscriptions. The server rejects subscription
 * writes from a device token, so this repository signs in with the account password
 * once and keeps the `downtify_session` cookie.
 */
@Singleton
class PodcastSubscriptionRepository @Inject constructor(
    private val sessions: SessionStore,
    private val webStore: WebSessionSource,
    private val apis: ApiFactory,
) {
    private val state = MutableStateFlow<WebSessionState>(WebSessionState.SignedOut)
    private val refreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Current web-session sign-in state. */
    val webSessionState: StateFlow<WebSessionState> = state.asStateFlow()

    /** Emitted when shows/episodes should be refreshed (after a local change or WebSocket event). */
    val refreshes: SharedFlow<Unit> = refreshSignal.asSharedFlow()

    init {
        updateState()
    }

    /** Searches iTunes for shows matching [query]. */
    suspend fun search(query: String): ServerResult<List<SearchResultShow>> = callServer(sessions, apis) { api ->
        api.searchPodcasts(query).results.map { it.toModel() }
    }

    /** Resolves an RSS or Spotify link to a preview. */
    suspend fun resolve(url: String): ServerResult<ResolvedShow> = callServer(sessions, apis) { api ->
        api.resolvePodcast(mapOf("url" to url)).toModel()
    }

    /**
     * Signs in to the web session with the account password. The cookie returned in
     * the response headers is persisted alongside the username.
     */
    suspend fun signIn(username: String, password: String): SignInResult {
        val session = sessions.current ?: return SignInResult.NoServer
        val result = runCatching {
            apis.createWebSession(session.baseUrl).login(WebLoginRequest(username.trim(), password))
        }.getOrElse { return SignInResult.fromError(it) }

        val body = result.body()
        if (!result.isSuccessful || body?.signedIn != true) {
            return when (result.code()) {
                401 -> SignInResult.WrongPassword
                429 -> SignInResult.RateLimited(result.headers()["Retry-After"]?.trim()?.toIntOrNull() ?: 60)
                409 -> SignInResult.SignInDisabled
                else -> SignInResult.Error(result.code())
            }
        }

        val cookie = parseSessionCookie(result.headers().values("Set-Cookie"))
        if (cookie.isNullOrBlank()) {
            Log.w(TAG, "Login succeeded but no downtify_session cookie was returned")
            return SignInResult.Error(null)
        }

        webStore.save(
            WebSession(
                baseUrl = session.baseUrl,
                username = body.user?.username?.trim()?.ifBlank { username.trim() } ?: username.trim(),
                cookie = cookie,
            ),
        )
        updateState()
        return SignInResult.Success
    }

    /** Forgets the web session. The device token is not affected. */
    fun signOut() {
        webStore.clear()
        updateState()
    }

    /** Subscribes to [show]. */
    suspend fun subscribe(
        show: ResolvedShow,
        retention: Int = 0,
        intervalMinutes: Int = 720,
    ): ServerResult<PodcastShow> = callWebSession(sessions, apis, patient = true) { api ->
        api.subscribe(
            PodcastSubscribeRequest(
                feedUrl = show.feedUrl,
                name = show.name,
                author = show.author,
                description = show.description,
                artworkUrl = show.artworkUrl.takeIf { it.isNotBlank() },
                sourceUrl = show.sourceUrl.takeIf { it.isNotBlank() },
                retention = retention,
                intervalMinutes = intervalMinutes,
            ),
        ).toModel()
    }.also {
        if (it is ServerResult.Ok) signalRefresh()
    }.also { if (it is ServerResult.WebSessionExpired) forgetWebSession() }

    /** Edits a show's retention, interval or enabled state. */
    suspend fun edit(
        showId: Long,
        retention: Int? = null,
        intervalMinutes: Int? = null,
        enabled: Boolean? = null,
    ): ServerResult<PodcastShow> = callWebSession(sessions, apis) { api ->
        api.editShow(
            showId,
            PodcastEditRequest(
                retention = retention,
                intervalMinutes = intervalMinutes,
                enabled = enabled,
            ),
        ).toModel()
    }.also {
        if (it is ServerResult.Ok) signalRefresh()
    }.also { if (it is ServerResult.WebSessionExpired) forgetWebSession() }

    /** Unsubscribes from [showId]. */
    suspend fun unsubscribe(showId: Long, keepFiles: Boolean): ServerResult<Unit> =
        callWebSession(sessions, apis) { api ->
            val response = api.unsubscribe(showId, keepFiles)
            if (!response.isSuccessful) throw HttpException(response)
        }.also {
            if (it is ServerResult.Ok) signalRefresh()
        }.also { if (it is ServerResult.WebSessionExpired) forgetWebSession() }

    /** The server rejected the cookie: forget it so the UI asks to sign in again. */
    private fun forgetWebSession() {
        webStore.clear()
        updateState()
    }

    /** Signals that shows/episodes should be refreshed. */
    fun signalRefresh() {
        refreshSignal.tryEmit(Unit)
    }

    private fun updateState() {
        state.value = webStore.current?.let { WebSessionState.SignedIn(it.username) } ?: WebSessionState.SignedOut
    }

    private companion object {
        const val TAG = "PodcastSubscriptionRepo"

        fun parseSessionCookie(headers: List<String>): String? = headers.firstNotNullOfOrNull { header ->
            Cookie.parse(
                okhttp3.HttpUrl.Builder().scheme("https").host("localhost").build(),
                header,
            )?.takeIf { it.name == "downtify_session" && it.value.isNotBlank() }?.value
        }
    }
}

/** The result of signing in to the web session. */
sealed interface SignInResult {
    data object Success : SignInResult
    data object WrongPassword : SignInResult
    data class RateLimited(val retryAfterSeconds: Int) : SignInResult
    data object SignInDisabled : SignInResult
    data object NoServer : SignInResult
    data class Error(val status: Int?) : SignInResult

    companion object {
        fun fromError(error: Throwable): SignInResult = when (error) {
            is CancellationException -> throw error

            else -> {
                val status = (error as? HttpException)?.code()
                val retryAfter = (error as? HttpException)?.response()?.headers()?.get("Retry-After")
                    ?.trim()?.toIntOrNull()
                when (status) {
                    401 -> WrongPassword
                    429 -> RateLimited(retryAfter ?: 60)
                    409 -> SignInDisabled
                    else -> Error(status)
                }
            }
        }
    }
}
