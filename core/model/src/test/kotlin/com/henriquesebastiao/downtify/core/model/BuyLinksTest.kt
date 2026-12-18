package com.henriquesebastiao.downtify.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuyLinksTest {
    @Test
    fun `the heading names the song, else the album, else the artist`() {
        assertEquals("Roads · Portishead", BuyTarget("Portishead", title = "Roads").heading)
        assertEquals("Dummy · Portishead", BuyTarget("Portishead", album = "Dummy").heading)
        assertEquals("Portishead", BuyTarget("Portishead").heading)
    }

    @Test
    fun `only web links open`() {
        fun link(url: String) = BuyLink("x", "X", url, match = false, price = null, currency = "")
        assertTrue(link("https://bandcamp.com/search?q=a").opens)
        assertTrue(link("HTTP://example.com").opens)
        assertFalse(link("javascript:alert(1)").opens)
        assertFalse(link("").opens)
    }

    @Test
    fun `a website shows its host`() {
        val site = BuyLink(BuyLink.WEBSITE, "Official website", "https://www.portishead.co.uk/news?x=1", true, null, "")
        assertTrue(site.isWebsite)
        assertEquals("portishead.co.uk", site.host)
    }
}
