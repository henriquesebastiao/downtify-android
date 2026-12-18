package com.henriquesebastiao.downtify.feature.support

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatPriceTest {
    @Test
    fun `a price is written as the phone writes money`() {
        assertEquals("$1.29", formatPrice(1.29, "USD", Locale.US))
        assertEquals("1,29\u00a0€", formatPrice(1.29, "EUR", Locale.forLanguageTag("es-ES")))
    }

    @Test
    fun `no price, no currency or an unknown code`() {
        assertNull(formatPrice(0.0, "USD", Locale.US))
        assertNull(formatPrice(1.0, "", Locale.US))
        assertEquals("1.0 XYZ1", formatPrice(1.0, "XYZ1", Locale.US))
    }
}
