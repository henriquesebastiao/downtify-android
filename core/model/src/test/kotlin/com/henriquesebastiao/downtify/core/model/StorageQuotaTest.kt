package com.henriquesebastiao.downtify.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageQuotaTest {
    @Test
    fun `an account without a limit is never full`() {
        val quota = StorageQuota(used = 5_000_000_000, limit = null, remaining = null, exceeded = false)
        assertTrue(quota.unlimited)
        assertEquals(0f, quota.fraction)
        assertFalse(quota.nearlyFull)
    }

    @Test
    fun `a limited account fills up`() {
        val gb = 1_000_000_000L
        assertEquals(0.25f, StorageQuota(gb, 4 * gb, 3 * gb, false).fraction)
        assertTrue(StorageQuota(9 * gb, 10 * gb, gb, false).nearlyFull)
        // Over the limit (it was lowered): full, not past full.
        assertEquals(1f, StorageQuota(12 * gb, 10 * gb, 0, true).fraction)
    }
}
