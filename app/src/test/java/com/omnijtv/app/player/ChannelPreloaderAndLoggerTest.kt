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
    fun `diagnostics logger redacts URL tokens passwords and cookies without mangling host=`() {
        val raw = "Warmed host=live.cmr24.fm GET https://cdn.example.com/live.m3u8?token=abc123&hdnea=st=9~hmac=xyz&password=mypass"
        val safe = OmniDiagnosticsLogger.redactSecrets(raw)
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("mypass"))
        assertTrue(safe.contains("host=live.cmr24.fm"))
        assertTrue(safe.contains("token=<redacted>"))
        assertTrue(safe.contains("password=<redacted>"))

        OmniDiagnosticsLogger.enabled = true
        OmniDiagnosticsLogger.clear()
        OmniDiagnosticsLogger.log("TEST", raw)
        val last = OmniDiagnosticsLogger.getRecentLines().last()
        assertFalse(last.contains("abc123"))
        assertTrue(last.contains("host=live.cmr24.fm"))
        assertEquals(true, last.contains("[TEST]"))
    }

    @Test
    fun `preloader only caches master HLS playlists and DASH MPDs, never leaf media playlists`() {
        val leafHls = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            segment_1001.ts
        """.trimIndent().toByteArray()
        assertFalse(
            ChannelPreloader.isCacheableManifest(
                leafHls,
                "application/vnd.apple.mpegurl",
                "https://live.cmr24.fm/TVI/HD/chunks.m3u8"
            )
        )

        val masterHls = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
            chunks_720.m3u8
        """.trimIndent().toByteArray()
        assertTrue(
            ChannelPreloader.isCacheableManifest(
                masterHls,
                "application/vnd.apple.mpegurl",
                "https://cdn.example.com/master.m3u8"
            )
        )

        val dashMpd = """<?xml version="1.0"?><MPD type="dynamic"></MPD>""".toByteArray()
        assertTrue(
            ChannelPreloader.isCacheableManifest(
                dashMpd,
                "application/dash+xml",
                "https://cdn.example.com/live.mpd"
            )
        )
    }
}
