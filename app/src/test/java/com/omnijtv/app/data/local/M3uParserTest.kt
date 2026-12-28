package com.omnijtv.app.data.local

import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.ChannelCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    @Test
    fun `parses iptv-org Tamil M3U tags headers categories and non-colliding channel numbers`() {
        val sampleM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="7SMusic.in@SD" tvg-logo="https://example.com/7s.png" group-title="Music",7S Music (576p)
            https://cdn.example.com/7s/master.m3u8
            #EXTINF:-1 tvg-id="BeritaRTM.my@SD" tvg-logo="https://example.com/rtm.png" http-referrer="https://rtm.example.io/" group-title="News",Berita RTM (1080p)
            #EXTVLCOPT:http-user-agent=CustomUA/1.0
            https://cdn.example.com/rtm/playlist.m3u8
            #EXTINF:-1 tvg-id="AngelTV.in@India" group-title="Religious",Angel TV (720p) [Not 24/7]
            https://cdn.example.com/angel/playlist.m3u8
        """.trimIndent()

        val mapper = ChannelNumberMapper(ChannelNumberMapConfig())
        val channels = M3uParser.parse(
            m3uContent = sampleM3u,
            mapper = mapper,
            defaultLanguage = AppLanguage.TAMIL,
            idPrefix = "iptvorg_",
            fallbackNumberStart = 3001,
            reservedNumbers = setOf(3001),
            cleanDisplayNames = true
        )

        assertEquals(3, channels.size)

        val music = channels[0]
        assertEquals("iptvorg_7SMusic.in@SD", music.id)
        assertEquals(3002, music.channelNumber)
        assertEquals("7S Music", music.name)
        assertEquals(AppLanguage.TAMIL, music.language)
        assertEquals(ChannelCategory.MUSIC, music.category)
        assertFalse(music.isHd)

        val news = channels[1]
        assertEquals("iptvorg_BeritaRTM.my@SD", news.id)
        assertEquals(3003, news.channelNumber)
        assertEquals("Berita RTM", news.name)
        assertTrue(news.isHd)
        assertEquals(ChannelCategory.NEWS, news.category)
        assertTrue(news.streamUrl.contains("|"))
        assertTrue(news.streamUrl.contains("User-Agent=CustomUA%2F1.0"))
        assertTrue(news.streamUrl.contains("Referer=https%3A%2F%2Frtm.example.io%2F"))

        val devotional = channels[2]
        assertEquals("Angel TV", devotional.name)
        assertEquals(ChannelCategory.DEVOTIONAL, devotional.category)
        assertTrue(devotional.isHd)
    }

    @Test
    fun `additional IPTV link defaults untagged channels to Tamil and routes other languages accurately`() {
        val sampleM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="LocalTamil" group-title="Entertainment",Puthiya Thalaimurai
            https://cdn.example.com/pt.m3u8
            #EXTINF:-1 tvg-id="HindiNews" tvg-language="hin",Aaj News
            https://cdn.example.com/aaj.m3u8
            #EXTINF:-1 tvg-id="MalMovie" group-title="Malayalam Movies",Asianet Movies
            https://cdn.example.com/mal.m3u8
            #EXTINF:-1 tvg-id="TelTV" tvg-language="te,en",ETV Cinema
            https://cdn.example.com/tel.m3u8
            #EXTINF:-1 tvg-id="KanTV",TV9 Kannada
            https://cdn.example.com/kan.m3u8
        """.trimIndent()

        val mapper = ChannelNumberMapper(ChannelNumberMapConfig())
        val channels = M3uParser.parse(
            m3uContent = sampleM3u,
            mapper = mapper,
            defaultLanguage = AppLanguage.TAMIL,
            idPrefix = "extra_deadbeef_",
            fallbackNumberStart = 4001,
            cleanDisplayNames = true
        )

        assertEquals(5, channels.size)
        assertEquals(AppLanguage.TAMIL, channels[0].language)
        assertEquals(AppLanguage.HINDI, channels[1].language)
        assertEquals(AppLanguage.MALAYALAM, channels[2].language)
        assertEquals(AppLanguage.TELUGU, channels[3].language)
        assertEquals(AppLanguage.KANNADA, channels[4].language)
        assertEquals(4001, channels[0].channelNumber)
        assertTrue(channels.all { it.id.startsWith("extra_deadbeef_") })
    }
}
