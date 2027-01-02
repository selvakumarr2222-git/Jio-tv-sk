package com.omnijtv.app.ui.viewmodel

import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelIndexEngineTest {

    private val channels = listOf(
        Channel("jtv_sun_tv_hd", 102, "Sun TV HD", "", "https://a", AppLanguage.TAMIL, ChannelCategory.ENTERTAINMENT, isFavorite = true),
        Channel("jtv_sun_news", 121, "Sun News", "", "https://b", AppLanguage.TAMIL, ChannelCategory.NEWS, isFreeToAir = true),
        Channel("jtv_times_now", 401, "Times Now", "", "https://c", AppLanguage.ENGLISH, ChannelCategory.NEWS, isFreeToAir = true),
        Channel("jtv_aaj_tak_hd", 221, "Aaj Tak HD", "", "https://d", AppLanguage.HINDI, ChannelCategory.NEWS, isFreeToAir = true)
    )

    @Test
    fun `global O(1) dialer finds English and Hindi channels even when browsing filter is Tamil`() {
        val lookupMap = ChannelIndexEngine.buildNumberLookupMap(channels)
        val displayedTamil = ChannelIndexEngine.filterChannels(
            allChannels = channels,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false
        )

        assertEquals(2, displayedTamil.size)
        assertTrue(displayedTamil.all { it.channel.language == AppLanguage.TAMIL })

        val dialedEnglish = ChannelIndexEngine.findByChannelNumber(lookupMap, 401)
        assertNotNull(dialedEnglish)
        assertEquals("Times Now", dialedEnglish?.name)
        assertTrue(ChannelIndexEngine.isCrossLanguageSwitch(dialedEnglish!!, AppLanguage.TAMIL))

        val dialedTamil = ChannelIndexEngine.findByChannelNumber(lookupMap, 102)!!
        assertFalse(ChannelIndexEngine.isCrossLanguageSwitch(dialedTamil, AppLanguage.TAMIL))
    }

    @Test
    fun `category counts accurately reflect favorites and categories within active language`() {
        val counts = ChannelIndexEngine.computeCategoryCounts(
            allChannels = channels,
            languageFilter = AppLanguage.TAMIL,
            freeToAirOnly = false
        )

        assertEquals(2, counts[ChannelCategory.ALL])
        assertEquals(1, counts[ChannelCategory.FAVORITES])
        assertEquals(1, counts[ChannelCategory.NEWS])
        assertEquals(1, counts[ChannelCategory.ENTERTAINMENT])
    }

    @Test
    fun `multilingual channels appear under Tamil filter when includeMultiAudio is enabled and stay strict when disabled`() {
        val mixed = channels + Channel(
            id = "jtv_super_hungama",
            channelNumber = 1405,
            name = "Super Hungama",
            logoUrl = "",
            streamUrl = "https://e",
            language = AppLanguage.HINDI,
            category = ChannelCategory.KIDS,
            availableAudioLanguages = listOf("hi", "en", "ta", "te")
        )

        val strictTamil = ChannelIndexEngine.filterChannels(
            allChannels = mixed,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false,
            includeMultiAudio = false
        )
        assertFalse(strictTamil.any { it.channel.name == "Super Hungama" })

        val tamilWithMultiAudio = ChannelIndexEngine.filterChannels(
            allChannels = mixed,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false,
            includeMultiAudio = true
        )
        assertTrue(tamilWithMultiAudio.any { it.channel.name == "Super Hungama" })
        assertFalse(tamilWithMultiAudio.any { it.channel.name == "Aaj Tak HD" })

        val counts = ChannelIndexEngine.computeCategoryCounts(
            allChannels = mixed,
            languageFilter = AppLanguage.TAMIL,
            freeToAirOnly = false,
            includeMultiAudio = true
        )
        assertEquals(3, counts[ChannelCategory.ALL])
        assertEquals(1, counts[ChannelCategory.KIDS])
    }

    @Test
    fun `groupDuplicateChannels collapses duplicate language variants into one channel preferring active language`() {
        val dupes = listOf(
            Channel("dk_hi", 1401, "Discovery Kids Hindi", "", "https://1", AppLanguage.HINDI, ChannelCategory.KIDS),
            Channel("dk_ta", 1402, "Discovery Kids Tamil", "", "https://2", AppLanguage.TAMIL, ChannelCategory.KIDS),
            Channel("dk_en", 1403, "Discovery Kids", "", "https://3", AppLanguage.ENGLISH, ChannelCategory.KIDS)
        )
        val grouped = ChannelIndexEngine.groupDuplicateChannels(dupes, AppLanguage.TAMIL)
        assertEquals(1, grouped.size)
        assertEquals("dk_ta", grouped.first().id)
        assertTrue(grouped.first().availableAudioLanguages.containsAll(listOf("hi", "ta", "en")))
    }

    @Test
    fun `hidden channels are excluded and custom channel order is applied consistently`() {
        val result = ChannelIndexEngine.filterChannels(
            allChannels = channels,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.ALL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false,
            groupLanguagesTogether = false,
            hiddenChannelIds = setOf("jtv_aaj_tak_hd"),
            customChannelOrder = listOf("jtv_times_now", "jtv_sun_tv_hd")
        )
        assertEquals(3, result.size)
        assertEquals("jtv_times_now", result[0].channel.id)
        assertEquals("jtv_sun_tv_hd", result[1].channel.id)
        assertEquals("jtv_sun_news", result[2].channel.id)
        assertFalse(result.any { it.channel.id == "jtv_aaj_tak_hd" })
    }

    @Test
    fun `bangla regional channels are never included in Tamil multi-audio filter`() {
        val withBangla = channels + listOf(
            Channel(
                id = "jtv_sonic_bangla",
                channelNumber = 1510,
                name = "Sonic Bangla",
                logoUrl = "",
                streamUrl = "https://f",
                language = AppLanguage.BENGALI,
                category = ChannelCategory.KIDS,
                availableAudioLanguages = listOf("bn", "en", "hi", "ta")
            ),
            Channel(
                id = "jtv_nick_bangla",
                channelNumber = 1511,
                name = "Nick Bangla",
                logoUrl = "",
                streamUrl = "https://g",
                language = AppLanguage.ENGLISH,
                category = ChannelCategory.KIDS,
                availableAudioLanguages = listOf("en", "ta")
            )
        )
        val tamil = ChannelIndexEngine.filterChannels(
            allChannels = withBangla,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false,
            includeMultiAudio = true
        )
        assertFalse(tamil.any { it.channel.name.contains("Bangla", ignoreCase = true) })
    }

    @Test
    fun `MY_LIST user category spans all languages regardless of active language filter`() {
        val myList = ChannelIndexEngine.filterChannels(
            allChannels = channels,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.MY_LIST,
            freeToAirOnly = false,
            customCategoryChannelIds = setOf("jtv_sun_tv_hd", "jtv_times_now", "jtv_aaj_tak_hd")
        )
        assertEquals(3, myList.size)
        val counts = ChannelIndexEngine.computeCategoryCounts(
            allChannels = channels,
            languageFilter = AppLanguage.TAMIL,
            freeToAirOnly = false,
            customCategoryChannelIds = setOf("jtv_sun_tv_hd", "jtv_times_now")
        )
        assertEquals(2, counts[ChannelCategory.MY_LIST])
    }

    @Test
    fun `pickNextAfterRemoval chooses next channel or previous if last was removed`() {
        // Middle channel (index 1: jtv_sun_news) -> picks index 2 (jtv_times_now)
        val afterMiddle = ChannelIndexEngine.pickNextAfterRemoval(
            displayed = channels,
            removedId = "jtv_sun_news",
            hiddenIds = setOf("jtv_sun_news")
        )
        assertEquals("jtv_times_now", afterMiddle?.id)

        // First channel (index 0: jtv_sun_tv_hd) -> picks index 1 (jtv_sun_news)
        val afterFirst = ChannelIndexEngine.pickNextAfterRemoval(
            displayed = channels,
            removedId = "jtv_sun_tv_hd",
            hiddenIds = setOf("jtv_sun_tv_hd")
        )
        assertEquals("jtv_sun_news", afterFirst?.id)

        // Last channel (index 3: jtv_aaj_tak_hd) -> falls back to index 2 (jtv_times_now)
        val afterLast = ChannelIndexEngine.pickNextAfterRemoval(
            displayed = channels,
            removedId = "jtv_aaj_tak_hd",
            hiddenIds = setOf("jtv_aaj_tak_hd")
        )
        assertEquals("jtv_times_now", afterLast?.id)

        // Sole remaining channel removed -> returns null
        val afterOnly = ChannelIndexEngine.pickNextAfterRemoval(
            displayed = listOf(channels.first()),
            removedId = channels.first().id,
            hiddenIds = setOf(channels.first().id)
        )
        assertEquals(null, afterOnly)
    }

    @Test
    fun `malay channels are never shown in Tamil filter`() {
        val withMalay = channels + listOf(
            Channel("iptvorg_BeritaRTM.my@SD", 3010, "Berita RTM", "", "https://m", AppLanguage.ENGLISH, ChannelCategory.NEWS, availableAudioLanguages = listOf("ms")),
            Channel("iptvorg_TV2.my@SD", 3011, "TV2 (Malaysia)", "", "https://m2", AppLanguage.TAMIL, ChannelCategory.ENTERTAINMENT, availableAudioLanguages = listOf("ta"))
        )
        val tamil = ChannelIndexEngine.filterChannels(
            allChannels = withMalay,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false,
            includeMultiAudio = true
        )
        assertFalse(tamil.any { it.channel.name.contains("Berita RTM", true) })
        assertFalse(tamil.any { it.channel.name.contains("Malaysia", true) })
    }

    @Test
    fun `groups same channel from JioTV Go IPTV-org and CNCVerse into one entry with selectable sources`() {
        val cncUrl = "https://addon.cncverse.example/manifest.json"
        val cncHash = Integer.toHexString(cncUrl.lowercase().hashCode()).take(8)
        val multi = listOf(
            Channel("jtv_kalaignar", 705, "Kalaignar TV HD", "", "http://127.0.0.1:5001/live/mpd/705", AppLanguage.TAMIL, ChannelCategory.ENTERTAINMENT, isHd = true),
            Channel("iptvorg_KalaignarTV.in@SD", 3005, "Kalaignar TV (576p)", "", "https://iptv.example.com/kal.m3u8", AppLanguage.TAMIL, ChannelCategory.ENTERTAINMENT),
            Channel("extra_${cncHash}_kal", 4005, "TA | Kalaignar TV [CNCVerse]", "", "https://cnc.example.com/kal.m3u8", AppLanguage.TAMIL, ChannelCategory.ENTERTAINMENT)
        )
        val grouped = ChannelIndexEngine.filterChannels(
            allChannels = multi,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false,
            groupLanguagesTogether = true
        )
        assertEquals(1, grouped.size)
        assertEquals("jtv_kalaignar", grouped[0].channel.id)
        assertEquals(3, grouped[0].alternateSources.size)

        // Preferred source override switches representative card immediately
        // while keeping the anchor channel number (705) so it stays in the exact same position!
        val withPref = ChannelIndexEngine.filterChannels(
            allChannels = multi,
            epgByChannel = emptyMap(),
            languageFilter = AppLanguage.TAMIL,
            categoryFilter = ChannelCategory.ALL,
            freeToAirOnly = false,
            groupLanguagesTogether = true,
            preferredChannelSources = mapOf("kalaignar tv" to "extra_${cncHash}_kal")
        )
        assertEquals("extra_${cncHash}_kal", withPref[0].channel.id)
        assertEquals(705, withPref[0].channel.channelNumber)

        // Source labels are clean & readable
        assertEquals("JioTV Go", ChannelIndexEngine.resolveSourceLabel(multi[0], listOf(cncUrl)))
        assertEquals("IPTV-org", ChannelIndexEngine.resolveSourceLabel(multi[1], listOf(cncUrl)))
        assertEquals("CNCVerse", ChannelIndexEngine.resolveSourceLabel(multi[2], listOf(cncUrl)))
    }
}
