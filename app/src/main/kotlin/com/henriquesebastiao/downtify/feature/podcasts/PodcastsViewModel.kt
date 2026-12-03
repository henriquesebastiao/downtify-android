package com.henriquesebastiao.downtify.feature.podcasts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.podcasts.PodcastSubscriptionRepository
import com.henriquesebastiao.downtify.core.data.podcasts.PodcastsRepository
import com.henriquesebastiao.downtify.core.data.podcasts.SignInResult
import com.henriquesebastiao.downtify.core.data.podcasts.WebSessionState
import com.henriquesebastiao.downtify.core.model.PodcastShow
import com.henriquesebastiao.downtify.core.model.ResolvedShow
import com.henriquesebastiao.downtify.core.model.SearchResultShow
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.ui.common.LoadError
import com.henriquesebastiao.downtify.ui.common.loadError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PodcastsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val shows: List<PodcastShow> = emptyList(),
    val error: LoadError? = null,
    val addSheet: AddPodcastSheetState = AddPodcastSheetState(),
    val webSession: WebSessionState = WebSessionState.SignedOut,
    /** The account the device belongs to, prefilled into the sign-in form. */
    val deviceUsername: String = "",
)

/** The tabs in the add-podcast sheet. */
enum class AddPodcastTab { Search, Link }

/** What the add-podcast sheet shows. */
data class AddPodcastSheetState(
    val visible: Boolean = false,
    val tab: AddPodcastTab = AddPodcastTab.Search,
    val searchQuery: String = "",
    val searchResults: List<SearchResultShow> = emptyList(),
    val searching: Boolean = false,
    val linkText: String = "",
    val resolving: Boolean = false,
    val resolvedShow: ResolvedShow? = null,
    val signInVisible: Boolean = false,
    val signingIn: Boolean = false,
    val signInError: SignInError? = null,
    val subscribing: Boolean = false,
    val pendingSubscribe: ResolvedShow? = null,
)

/** Why a web-session sign-in failed. */
sealed interface SignInError {
    data object WrongPassword : SignInError
    data class RateLimited(val retryAfterSeconds: Int) : SignInError
    data object Disabled : SignInError
    data object Failed : SignInError
}

/** One-shot messages for the podcasts screen. */
sealed interface PodcastsMessage {
    data object Subscribed : PodcastsMessage
    data object AlreadySubscribed : PodcastsMessage
    data object SubscribeFailed : PodcastsMessage
    data object Unreachable : PodcastsMessage
}

/**
 * The shows the server is subscribed to, and adding a show: search or resolve a link,
 * sign in to the web session once, and subscribe.
 */
