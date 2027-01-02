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

    @Test
    fun `Malay RTM and Malayalam channels are excluded from Tamil while Suriya TV and Tamil Janam stay Tamil`() {
        val sampleM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="BeritaRTM.my@SD" group-title="News",Berita RTM (1080p)
            https://example.com/berita.m3u8
            #EXTINF:-1 tvg-id="TV2.my@SD" group-title="General",TV2 (Malaysia) (1080p)
            https://example.com/tv2.m3u8
            #EXTINF:-1 tvg-id="SuryaTV.in@SD",Surya TV
            https://example.com/surya.m3u8
            #EXTINF:-1 tvg-id="Asianet.in@SD",Asianet
            https://example.com/asianet.m3u8
            #EXTINF:-1 tvg-id="SuriyaTV.in@SD",Suriya TV
            https://example.com/suriya_tamil.m3u8
            #EXTINF:-1 tvg-id="TamilJanam.in@SD",Tamil Janam
            https://example.com/tamil_janam.m3u8
            #EXTINF:-1 tvg-id="Dup.in@SD" http-user-agent="#EXTVLCOPT:http-user-agent=CleanUA/2.0",Dup One
            https://example.com/dup1.m3u8
            #EXTINF:-1 tvg-id="Dup.in@SD",Dup Two
            https://example.com/dup2.m3u8
        """.trimIndent()

        val channels = M3uParser.parse(
            m3uContent = sampleM3u,
            mapper = ChannelNumberMapper(ChannelNumberMapConfig()),
            defaultLanguage = AppLanguage.TAMIL,
            idPrefix = "iptvorg_",
            fallbackNumberStart = 3001,
            cleanDisplayNames = true
        )

        val byName = channels.associateBy { it.name }
        assertTrue(byName["Berita RTM"]!!.language != AppLanguage.TAMIL)
        assertTrue(byName["TV2 (Malaysia)"]!!.language != AppLanguage.TAMIL)
        assertEquals(AppLanguage.MALAYALAM, byName["Surya TV"]!!.language)
        assertEquals(AppLanguage.MALAYALAM, byName["Asianet"]!!.language)
        assertEquals(AppLanguage.TAMIL, byName["Suriya TV"]!!.language)
        assertEquals(AppLanguage.TAMIL, byName["Tamil Janam"]!!.language)

        // Duplicate tvg-id must get unique IDs to prevent Compose Lazy key crash
        assertEquals(channels.size, channels.map { it.id }.toSet().size)
        // Malformed duplicate #EXTVLCOPT prefix must be stripped cleanly
        assertTrue(byName["Dup One"]!!.streamUrl.contains("User-Agent=CleanUA%2F2.0"))
        assertFalse(byName["Dup One"]!!.streamUrl.contains("EXTVLCOPT"))
    }

    @Test
    fun `addon Tamil channels survive en-ta tags IND country codes Tamil script and generic en metadata`() {
        val (enTaLang, enTaAudio) = M3uParser.inferLanguageAndAudio(
            tvgLang = "en,ta",
            group = "Live TV",
            name = "Kalaignar TV"
        )
        assertEquals(AppLanguage.TAMIL, enTaLang)
        assertTrue("ta" in enTaAudio && "en" in enTaAudio)

        val (indLang, _) = M3uParser.inferLanguageAndAudio(
            tvgLang = "IND",
            group = "Tamil Channels",
            name = "Makkal TV"
        )
        assertEquals(AppLanguage.TAMIL, indLang)

        val (genericEnLang, _) = M3uParser.inferLanguageAndAudio(
            tvgLang = "en",
            group = "Tamil Live;Entertainment",
            name = "Vendhar TV"
        )
        assertEquals(AppLanguage.TAMIL, genericEnLang)

        val (scriptLang, _) = M3uParser.inferLanguageAndAudio(
            tvgLang = "",
            group = "Live",
            name = "வசந்த் டிவி"
        )
        assertEquals(AppLanguage.TAMIL, scriptLang)

        val (malLang, _) = M3uParser.inferLanguageAndAudio(
            tvgLang = "",
            group = "Live",
            name = "Asianet",
            extraContext = "Tamil & Malayalam Live TV Addon"
        )
        assertEquals(AppLanguage.MALAYALAM, malLang)
    }
}
