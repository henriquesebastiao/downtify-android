package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.RadioStatusDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioStatusDtoTest {
    @Test
    fun oldStatusCanOmitTimingAndNewStatusCanIncludeUnknownFields() {
        val old = NetworkJson.decodeFromString<RadioStatusDto>("""{"title":"Radio"}""")
        assertNull(old.transitionWaitMs)
        val current = NetworkJson.decodeFromString<RadioStatusDto>(
            """{"title":"Title","transition_wait_ms":19500,"track_started_at":100,"future":true}""",
        )
        assertEquals(19_500L, current.transitionWaitMs)
        assertEquals(100L, current.trackStartedAt)
    }
}
