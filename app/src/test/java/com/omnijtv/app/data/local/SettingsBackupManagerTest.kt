package com.omnijtv.app.data.local

import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.server.TvTransferServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupManagerTest {

    @Test
    fun `backup JSON preserves additional IPTV m3u8 addon links and customM3uUrl and strips BOM`() {
        val prefs = UserPreferences(
            additionalM3uUrls = listOf(
                "https://example.com/tamil.m3u",
                "https://cdn.example.com/sun/index.m3u8",
                "https://addon.example.com/manifest.json"
            ),
            customM3uUrl = "https://example.com/custom.m3u",
            includeIptvOrgTamil = true,
            fastChannelSwitchingEnabled = false,
            captureLogsEnabled = true,
            preferredChannelSources = mapOf("kalaignar tv" to "iptvorg_KalaignarTV.in@SD"),
            preferHlsForJioTv = true
        )
        val exported = "\uFEFF" + SettingsBackupManager.exportToJson(prefs)
        val parsed = SettingsBackupManager.parseBackupJson(exported)
        assertTrue(parsed.isSuccess)
        val payload = parsed.getOrThrow()
        assertEquals(prefs.additionalM3uUrls, payload.additionalM3uUrls)
        assertEquals(prefs.customM3uUrl, payload.customM3uUrl)
        assertTrue(payload.includeIptvOrgTamil)
        assertEquals(false, payload.fastChannelSwitchingEnabled)
        assertEquals(true, payload.captureLogsEnabled)
        assertEquals(prefs.preferredChannelSources, payload.preferredChannelSources)
        assertEquals(true, payload.preferHlsForJioTv)
    }

    @Test
    fun `TvTransferServer extracts JSON file from multipart form-data upload`() {
        val boundary = "----WebKitFormBoundaryABC123"
        val body = buildString {
            append("--$boundary\r\n")
            append("Content-Disposition: form-data; name=\"file\"; filename=\"omni_jtv_settings.json\"\r\n")
            append("Content-Type: application/json\r\n\r\n")
            append("\uFEFF{\"version\":1,\"app\":\"OmniJTV\"}\r\n")
            append("--$boundary--\r\n")
        }
        val server = TvTransferServer(
            getSettingsJson = { "{}" },
            onImportSettingsJson = { "ok" },
            onAddIptvLink = { _, _ -> "ok" }
        )
        val extracted = server.extractMultipartPayload(
            body.toByteArray(Charsets.UTF_8),
            "multipart/form-data; boundary=$boundary"
        )
        assertEquals("{\"version\":1,\"app\":\"OmniJTV\"}", extracted)
    }
}
