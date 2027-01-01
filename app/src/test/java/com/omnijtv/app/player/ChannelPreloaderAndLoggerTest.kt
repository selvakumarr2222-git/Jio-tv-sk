package com.omnijtv.app.player

import com.omnijtv.app.core.util.OmniDiagnosticsLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelPreloaderAndLoggerTest {

    @Test
    fun `skips single-viewer credentialed IPTV URLs while allowing normal JioTV and public HLS URLs`() {
        assertTrue(ChannelPreloader.canSafelyPreload("http://127.0.0.1:5001/live/143.m3u8"))
        assertTrue(ChannelPreloader.canSafelyPreload("https://cdn.example.com/tamil/sun_tv/index.m3u8"))
        assertFalse(ChannelPreloader.canSafelyPreload("http://iptv.example.com/get.php?username=alice&password=secret"))
        assertFalse(ChannelPreloader.canSafelyPreload("http://iptv.example.com/live/alice/secret/12345.m3u8"))
        assertFalse(ChannelPreloader.canSafelyPreload("rtsp://cam.example.com/stream"))
    }

    @Test
    fun `diagnostics logger redacts URL tokens passwords and cookies`() {
        val raw = "GET https://cdn.example.com/live.m3u8?token=abc123&hdnea=st=9~hmac=xyz&password=mypass"
        val safe = OmniDiagnosticsLogger.redactSecrets(raw)
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("mypass"))
        assertTrue(safe.contains("token=<redacted>"))
        assertTrue(safe.contains("password=<redacted>"))

        OmniDiagnosticsLogger.enabled = true
        OmniDiagnosticsLogger.clear()
        OmniDiagnosticsLogger.log("TEST", raw)
        val last = OmniDiagnosticsLogger.getRecentLines().last()
        assertFalse(last.contains("abc123"))
        assertEquals(true, last.contains("[TEST]"))
    }
}
