package com.omnijtv.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelNumberMapperTest {

    private val sampleConfigJson = """
        {
          "version": 1,
          "provider": "JioTV+",
          "channels": {
            "jtv_sun_tv_hd": 102,
            "jtv_times_now": 401,
            "jtv_travelxp_4k_uhd": 901
          },
          "aliases": {
            "sun tv hd": "jtv_sun_tv_hd",
            "times now": "jtv_times_now"
          }
        }
    """.trimIndent()

    @Test
    fun `exact JioTV plus channel numbers are preserved across playlist refreshes`() {
        val mapper = ChannelNumberMapper.fromJson(sampleConfigJson)
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="other_id" tvg-language="en" group-title="News",Times Now
            https://example.com/times.m3u8
            #EXTINF:-1 tvg-id="jtv_sun_tv_hd" tvg-language="ta" group-title="Entertainment",Sun TV HD
            https://example.com/suntv.m3u8
            #EXTINF:-1 tvg-id="custom_local" tvg-language="ta" group-title="Local",My Local TV
            https://example.com/local.m3u8
        """.trimIndent()

        val parsed = M3uParser.parse(m3u, mapper, existingFavorites = setOf("jtv_sun_tv_hd"))

        val sunTv = parsed.first { it.id == "jtv_sun_tv_hd" }
        val timesNow = parsed.first { it.id == "jtv_times_now" }
        val local = parsed.first { it.id == "custom_local" }

        assertEquals(102, sunTv.channelNumber)
        assertTrue(sunTv.isFavorite)
        assertEquals(401, timesNow.channelNumber)
        assertTrue(local.channelNumber >= 1001)
    }
}
