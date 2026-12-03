package com.henriquesebastiao.downtify.feature.podcasts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.podcasts.PodcastSubscriptionRepository
import com.henriquesebastiao.downtify.core.data.podcasts.PodcastsRepository
import com.henriquesebastiao.downtify.core.data.podcasts.SignInResult
import com.henriquesebastiao.downtify.core.data.podcasts.WebSessionState
import com.henriquesebastiao.downtify.core.model.PodcastEpisode
import com.henriquesebastiao.downtify.core.model.PodcastShow
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.player.PlayerController
import com.henriquesebastiao.downtify.ui.common.LoadError
import com.henriquesebastiao.downtify.ui.common.loadError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ShowUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val show: PodcastShow? = null,
    val episodes: List<PodcastEpisode> = emptyList(),
    val error: LoadError? = null,
    /** Episodes the server is downloading for this phone right now. */
    val busy: Set<Long> = emptySet(),
    val currentEpisodeId: Long? = null,
    val isPlaying: Boolean = false,
    val webSession: WebSessionState = WebSessionState.SignedOut,
    val signInVisible: Boolean = false,
    val signingIn: Boolean = false,
    val signInError: SignInError? = null,
    val actionBusy: Boolean = false,
    val deviceUsername: String = "",
)

sealed interface ShowMessage {
    data class DownloadFailed(val title: String) : ShowMessage
    data object Unreachable : ShowMessage
    data object Unsubscribed : ShowMessage
    data object Edited : ShowMessage
    data object ActionFailed : ShowMessage
}

/** A subscription action waiting on the web-session sign-in. */
private sealed interface PendingAction {
    data class Unsubscribe(val keepFiles: Boolean) : PendingAction
    data class Edit(val retention: Int?, val intervalMinutes: Int?, val enabled: Boolean?) : PendingAction
}

