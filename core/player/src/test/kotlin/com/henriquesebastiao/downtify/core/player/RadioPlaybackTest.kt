package com.henriquesebastiao.downtify.core.player

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.henriquesebastiao.downtify.core.data.radio.RadioRepository
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RadioPlaybackTest {
    private val fixtureSession = Session("https://fixture.test/prefix", "server", "Test", "device", "fixture")
    private val sessions = mockk<SessionStore> { every { current } returns fixtureSession }
    private val repository = mockk<RadioRepository>(relaxed = true)
    private fun player() = ExoPlayer.Builder(RuntimeEnvironment.getApplication())
        .setLooper(Looper.getMainLooper())
        .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { ByteArrayDataSource(ByteArray(16)) }))
        .build()
    private fun item(id: String) = MediaItem.Builder().setMediaId(id).setUri("https://fixture.test/" + id).build()

    @Test fun `radio restores the original queue position and settings paused`() = runTest {
        val player = player()
        val radio = RadioPlayback(player, repository, sessions, backgroundScope)
        try {
            player.setMediaItems(listOf(item("a"), item("b")), 1, 12345)
            player.shuffleModeEnabled = true
            player.repeatMode = Player.REPEAT_MODE_ALL
            player.setPlaybackSpeed(1.2f)
            radio.start()
            assertEquals(RadioItems.ID, player.currentMediaItem?.mediaId)
            radio.stop()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf("a", "b"), (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId })
            assertEquals(1, player.currentMediaItemIndex)
            assertEquals(12345L, player.currentPosition)
            assertTrue(player.shuffleModeEnabled)
            assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
            assertEquals(1.2f, player.playbackParameters.speed)
            assertFalse(player.playWhenReady)
        } finally {
            radio.close()
            player.release()
        }
    }

    @Test fun `a failed preparation leaves the regular queue untouched`() = runTest {
        coEvery { repository.prepare() } throws IOException("offline")
        val player = player()
        val radio = RadioPlayback(player, repository, sessions, backgroundScope)
        try {
            player.setMediaItem(item("a"), 6000)
            try {
                radio.start()
                error("Expected preparation failure")
            } catch (_: IOException) { }
            assertEquals("a", player.currentMediaItem?.mediaId)
            assertEquals(6000L, player.currentPosition)
        } finally {
            radio.close()
            player.release()
        }
    }

    @Test fun `stopping during preparation cannot start audio later`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { repository.prepare() } coAnswers { gate.await() }
        val player = player()
        val radio = RadioPlayback(player, repository, sessions, backgroundScope)
        try {
            player.setMediaItem(item("a"))
            val pending = launch { radio.start() }
            yield()
            radio.stop()
            gate.complete(Unit)
            pending.join()
            assertEquals("a", player.currentMediaItem?.mediaId)
            assertFalse(player.playWhenReady)
        } finally {
            radio.close()
            player.release()
        }
    }

    @Test fun `radio addresses reject external paths and preserve proxy prefixes`() {
        assertEquals("https://fixture.test/prefix/api/v1/radio/stream", RadioItems.url(fixtureSession.baseUrl))
        assertEquals(
            null,
            RadioItems.item(
                com.henriquesebastiao.downtify.core.model.RadioStation(coverId = "../secret"),
                fixtureSession.baseUrl,
            ).mediaMetadata.artworkUri,
        )
    }
}
