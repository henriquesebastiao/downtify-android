package com.henriquesebastiao.downtify.feature.devices

import androidx.media3.exoplayer.ExoPlayer
import com.henriquesebastiao.downtify.core.data.devices.DevicesRepository
import com.henriquesebastiao.downtify.core.model.LeadResult
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncGroup
import com.henriquesebastiao.downtify.core.model.SyncMember
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.player.PlayerController
import com.henriquesebastiao.downtify.core.player.PlayerEvent
import com.henriquesebastiao.downtify.core.player.PlayerState
import com.henriquesebastiao.downtify.core.player.sync.RemoteView
import com.henriquesebastiao.downtify.core.player.sync.SyncEngine
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private val song = SyncedSong("t1", "a.flac", "Midnight City", "M83", "Hurry Up", 243.0)

private class Call(val id: String, val action: RemoteAction, val level: Float?)

private class FakeDevices : DevicesRepository {
    override val sessions = MutableStateFlow<List<PlaybackSession>>(emptyList())
    override val present = MutableStateFlow<List<PresenceDevice>>(emptyList())
    override val group = MutableStateFlow<SyncGroup?>(null)
    override val selfId = MutableStateFlow<String?>("me:1")
    override val liveEvents: SharedFlow<PlaybackLiveEvent> = MutableSharedFlow()
    var refreshed = 0
    var transferOk = true
    val transfers = mutableListOf<String>()
    val commands = mutableListOf<Call>()
    val outputs = mutableListOf<List<String>?>()
    val left = mutableListOf<String>()

    override suspend fun refresh() {
        refreshed++
    }

    override suspend fun transfer(sessionId: String): Boolean {
        transfers += sessionId
        return transferOk
    }

    override suspend fun command(
        sessionId: String,
        action: RemoteAction,
        positionSeconds: Double?,
        queue: QueueRef?,
        level: Float?,
    ): Boolean {
        commands += Call(sessionId, action, level)
        return true
    }

    override suspend fun startSync(leaderId: String, memberIds: List<String>) = true

    override suspend fun leave(id: String): Boolean {
        left += id
        return true
    }

    override suspend fun endSync() = true

    override suspend fun lead(id: String, take: Boolean, claim: Boolean) = LeadResult.Granted

    override suspend fun setOutput(ids: List<String>?): Boolean {
        outputs += ids
        return true
    }

    override fun announcePresence(volume: Float?) = Unit

    override fun sendLeaderState(state: SyncState) = true

    override fun sendClockPing(t0: Double) = true

    override fun dispatch(event: PlaybackLiveEvent) = Unit

    override fun onSocketOpened() = Unit
}

private class FakeEngine : SyncEngine {
    override val remoteView = MutableStateFlow<RemoteView?>(null)

    override val events = MutableSharedFlow<PlayerEvent>()

    override fun attach(player: ExoPlayer) = Unit

    override fun detach() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModelTest {
    private val devices = FakeDevices()
    private val engine = FakeEngine()
    private val player = mockk<PlayerController>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { player.volume } returns MutableStateFlow(0.8f)
        every { player.state } returns MutableStateFlow(PlayerState())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = DevicesViewModel(devices, player, engine)

    private fun session(id: String, client: String, paused: Boolean = false, volume: Float? = null) = PlaybackSession(
        id,
        id.substringAfter(
            ':',
        ),
        client, song, paused, 12.0, volume, QueueRef(listOf(song), 0), false,
    )

    private suspend fun DevicesViewModel.state() = uiState.first { it.loaded }

    @Test
    fun refreshesOnOpeningThenIsLoaded() = runTest {
        val vm = viewModel()
        assertEquals(1, devices.refreshed)
        assertTrue(vm.state().empty)
    }

    @Test
    fun mergesSessionsAndPresencesByIdAndNamesThem() = runTest {
        devices.sessions.value = listOf(session("a:1", "Pixel 8", volume = 0.5f))
        devices.present.value = listOf(
            PresenceDevice("a:1", "1", true, "Label A", 0.9f),
            PresenceDevice("b:2", "2", true, "Kitchen", null),
            PresenceDevice("c:3", "3", true, "", null),
            PresenceDevice("me:1", "1", true, "Me", null),
        )
        val rows = viewModel().state().devices
        assertEquals(listOf("a:1", "b:2", "c:3"), rows.map { it.id })
        assertEquals("Pixel 8", rows[0].name)
        assertEquals(0.5f, rows[0].volume)
        assertTrue(rows[0].hasSession)
        assertEquals("Kitchen", rows[1].name)
        assertFalse(rows[1].hasSession)
        assertEquals("", rows[2].name)
        assertNull(rows[2].volume)
    }

    @Test
    fun continueHereLoadsTheQueueThenTransfers() = runTest {
        devices.sessions.value = listOf(session("a:1", "Pixel 8"))
        val vm = viewModel()
        vm.continueHere("a:1")
        verify { player.loadQueue(QueueRef(listOf(song), 0), 12.0) }
        assertEquals(listOf("a:1"), devices.transfers)
        assertFalse(vm.state().failed)
    }

    @Test
    fun aRefusedTransferIsReportedOnce() = runTest {
        devices.sessions.value = listOf(session("a:1", "Pixel 8"))
        devices.transferOk = false
        val vm = viewModel()
        vm.continueHere("a:1")
        assertTrue(vm.state().failed)
        vm.dismissFailed()
        assertFalse(vm.state().failed)
    }

    @Test
    fun theRemoteSendsCommandsToTheDevice() = runTest {
        val vm = viewModel()
        vm.togglePlay("a:1", playing = true)
        vm.togglePlay("a:1", playing = false)
        vm.next("a:1")
        vm.previous("a:1")
        vm.setVolume("a:1", 0.3f)
        assertEquals(
            listOf(
                RemoteAction.Pause,
                RemoteAction.Play,
                RemoteAction.Next,
                RemoteAction.Previous,
                RemoteAction.Volume,
            ),
            devices.commands.map { it.action },
        )
        assertEquals(0.3f, devices.commands.last().level)
    }

    @Test
    fun groupOutputsAndLeaving() = runTest {
        devices.group.value =
            SyncGroup("g", SyncMember("a:1", "1"), listOf(SyncMember("a:1", "1"), SyncMember("me:1", "1", false)))
        val vm = viewModel()
        vm.playHere()
        vm.playThere("a:1")
        vm.playOnAll()
        vm.leaveGroup()
        assertEquals(listOf(listOf("me:1"), listOf("a:1"), null), devices.outputs)
        assertEquals(listOf("me:1"), devices.left)
        assertTrue(vm.state().inGroup)
    }

    @Test
    fun aMuteMemberIsMarked() = runTest {
        devices.present.value = listOf(PresenceDevice("a:1", "1", true, "Living room", null))
        devices.group.value =
            SyncGroup("g", SyncMember("me:1", "1"), listOf(SyncMember("me:1", "1"), SyncMember("a:1", "1", false)))
        val state = viewModel().state()
        assertTrue(state.devices.single().silent)
        assertTrue(state.onlyHere)
        assertFalse(state.onAll)
    }

    @Test
    fun theLeaderNameShowsWhileFollowingSilently() = runTest {
        engine.remoteView.value = RemoteView(song, 5.0, true, "Living room")
        assertEquals("Living room", viewModel().state().remoteLeader)
    }
}
