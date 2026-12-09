package com.henriquesebastiao.downtify.core.data.devices

import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.LeadResult
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.PlaybackSyncApi
import com.henriquesebastiao.downtify.core.network.dto.CommandRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncLeadRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncLeaveRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncOutputRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncStartRequest
import com.henriquesebastiao.downtify.core.network.dto.TransferRequest
import com.henriquesebastiao.downtify.core.network.live.LiveUpdatesClient
import com.henriquesebastiao.downtify.core.network.live.PlaybackFrames
import com.henriquesebastiao.downtify.core.network.live.toDto
import com.henriquesebastiao.downtify.core.network.live.toModel
import com.henriquesebastiao.downtify.core.network.live.wireName
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import retrofit2.Response

/**
 * The account's other players, who is connected and the synchronized group: the `/api/playback` routes plus
 * the playback frames of the WebSocket. A server before this feature, or without accounts, answers 404 and
 * stays silent (empty state); a network error is never raised.
 */
@Suppress("TooManyFunctions", "LongParameterList", "SwallowedException")
@Singleton
class DevicesRepositoryImpl internal constructor(
    private val apiProvider: () -> PlaybackSyncApi?,
    private val sendFrame: (String) -> Boolean,
    private val clientIdProvider: suspend () -> String,
    private val volume: StateFlow<Float>,
    private val syncAuto: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    private val presenceIntervalMs: Long = PRESENCE_INTERVAL_MS,
) : DevicesRepository {
    @Inject
    constructor(
        sessions: SessionStore,
        apis: ApiFactory,
        live: LiveUpdatesClient,
        settings: SettingsRepository,
        @ApplicationScope scope: CoroutineScope,
    ) : this(
        apiProvider = { sessions.current?.let { apis.createPlayback(it.baseUrl) } },
        sendFrame = live::send,
        clientIdProvider = settings::clientId,
        volume = settings.playerVolume,
        syncAuto = settings.syncAuto,
        scope = scope,
    )

    private val sessionsState = MutableStateFlow<List<PlaybackSession>>(emptyList())
    private val presentState = MutableStateFlow<List<PresenceDevice>>(emptyList())
    private val groupState = MutableStateFlow<SyncGroup?>(null)
    private val selfState = MutableStateFlow<String?>(null)
    private val events = MutableSharedFlow<PlaybackLiveEvent>(extraBufferCapacity = EVENT_BUFFER)

    @Volatile
    private var clientId: String? = null

    @Volatile
    private var presenceLoop: Job? = null

    override val sessions: StateFlow<List<PlaybackSession>> = sessionsState.asStateFlow()
    override val present: StateFlow<List<PresenceDevice>> = presentState.asStateFlow()
    override val group: StateFlow<SyncGroup?> = groupState.asStateFlow()

    /** This install's presence id: the `presence` entry whose `player` is our client id. */
    override val selfId: StateFlow<String?> = selfState.asStateFlow()
    override val liveEvents: SharedFlow<PlaybackLiveEvent> = events.asSharedFlow()

    init {
        scope.launch {
            clientId = clientIdProvider()
            selfState.value = selfOf(presentState.value)
        }
        // The first value of each is sent when the socket opens; later ones tell the server at once.
        scope.launch { syncAuto.drop(1).collect { announce() } }
        scope.launch { volumeChanges().collect { announce() } }
    }

    @OptIn(FlowPreview::class)
    private fun volumeChanges() = volume.drop(1).debounce(VOLUME_DEBOUNCE_MS)

    private fun selfOf(devices: List<PresenceDevice>): String? {
        val me = clientId ?: return null
        return devices.firstOrNull { it.player == me }?.id
    }

    // ---- REST ----

    override suspend fun refresh() {
        val me = clientId ?: clientIdProvider().also { clientId = it }
        val api = apiProvider() ?: return
        quietly {
            val response = api.sessions(me)
            response.body()?.takeIf { response.isSuccessful }?.let { list ->
                sessionsState.value = list.map { it.toModel() }
            }
        }
        quietly {
            val response = api.getSync()
            if (response.isSuccessful) groupState.value = PlaybackFrames.group(response.body())
        }
    }

    override suspend fun transfer(sessionId: String): Boolean =
        call { it.transfer(TransferRequest(sessionId)).isSuccessful }

    override suspend fun command(
        sessionId: String,
        action: RemoteAction,
        positionSeconds: Double?,
        queue: QueueRef?,
        level: Float?,
    ): Boolean = call {
        it.command(CommandRequest(sessionId, action.wireName, positionSeconds, queue?.toDto(), level)).isSuccessful
    }

    override suspend fun startSync(leaderId: String, memberIds: List<String>): Boolean = call {
        it.postSync(SyncStartRequest(leaderId, memberIds)).takeGroup()
    }

    override suspend fun leave(id: String): Boolean = call { it.leave(SyncLeaveRequest(id)).takeGroup() }

    override suspend fun endSync(): Boolean = call {
        val ok = it.deleteSync().isSuccessful
        if (ok) groupState.value = null
        ok
    }

    override suspend fun lead(id: String, take: Boolean, claim: Boolean): LeadResult {
        val api = apiProvider() ?: return LeadResult.Failed
        return try {
            val response = api.lead(SyncLeadRequest(id, take.takeIf { it }, claim.takeIf { it }))
            when {
                response.isSuccessful -> LeadResult.Granted.also { response.takeGroup() }
                response.code() == HTTP_CONFLICT -> LeadResult.Refused
                else -> LeadResult.Failed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            LeadResult.Failed
        }
    }

    override suspend fun setOutput(ids: List<String>?): Boolean = call {
        val body = PlaybackFrames.outputRequest(ids)
        it.output(body).takeGroup()
    }

    /** Keeps the group a successful answer carries (JSON `null`: none); true when the call succeeded. */
    private fun Response<*>.takeGroup(): Boolean {
        if (isSuccessful) groupState.value = PlaybackFrames.group(body())
        return isSuccessful
    }

    private suspend fun call(block: suspend (PlaybackSyncApi) -> Boolean): Boolean {
        val api = apiProvider() ?: return false
        return try {
            block(api)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            false
        }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Offline: the state stays as it was.
        }
    }

    // ---- Socket ----

    override fun announcePresence(volume: Float?) {
        sendFrame(PlaybackFrames.presence(syncAuto.value, volume ?: this.volume.value))
    }

    private fun announce(): Boolean = sendFrame(PlaybackFrames.presence(syncAuto.value, volume.value))

    override fun sendLeaderState(state: SyncState): Boolean = sendFrame(PlaybackFrames.syncState(state))

    override fun sendClockPing(t0: Double): Boolean = sendFrame(PlaybackFrames.clockPing(t0))

    override fun onSocketOpened() {
        presenceLoop?.cancel()
        presenceLoop = scope.launch {
            launch { refresh() }
            // Presence now and every 30 s; a refused frame means the socket closed: the next opening restarts it.
            while (isActive && announce()) delay(presenceIntervalMs)
        }
    }

    override fun dispatch(event: PlaybackLiveEvent) {
        when (event) {
            is PlaybackLiveEvent.SessionUpdated -> sessionsState.update { merge(it, event.session) }

            is PlaybackLiveEvent.SessionStopped -> sessionsState.update { list ->
                list.filter { it.id != event.sessionId }
            }

            is PlaybackLiveEvent.Presence -> {
                presentState.value = event.devices
                selfState.value = selfOf(event.devices)
            }

            is PlaybackLiveEvent.Sync -> groupState.value = event.group

            is PlaybackLiveEvent.Transferred,
            is PlaybackLiveEvent.Command,
            is PlaybackLiveEvent.LeaderState,
            is PlaybackLiveEvent.ClockPong,
            -> Unit
        }
        events.tryEmit(event)
    }

    /** A `playback_state` frame has no queue and no `current`: keep the queue we had, compute `current`. */
    private fun merge(list: List<PlaybackSession>, incoming: PlaybackSession): List<PlaybackSession> {
        val known = list.firstOrNull { it.id == incoming.id }
        val session = incoming.copy(
            queue = incoming.queue ?: known?.queue,
            current = incoming.current || incoming.player == clientId,
        )
        return if (known == null) listOf(session) + list else list.map { if (it.id == session.id) session else it }
    }

    private companion object {
        const val PRESENCE_INTERVAL_MS = 30_000L
        const val VOLUME_DEBOUNCE_MS = 200L
        const val EVENT_BUFFER = 64
        const val HTTP_CONFLICT = 409
    }
}
