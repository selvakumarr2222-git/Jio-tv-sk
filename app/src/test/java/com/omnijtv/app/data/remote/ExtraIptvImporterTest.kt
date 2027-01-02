package com.omnijtv.app.data.remote

import com.omnijtv.app.core.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtraIptvImporterTest {

    @Test
    fun `normalizes stremio addon links and detects source kinds accurately`() {
        val manifest = ExtraIptvImporter.normalizeLink("stremio://example.com/tv/manifest.json")
        assertEquals("https://example.com/tv/manifest.json", manifest)
        assertEquals(ExtraSourceKind.LIVE_TV_ADDON, ExtraIptvImporter.detectSourceKind(manifest))
        assertEquals(
            ExtraSourceKind.DIRECT_STREAM,
            ExtraIptvImporter.detectSourceKind("https://cdn.example.com/suntv/index.m3u8?token=abc")
        )
        assertEquals(
            ExtraSourceKind.M3U_PLAYLIST,
            ExtraIptvImporter.detectSourceKind("https://iptv-org.github.io/iptv/languages/tam.m3u")
        )
    }

    @Test
    fun `derives readable name and applies language filter to direct m3u8 stream`() {
        val malStream = ExtraIptvImporter.buildSingleStreamChannel(
            url = "https://cdn.example.com/asianet_movies/index.m3u8",
            prefix = "extra_12345678_",
            defaultLanguage = AppLanguage.TAMIL,
            reservedNumbers = setOf(4001)
        )
        assertEquals("Asianet Movies", malStream.name)
        assertEquals(AppLanguage.MALAYALAM, malStream.language)
        assertEquals(4002, malStream.channelNumber)
        assertEquals("application/x-mpegURL", malStream.mimeType)

        val tamilStream = ExtraIptvImporter.buildSingleStreamChannel(
            url = "https://cdn.example.com/live/index.m3u8",
            prefix = "extra_87654321_",
            customName = "Local Tamil Live",
            defaultLanguage = AppLanguage.TAMIL
        )
        assertEquals("Local Tamil Live", tamilStream.name)
        assertEquals(AppLanguage.TAMIL, tamilStream.language)
        assertTrue(tamilStream.id.startsWith("extra_87654321_"))
    }

    @Test
    fun `detects Tamil script and dash mpd direct stream channels accurately`() {
        val tamilScriptStream = ExtraIptvImporter.buildSingleStreamChannel(
            url = "https://cdn.example.com/live/channel.mpd",
            prefix = "extra_11223344_",
            customName = "புதிய தலைமுறை",
            defaultLanguage = AppLanguage.ENGLISH
        )
        assertEquals(AppLanguage.TAMIL, tamilScriptStream.language)
        assertEquals("application/dash+xml", tamilScriptStream.mimeType)
    }

    @Test
    fun `prioritizes Tamil and default language addon genre options`() {
        val options = listOf("Hindi", "Sports", "South Tamil", "Telugu", "Tamil", "English", "tam")
        val picked = ExtraIptvImporter.prioritizeGenreOptions(options, AppLanguage.TELUGU)
        assertEquals(listOf("South Tamil", "Tamil", "Telugu", "tam"), picked)
    }
}
