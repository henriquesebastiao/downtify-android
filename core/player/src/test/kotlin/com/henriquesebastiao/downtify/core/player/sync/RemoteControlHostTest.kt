package com.henriquesebastiao.downtify.core.player.sync

import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import app.cash.turbine.test
import com.henriquesebastiao.downtify.core.data.devices.DevicesRepository
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.LibrarySnapshot
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.RemoteCommand
import com.henriquesebastiao.downtify.core.model.SyncRole
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.player.PlayerEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemoteControlHostTest {
    private val me = "this-install"
    private val live = MutableSharedFlow<PlaybackLiveEvent>(extraBufferCapacity = 16)
    private val volume = MutableStateFlow(1f)
    private val devices = mockk<DevicesRepository>(relaxed = true).also { every { it.liveEvents } returns live }
    private val settings = mockk<SettingsRepository>(relaxed = true).also {
        every { it.playerVolume } returns volume
        coEvery { it.clientId() } returns me
        coEvery { it.setPlayerVolume(any()) } coAnswers { volume.value = firstArg() }
    }
    private val library = mockk<LibraryRepository>().also {
        every { it.library } returns MutableStateFlow(LibrarySnapshot(listOf(track("a"), track("b"), track("c"))))
    }
    private val sessions = mockk<SessionStore>().also {
        every { it.current } returns Session("https://fixture.test", "server", "Test", "device", "fixture")
    }
    private val gate = FakeGate()
    private var reports = 0
    private lateinit var player: ExoPlayer
    private lateinit var host: RemoteControlHostImpl
    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())

    @Before
    fun setUp() {
        player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).setLooper(Looper.getMainLooper()).build()
        host = RemoteControlHostImpl(devices, settings, library, sessions, gate, scope, UnconfinedTestDispatcher())
        host.attach(player) { reports++ }
    }

    @After
    fun tearDown() {
        host.detach()
        player.release()
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun `load replaces the queue and starts at the index and position`() = runTest {
        val queue = QueueRef(listOf(song("a"), song("zzz"), song("b"), song("c")), index = 2)
        live.emit(command(RemoteAction.Load, position = 42.5, queue = queue))

        assertEquals(listOf("a", "b", "c"), (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId })
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(42_500L, player.currentPosition)
        assertTrue(player.playWhenReady)
        assertEquals(1, reports)
    }

    @Test
    fun `volume in range is applied and kept, out of range is ignored`() = runTest {
        live.emit(command(RemoteAction.Volume, level = 0.4f))
        assertEquals(0.4f, player.volume, 0.001f)
        assertEquals(0.4f, volume.value, 0.001f)

        live.emit(command(RemoteAction.Volume, level = 1.5f))
        live.emit(command(RemoteAction.Volume, level = -0.1f))
        live.emit(command(RemoteAction.Volume, level = Float.NaN))
        live.emit(command(RemoteAction.Volume, level = null))
        assertEquals(0.4f, player.volume, 0.001f)
        assertEquals(0.4f, volume.value, 0.001f)
    }

    @Test
    fun `the saved volume is applied when attached and on every change`() = runTest {
        volume.value = 0.25f
        assertEquals(0.25f, player.volume, 0.001f)
    }

    @Test
    fun `a command for another player does nothing`() = runTest {
        live.emit(command(RemoteAction.Volume, level = 0.1f, player = "someone-else"))
        live.emit(command(RemoteAction.Load, queue = QueueRef(listOf(song("a")), 0), player = "someone-else"))

        assertEquals(1f, player.volume, 0.001f)
        assertEquals(0, player.mediaItemCount)
        assertEquals(0, reports)
    }

    @Test
    fun `a follower relays transport commands to the leader but keeps the volume`() = runTest {
        gate.role.value = SyncRole.Follower
        live.emit(command(RemoteAction.Load, position = 3.0, queue = QueueRef(listOf(song("a")), 0)))
        assertEquals(0, player.mediaItemCount)
        assertEquals(listOf(Triple(RemoteAction.Load, 3.0, 1)), gate.relayed.map { Triple(it.first, it.second, 1) })

        live.emit(command(RemoteAction.Volume, level = 0.3f))
        assertEquals(0.3f, player.volume, 0.001f)
        assertEquals(1, gate.relayed.size)
    }

    @Test
    fun `a follower the gate cannot relay for runs the command here`() = runTest {
        gate.role.value = SyncRole.Follower
        gate.relays = false
        live.emit(command(RemoteAction.Load, queue = QueueRef(listOf(song("b")), 0)))
        assertEquals(1, player.mediaItemCount)
    }

    @Test
    fun `a transfer away pauses and says who took over`() = runTest {
        player.playWhenReady = true
        host.events.test {
            live.emit(PlaybackLiveEvent.Transferred("dev:$me", me, "Pixel 9"))
            assertEquals(PlayerEvent.HandedOver("Pixel 9"), awaitItem())
        }
        assertFalse(player.playWhenReady)
        assertEquals(1, reports)
    }

    @Test
    fun `a transfer for another player is ignored`() = runTest {
        player.playWhenReady = true
        live.emit(PlaybackLiveEvent.Transferred("dev:other", "other", "Pixel 9"))
        assertTrue(player.playWhenReady)
        coVerify(exactly = 0) { devices.refresh() }
    }

    private fun command(
        action: RemoteAction,
        position: Double? = null,
        queue: QueueRef? = null,
        level: Float? = null,
        player: String = me,
    ) = PlaybackLiveEvent.Command("dev:$player", player, RemoteCommand(action, "Web", position, queue, level))

    private fun song(id: String) = SyncedSong(id, "$id.flac", id, "Artist", "Album", 120.0)

    private fun track(id: String) = Track(
        id, "$id.flac", id, "Artist", listOf("Artist"), "Album", "Artist",
        "album", "artist", 1, "2026", 120.0, "flac", 0, 44100, 2, 100, 0, false, emptyList(),
    )

    private class FakeGate : SyncGate {
        override val role = MutableStateFlow(SyncRole.None)
        var relays = true
        val relayed = mutableListOf<Triple<RemoteAction, Double?, QueueRef?>>()

        override suspend fun relayToLeader(action: RemoteAction, positionSeconds: Double?, queue: QueueRef?): Boolean {
            if (role.value != SyncRole.Follower || !relays) return false
            relayed += Triple(action, positionSeconds, queue)
            return true
        }
    }
}
