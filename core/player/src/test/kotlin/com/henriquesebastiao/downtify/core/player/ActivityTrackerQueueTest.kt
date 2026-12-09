package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.FlagSet
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.henriquesebastiao.downtify.core.data.activity.PlaybackActivityReporter
import com.henriquesebastiao.downtify.core.data.activity.PlaybackActivityState
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.SyncRole
import com.henriquesebastiao.downtify.core.player.sync.SyncGate
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityTrackerQueueTest {
    private val reporter = mockk<PlaybackActivityReporter>(relaxed = true)
    private val scope = TestScope(UnconfinedTestDispatcher())
    private var inGroup = false
    private val gate = object : SyncGate {
        override val role = kotlinx.coroutines.flow.MutableStateFlow(SyncRole.None)
        override val inGroup: Boolean get() = this@ActivityTrackerQueueTest.inGroup

        override suspend fun relayToLeader(
            action: com.henriquesebastiao.downtify.core.model.RemoteAction,
            positionSeconds: Double?,
            queue: QueueRef?,
        ) = false
    }

    private var ids = listOf("a", "b")
    private var index = 0
    private var state = Player.STATE_READY
    private var playWhenReady = true
    private val player = mockk<Player>(relaxed = true).also { p ->
        every { p.currentMediaItem } answers { ids.getOrNull(index)?.let(::item) }
        every { p.mediaItemCount } answers { ids.size }
        every { p.getMediaItemAt(any()) } answers { item(ids[firstArg()]) }
        every { p.currentMediaItemIndex } answers { index }
        every { p.playbackState } answers { state }
        every { p.playWhenReady } answers { playWhenReady }
        every { p.mediaMetadata } answers { MediaMetadata.EMPTY }
        every { p.duration } returns 120_000L
        every { p.currentPosition } returns 5_000L
        every { p.volume } returns 0.5f
    }
    private val tracker = ActivityTracker(player, reporter, scope, gate)

    private fun item(id: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle("T $id").build()).build()

    private fun events(vararg flags: Int) = Player.Events(FlagSet.Builder().addAll(*flags).build())

    @Test
    fun `the queue goes with a change of song or queue, not with heartbeats`() {
        tracker.start()
        coVerify(exactly = 1) {
            reporter.report(PlaybackActivityState.Playing, any(), any(), match { it?.items?.size == 2 }, 0.5f)
        }

        scope.advanceTimeBy(30_001)
        scope.advanceTimeBy(30_000)
        coVerify(exactly = 2) { reporter.report(PlaybackActivityState.Playing, any(), any(), isNull(), 0.5f) }

        index = 1
        tracker.onEvents(player, events(Player.EVENT_MEDIA_ITEM_TRANSITION))
        coVerify(exactly = 1) {
            reporter.report(PlaybackActivityState.Playing, any(), any(), match { it?.index == 1 }, 0.5f)
        }

        ids = listOf("a", "b", "c")
        tracker.onEvents(player, events(Player.EVENT_TIMELINE_CHANGED))
        coVerify(exactly = 1) {
            reporter.report(PlaybackActivityState.Playing, any(), any(), match { it?.items?.size == 3 }, 0.5f)
        }
        tracker.stop()
    }

    @Test
    fun `reportNow reports again without a queue when nothing changed`() {
        tracker.start()
        tracker.reportNow()
        coVerify(exactly = 2) { reporter.report(PlaybackActivityState.Playing, any(), any(), any(), 0.5f) }
        coVerify(exactly = 1) { reporter.report(any(), any(), any(), isNull(), any()) }
        tracker.stop()
    }

    @Test
    fun `no stopped while in a group, a stopped when not`() {
        tracker.start()
        inGroup = true
        state = Player.STATE_ENDED
        tracker.onEvents(player, events(Player.EVENT_PLAYBACK_STATE_CHANGED))
        coVerify(exactly = 0) { reporter.report(PlaybackActivityState.Stopped, any(), any(), any(), any()) }

        inGroup = false
        state = Player.STATE_READY
        tracker.onEvents(player, events(Player.EVENT_PLAYBACK_STATE_CHANGED))
        state = Player.STATE_ENDED
        tracker.onEvents(player, events(Player.EVENT_PLAYBACK_STATE_CHANGED))
        coVerify(exactly = 1) { reporter.report(PlaybackActivityState.Stopped, any(), any(), any(), any()) }
        tracker.stop()
    }

    @Test
    fun `the queue sent is the current one`() {
        tracker.start()
        val queue = QueueMapping.currentQueue(player, null)
        assertNotNull(queue)
        assertEquals(listOf("a", "b"), queue!!.items.map { it.trackId })
        assertNull(QueueMapping.currentQueue(mockk(relaxed = true), null))
    }
}
