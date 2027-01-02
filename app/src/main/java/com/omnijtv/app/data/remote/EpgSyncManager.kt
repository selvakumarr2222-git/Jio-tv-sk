package com.omnijtv.app.data.remote

import android.util.Xml
import com.omnijtv.app.core.model.EpgProgram
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Fetches live program guide (EPG) data from JioTV Go:
 * 1. Primary bulk sync: `GET /epg.xml.gz` (gzipped XMLTV covering all channels).
 * 2. Fast per-channel fallback: `GET /epg/<channelId>/0` JSON when `epg.xml.gz` is still generating.
 */
object EpgSyncManager {

    private val liveIdRegex = Regex("""/live/(?:mpd/)?([0-9]+)(?:\.m3u8|\.mpd|\b)""", RegexOption.IGNORE_CASE)

    /**
     * Extracts the true numeric JioTV Go channel ID from `streamUrl` (e.g. `/live/143.m3u8`
     * or `/live/mpd/143`) so even aliased channels (`jtv_sun_tv_hd`) resolve accurate EPG.
     */
    fun extractJioChannelId(channelId: String, streamUrl: String = ""): String {
        if (channelId.startsWith("iptvorg_") || channelId.startsWith("extra_")) return ""
        val fromUrl = liveIdRegex.find(streamUrl)?.groupValues?.getOrNull(1)
        if (!fromUrl.isNullOrBlank()) return fromUrl
        if (streamUrl.isNotBlank() &&
            !streamUrl.contains("127.0.0.1") &&
            !streamUrl.contains("localhost") &&
            !streamUrl.contains("/live/", ignoreCase = true)
        ) {
            return ""
        }
        return channelId.filter { it.isDigit() }
    }

    suspend fun fetchBulkXmltvEpg(
        serverUrl: String,
        channelIdMap: Map<String, String> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): ApiResult<List<EpgProgram>> = withContext(Dispatchers.IO) {
        val base = JioTvGoClient.normalizeServerUrl(serverUrl)
        if (base.isEmpty()) return@withContext ApiResult.Error("Server URL not configured.")
        val isLocal = base.contains("127.0.0.1") || base.contains("localhost")

        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$base/epg.xml.gz").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = if (isLocal) 3_000 else 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext ApiResult.Error("EPG file not ready yet (HTTP $code). JioTV Go generates it shortly after login.")
            }
            val programs = conn.inputStream.use { rawStream ->
                GZIPInputStream(rawStream).use { gzipStream ->
                    parseXmltvStream(gzipStream, channelIdMap, nowMs)
                }
            }
            ApiResult.Success(programs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Error("EPG sync failed: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun fetchChannelJsonEpg(
        serverUrl: String,
        channelId: String,
        streamUrl: String = "",
        dayOffset: Int = 0
    ): ApiResult<List<EpgProgram>> = withContext(Dispatchers.IO) {
        val base = JioTvGoClient.normalizeServerUrl(serverUrl)
        val numericId = extractJioChannelId(channelId, streamUrl)
        if (base.isEmpty() || numericId.isEmpty()) {
            return@withContext ApiResult.Error("Invalid channel ID for live EPG.")
        }
        val safeOffset = dayOffset.coerceIn(0, 7)
        when (val resp = JioTvGoClient.fetchUrlText("$base/epg/$numericId/$safeOffset")) {
            is ApiResult.Success -> {
                val parsed = parseChannelEpgJson(resp.data, channelId)
                ApiResult.Success(parsed)
            }
            is ApiResult.Error -> resp
        }
    }

    fun parseChannelEpgJson(jsonText: String, canonicalChannelId: String): List<EpgProgram> {
        return try {
            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("epg") ?: return emptyList()
            val out = ArrayList<EpgProgram>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawStart = obj.optLong("startEpoch", 0L)
                val rawEnd = obj.optLong("endEpoch", 0L)
                val startMs = if (rawStart in 1..9_999_999_999L) rawStart * 1000L else rawStart
                val endMs = if (rawEnd in 1..9_999_999_999L) rawEnd * 1000L else rawEnd
                val title = obj.optString("showname").ifBlank { obj.optString("title") }
                if (title.isBlank() || startMs <= 0L || endMs <= startMs) continue
                out += EpgProgram(
                    id = "${canonicalChannelId}_${startMs}",
                    channelId = canonicalChannelId,
                    title = title,
                    description = obj.optString("description"),
                    startTimeMs = startMs,
                    endTimeMs = endMs,
                    category = obj.optString("showCategory")
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseXmltvStream(
        inputStream: InputStream,
        channelIdMap: Map<String, String>,
        nowMs: Long
    ): List<EpgProgram> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, "UTF-8")

        val dateFormat = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
        val dateFormatNoTz = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
        val minKeepMs = nowMs - 6 * 60 * 60 * 1000L   // 6 hours ago (full current day)
        val maxKeepMs = nowMs + 36 * 60 * 60 * 1000L  // next 36 hours (Today + Tomorrow)

        val programs = mutableListOf<EpgProgram>()
        var inProgramme = false
        var rawChannelId = ""
        var startMs = 0L
        var endMs = 0L
        var title = ""
        var desc = ""
        var category = ""
        var currentTag = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag == "programme") {
                        rawChannelId = parser.getAttributeValue(null, "channel").orEmpty()
                        val startRaw = parser.getAttributeValue(null, "start").orEmpty()
                        val stopRaw = parser.getAttributeValue(null, "stop").orEmpty()
                        startMs = parseXmltvTime(startRaw, dateFormat, dateFormatNoTz)
                        endMs = parseXmltvTime(stopRaw, dateFormat, dateFormatNoTz)
                        title = ""
                        desc = ""
                        category = ""
                        inProgramme = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inProgramme) {
                        val txt = parser.text?.trim().orEmpty()
                        if (txt.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> if (title.isEmpty()) title = txt
                                "desc" -> if (desc.isEmpty()) desc = txt
                                "category" -> if (category.isEmpty()) category = txt
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "programme" && inProgramme) {
                        val canonicalId = if (channelIdMap.isEmpty()) {
                            rawChannelId
                        } else {
                            channelIdMap[rawChannelId] ?: channelIdMap[rawChannelId.filter { it.isDigit() }]
                        }
                        val inWindow = endMs >= minKeepMs && startMs <= maxKeepMs && endMs > startMs
                        if (!canonicalId.isNullOrBlank() && inWindow && title.isNotEmpty()) {
                            programs += EpgProgram(
                                id = "${canonicalId}_${startMs}",
                                channelId = canonicalId,
                                title = title,
                                description = desc,
                                startTimeMs = startMs,
                                endTimeMs = endMs,
                                category = category
                            )
                        }
                        inProgramme = false
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return programs
    }

    private fun parseXmltvTime(
        raw: String,
        withTz: SimpleDateFormat,
        noTz: SimpleDateFormat
    ): Long {
        if (raw.isBlank()) return 0L
        val trimmed = raw.trim()
        // Check length/space so timestamps without timezone don't throw tens of thousands of ParseExceptions
        return if (trimmed.length >= 19 && trimmed[14] == ' ') {
            runCatching { withTz.parse(trimmed)?.time ?: 0L }.getOrDefault(0L)
        } else {
            runCatching { noTz.parse(trimmed.take(14))?.time ?: 0L }.getOrDefault(0L)
        }
    }
}