/** A show's episodes: what's played, where to resume, playing or downloading one, and its subscription. */
@HiltViewModel
class ShowViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val podcasts: PodcastsRepository,
    private val subscriptions: PodcastSubscriptionRepository,
    private val sessions: SessionStore,
    private val player: PlayerController,
) : ViewModel() {
    private val showId: Long = savedState["showId"] ?: 0L

    private class Fetched(
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        val show: PodcastShow? = null,
        val episodes: List<PodcastEpisode> = emptyList(),
        val error: LoadError? = null,
    )

    private data class Subscription(
        val webSession: WebSessionState = WebSessionState.SignedOut,
        val signInVisible: Boolean = false,
        val signingIn: Boolean = false,
        val signInError: SignInError? = null,
        val actionBusy: Boolean = false,
        val deviceUsername: String = "",
    )

    private val fetched = MutableStateFlow(Fetched())
    private val busy = MutableStateFlow<Set<Long>>(emptySet())
    private val subscription = MutableStateFlow(Subscription())
    private var pendingAction: PendingAction? = null
    private val messageChannel = Channel<ShowMessage>(Channel.BUFFERED)

    val messages: Flow<ShowMessage> = messageChannel.receiveAsFlow()

    val uiState: StateFlow<ShowUiState> = combine(
        fetched,
        podcasts.updated,
        busy,
        player.nowPlaying,
        subscription,
    ) { fetched, updated, busy, playing, subscription ->
        ShowUiState(
            loading = fetched.loading,
            refreshing = fetched.refreshing,
            show = fetched.show,
            // What this phone changed since the list was fetched wins: progress, played, downloaded.
            episodes = fetched.episodes.map { updated[it.id]?.takeIf { u -> u.showId == showId } ?: it },
            error = fetched.error,
            busy = busy,
            currentEpisodeId = playing.episodeId,
            isPlaying = playing.isPlaying,
            webSession = subscription.webSession,
            signInVisible = subscription.signInVisible,
            signingIn = subscription.signingIn,
            signInError = subscription.signInError,
            actionBusy = subscription.actionBusy,
            deviceUsername = subscription.deviceUsername,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ShowUiState())

    init {
        load(initial = true)
        viewModelScope.launch(Dispatchers.IO) {
            sessions.ensureLoaded()
            val username = sessions.current?.username.orEmpty()
            subscription.update { it.copy(deviceUsername = username) }
        }
        viewModelScope.launch {
            subscriptions.webSessionState.collect { web ->
                subscription.update { it.copy(webSession = web) }
            }
        }
        viewModelScope.launch {
            subscriptions.refreshes.collect { load(initial = false) }
        }
    }

    fun refresh() = load(initial = false)

    /** Plays [episode]: from the server's file, downloading it first when it hasn't got it yet. */
    fun play(episode: PodcastEpisode) {
        val state = uiState.value
        val show = state.show ?: return
        if (state.currentEpisodeId == episode.id) {
            player.togglePlayPause()
            return
        }
        viewModelScope.launch {
            val ready = if (episode.isDownloaded) episode else fetchFile(episode) ?: return@launch
            player.playEpisode(ready, show)
        }
    }

    /** Has the server download [episode] without playing it. */
    fun download(episode: PodcastEpisode) {
        viewModelScope.launch { fetchFile(episode) }
    }

    fun setPlayed(episode: PodcastEpisode, played: Boolean) {
        viewModelScope.launch {
            if (podcasts.setPlayed(episode.id, played) is ServerResult.Unreachable) {
                messageChannel.send(ShowMessage.Unreachable)
            }
        }
    }

    /** Unsubscribes, asking for the web-session password first when needed. */
    fun unsubscribe(keepFiles: Boolean) {
        requireWebSession(PendingAction.Unsubscribe(keepFiles))
    }

    /** Edits the show's subscription, asking for the web-session password first when needed. */
    fun edit(retention: Int?, intervalMinutes: Int?, enabled: Boolean?) {
        requireWebSession(PendingAction.Edit(retention, intervalMinutes, enabled))
    }

    fun signIn(username: String, password: String) {
        if (subscription.value.signingIn) return
        subscription.update { it.copy(signingIn = true, signInError = null) }
        viewModelScope.launch {
            when (val result = subscriptions.signIn(username, password)) {
                SignInResult.Success -> {
                    subscription.update {
                        it.copy(signingIn = false, signInVisible = false, signInError = null)
                    }
                    pendingAction?.let { run(it) }
                }

                SignInResult.WrongPassword -> failSignIn(SignInError.WrongPassword)

                is SignInResult.RateLimited -> failSignIn(SignInError.RateLimited(result.retryAfterSeconds))

                SignInResult.SignInDisabled -> failSignIn(SignInError.Disabled)

                else -> failSignIn(SignInError.Failed)
            }
        }
    }

    fun dismissSignIn() {
        pendingAction = null
        subscription.update { it.copy(signInVisible = false, signInError = null) }
    }

    fun clearSignInError() {
        subscription.update { it.copy(signInError = null) }
    }

    private fun requireWebSession(action: PendingAction) {
        if (subscription.value.webSession is WebSessionState.SignedIn) {
            viewModelScope.launch { run(action) }
        } else {
            pendingAction = action
            subscription.update { it.copy(signInVisible = true, signInError = null) }
        }
    }

    private suspend fun run(action: PendingAction) {
        pendingAction = null
        subscription.update { it.copy(actionBusy = true) }
        val result = when (action) {
            is PendingAction.Unsubscribe -> subscriptions.unsubscribe(showId, action.keepFiles).map { }

            is PendingAction.Edit -> subscriptions.edit(
                showId,
                action.retention,
                action.intervalMinutes,
                action.enabled,
            ).map {
            }
        }
        subscription.update { it.copy(actionBusy = false) }
        when (result) {
            is ServerResult.Ok -> {
                messageChannel.send(
                    when (action) {
                        is PendingAction.Unsubscribe -> ShowMessage.Unsubscribed
                        is PendingAction.Edit -> ShowMessage.Edited
                    },
                )
                if (action is PendingAction.Edit) load(initial = false)
            }

            ServerResult.WebSessionExpired -> {
                subscription.update { it.copy(signInVisible = true) }
            }

            ServerResult.Unreachable -> messageChannel.send(ShowMessage.Unreachable)

            else -> messageChannel.send(ShowMessage.ActionFailed)
        }
    }

    private fun failSignIn(error: SignInError) {
        subscription.update { it.copy(signingIn = false, signInVisible = true, signInError = error) }
    }

    private suspend fun fetchFile(episode: PodcastEpisode): PodcastEpisode? {
        busy.update { it + episode.id }
        val result = podcasts.download(episode.id)
        busy.update { it - episode.id }
        return when (result) {
            is ServerResult.Ok -> result.value

            ServerResult.Unreachable -> {
                messageChannel.send(ShowMessage.Unreachable)
                null
            }

            else -> {
                messageChannel.send(ShowMessage.DownloadFailed(episode.title))
                null
            }
        }
    }

    private fun load(initial: Boolean) {
        fetched.update { if (initial) Fetched() else Fetched(false, true, it.show, it.episodes, it.error) }
        viewModelScope.launch {
            val result = podcasts.episodes(showId)
            fetched.update {
                val ok = (result as? ServerResult.Ok)?.value
                Fetched(
                    loading = false,
                    show = ok?.show ?: it.show,
                    episodes = ok?.episodes ?: it.episodes,
                    error = result.loadError(),
                )
            }
        }
    }

    private fun <T> ServerResult<T>.map(transform: (T) -> Unit): ServerResult<Unit> = when (this) {
        is ServerResult.Ok -> {
            transform(value)
            ServerResult.Ok(Unit)
        }

        ServerResult.Unreachable -> ServerResult.Unreachable

        is ServerResult.Failed -> this

        ServerResult.WebSessionExpired -> ServerResult.WebSessionExpired

        is ServerResult.RateLimited -> this

        ServerResult.AlreadySubscribed -> ServerResult.AlreadySubscribed
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