@HiltViewModel
class PodcastsViewModel @Inject constructor(
    private val podcasts: PodcastsRepository,
    private val subscriptions: PodcastSubscriptionRepository,
    private val sessions: SessionStore,
) : ViewModel() {
    private val state = MutableStateFlow(PodcastsUiState())
    val uiState: StateFlow<PodcastsUiState> = state.asStateFlow()

    private val messageChannel = Channel<PodcastsMessage>(Channel.BUFFERED)
    val messages: Flow<PodcastsMessage> = messageChannel.receiveAsFlow()

    init {
        load(initial = true)
        viewModelScope.launch(Dispatchers.IO) {
            sessions.ensureLoaded()
            val username = sessions.current?.username.orEmpty()
            state.update { it.copy(deviceUsername = username) }
        }
        viewModelScope.launch {
            subscriptions.webSessionState.collect { web ->
                state.update { it.copy(webSession = web) }
            }
        }
        viewModelScope.launch {
            subscriptions.refreshes.collect { load(initial = false) }
        }
    }

    fun refresh() = load(initial = false)

    fun openAddSheet() {
        state.update { it.copy(addSheet = AddPodcastSheetState(visible = true)) }
    }

    fun closeAddSheet() {
        state.update { it.copy(addSheet = AddPodcastSheetState()) }
    }

    fun selectTab(tab: AddPodcastTab) {
        state.update { it.copy(addSheet = it.addSheet.copy(tab = tab, signInError = null)) }
    }

    fun setSearchQuery(query: String) {
        state.update { it.copy(addSheet = it.addSheet.copy(searchQuery = query)) }
    }

    fun setLinkText(text: String) {
        state.update { it.copy(addSheet = it.addSheet.copy(linkText = text)) }
    }

    fun search() {
        val query = state.value.addSheet.searchQuery.trim()
        if (query.isEmpty()) return
        state.update { it.copy(addSheet = it.addSheet.copy(searching = true, searchResults = emptyList())) }
        viewModelScope.launch {
            val result = subscriptions.search(query)
            state.update {
                it.copy(
                    addSheet = it.addSheet.copy(
                        searching = false,
                        searchResults = (result as? ServerResult.Ok)?.value.orEmpty(),
                    ),
                )
            }
        }
    }

    fun resolve() {
        val link = state.value.addSheet.linkText.trim()
        if (link.isEmpty()) return
        state.update { it.copy(addSheet = it.addSheet.copy(resolving = true, resolvedShow = null)) }
        viewModelScope.launch {
            val result = subscriptions.resolve(link)
            state.update {
                it.copy(
                    addSheet = it.addSheet.copy(
                        resolving = false,
                        resolvedShow = (result as? ServerResult.Ok)?.value,
                    ),
                )
            }
        }
    }

    /** Subscribes to [show], asking for the password first when there is no web session. */
    fun subscribe(show: ResolvedShow) {
        val sheet = state.value.addSheet
        if (sheet.subscribing) return
        if (state.value.webSession is WebSessionState.SignedIn) {
            performSubscribe(show)
        } else {
            state.update {
                it.copy(addSheet = it.addSheet.copy(signInVisible = true, pendingSubscribe = show, signInError = null))
            }
        }
    }

    fun signIn(username: String, password: String) {
        if (state.value.addSheet.signingIn) return
        state.update { it.copy(addSheet = it.addSheet.copy(signingIn = true, signInError = null)) }
        viewModelScope.launch {
            when (val result = subscriptions.signIn(username, password)) {
                SignInResult.Success -> {
                    state.update {
                        it.copy(
                            addSheet = it.addSheet.copy(
                                signingIn = false,
                                signInVisible = false,
                                signInError = null,
                            ),
                        )
                    }
                    state.value.addSheet.pendingSubscribe?.let { performSubscribe(it) }
                }

                SignInResult.WrongPassword -> failSignIn(SignInError.WrongPassword)

                is SignInResult.RateLimited -> failSignIn(SignInError.RateLimited(result.retryAfterSeconds))

                SignInResult.SignInDisabled -> failSignIn(SignInError.Disabled)

                else -> failSignIn(SignInError.Failed)
            }
        }
    }

    fun dismissSignIn() {
        state.update { it.copy(addSheet = it.addSheet.copy(signInVisible = false, pendingSubscribe = null)) }
    }

    private fun failSignIn(error: SignInError) {
        state.update {
            it.copy(addSheet = it.addSheet.copy(signingIn = false, signInVisible = true, signInError = error))
        }
    }

    private fun performSubscribe(show: ResolvedShow) {
        state.update { it.copy(addSheet = it.addSheet.copy(subscribing = true, signInVisible = false)) }
        viewModelScope.launch {
            val result = subscriptions.subscribe(show)
            state.update {
                it.copy(
                    addSheet = it.addSheet.copy(
                        subscribing = false,
                        pendingSubscribe = null,
                        resolvedShow = if (result is ServerResult.Ok) null else it.addSheet.resolvedShow,
                    ),
                )
            }
            when (result) {
                is ServerResult.Ok -> {
                    messageChannel.send(PodcastsMessage.Subscribed)
                    state.update { it.copy(addSheet = AddPodcastSheetState()) }
                    load(initial = false)
                }

                ServerResult.AlreadySubscribed -> messageChannel.send(PodcastsMessage.AlreadySubscribed)

                ServerResult.Unreachable -> messageChannel.send(PodcastsMessage.Unreachable)

                else -> messageChannel.send(PodcastsMessage.SubscribeFailed)
            }
        }
    }

    fun clearSignInError() {
        state.update { it.copy(addSheet = it.addSheet.copy(signInError = null)) }
    }

    private fun load(initial: Boolean) {
        state.update { if (initial) it.copy(loading = true) else it.copy(refreshing = true) }
        viewModelScope.launch {
            val result = podcasts.shows()
            state.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    // Keep what was on screen when a refresh fails.
                    shows = (result as? ServerResult.Ok)?.value ?: it.shows,
                    error = result.loadError(),
                )
            }
        }
    }
}
