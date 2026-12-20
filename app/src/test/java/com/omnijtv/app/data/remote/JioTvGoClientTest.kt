package com.omnijtv.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JioTvGoClientTest {

    @Test
    fun `normalizeJioNumber prepends +91 country code for valid 10 or 12 digit numbers`() {
        assertEquals("+919876543210", JioTvGoClient.normalizeJioNumber("9876543210"))
        assertEquals("+919876543210", JioTvGoClient.normalizeJioNumber("+91 98765 43210"))
        assertEquals("+919876543210", JioTvGoClient.normalizeJioNumber("919876543210"))
        assertNull(JioTvGoClient.normalizeJioNumber("12345"))
    }
}
