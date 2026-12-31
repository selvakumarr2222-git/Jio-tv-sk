package com.omnijtv.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OmniLoadErrorHandlingPolicyTest {

    @Test
    fun `distinguishes Jio and local hosts from external IPTV hosts`() {
        assertTrue(OmniLoadErrorHandlingPolicy.isJioOrLocalHost("127.0.0.1"))
        assertTrue(OmniLoadErrorHandlingPolicy.isJioOrLocalHost("localhost"))
        assertTrue(OmniLoadErrorHandlingPolicy.isJioOrLocalHost("jiotvmbcod.cdn.jio.com"))
        assertTrue(OmniLoadErrorHandlingPolicy.isJioOrLocalHost("jiotvpllive.cdn.jio.com"))
        assertTrue(OmniLoadErrorHandlingPolicy.isJioOrLocalHost("192.168.1.25"))
        assertFalse(OmniLoadErrorHandlingPolicy.isJioOrLocalHost("live.example-iptv.net"))
    }

    @Test
    fun `fast-fails dead external manifests while preserving HD retry on Jio hosts`() {
        assertTrue(OmniLoadErrorHandlingPolicy.shouldFastFailExternalManifest("iptv.example.com", 404, isManifest = true))
        assertTrue(OmniLoadErrorHandlingPolicy.shouldFastFailExternalManifest("iptv.example.com", 502, isManifest = true))
        assertFalse(OmniLoadErrorHandlingPolicy.shouldFastFailExternalManifest("iptv.example.com", 404, isManifest = false))
        assertFalse(OmniLoadErrorHandlingPolicy.shouldFastFailExternalManifest("127.0.0.1", 404, isManifest = true))

        assertTrue(OmniLoadErrorHandlingPolicy.shouldRetryInsteadOfFallback("127.0.0.1", 403))
        assertTrue(OmniLoadErrorHandlingPolicy.shouldRetryInsteadOfFallback("jiotv.live.cdn.jio.com", 404))
        assertFalse(OmniLoadErrorHandlingPolicy.shouldRetryInsteadOfFallback("iptv.example.com", 403))
    }
}
