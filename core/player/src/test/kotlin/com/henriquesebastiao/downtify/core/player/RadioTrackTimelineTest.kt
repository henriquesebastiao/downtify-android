package com.henriquesebastiao.downtify.core.player

import com.henriquesebastiao.downtify.core.network.dto.RadioStatusDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioTrackTimelineTest {
    @Test
    fun repeatedStatusDoesNotPostponeArtworkAndClockDoesNotRunDuringABufferStall() {
        val subject = RadioTrackTimeline()
        val track = RadioStatusDto(trackId = "b", title = "Techno", trackStartedAt = 30)
        subject.offer(track, position = 12_000, waitMs = 22_000)
        subject.offer(track, position = 18_000, waitMs = 22_000)
        assertNull(subject.advance(18_000))
        assertNull(subject.advance(33_999))
        assertEquals(track, subject.advance(34_000))
        assertNull(subject.advance(34_000))
    }

    @Test
    fun aReconnectStartsWithAnEmptyTimelineAndLegacyServersStillWork() {
        val firstConnection = RadioTrackTimeline()
        val old = RadioStatusDto(trackId = "a", title = "Calme")
        val fresh = RadioStatusDto(trackId = "b", title = "Techno")
        firstConnection.offer(old, 0, 9000)
        val newConnection = RadioTrackTimeline()
        newConnection.offer(fresh, 0, 0)
        assertEquals(fresh, newConnection.advance(0))
        assertNull(newConnection.advance(9000))
    }
}
