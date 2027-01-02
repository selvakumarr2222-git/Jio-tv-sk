package com.omnijtv.app.data.remote

import com.omnijtv.app.core.model.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger

data class IptvHealthProgress(
    val checked: Int,
    val total: Int,
    val working: Int,
    val dead: Int
)

data class IptvHealthSummary(
    val workingIds: Set<String>,
    val deadIds: Set<String>
)

/**
 * Lightweight concurrent health probe for IPTV channels (`iptvorg_` and `extra_`).
 * Sends HEAD (falling back to a 2 KB ranged GET) and validates HLS/DASH manifest signatures
 * so dead streams and fake HTTP 200 HTML error pages are detected without wasting bandwidth.
 */
object IptvHealthChecker {

    suspend fun probeChannels(
        channels: List<Channel>,
        concurrency: Int = 6,
        onProgress: (IptvHealthProgress) -> Unit = {}
    ): IptvHealthSummary = withContext(Dispatchers.IO) {
        if (channels.isEmpty()) return@withContext IptvHealthSummary(emptySet(), emptySet())
        val total = channels.size
        val checkedCount = AtomicInteger(0)
        val workingCount = AtomicInteger(0)
        val deadCount = AtomicInteger(0)
        val sem = Semaphore(concurrency.coerceIn(1, 10))

        val results = coroutineScope {
            channels.map { ch ->
                async {
                    val alive = sem.withPermit { probeStreamUrl(ch.streamUrl) }
                    val c = checkedCount.incrementAndGet()
                    val w = if (alive) workingCount.incrementAndGet() else workingCount.get()
                    val d = if (!alive) deadCount.incrementAndGet() else deadCount.get()
                    if (c == total || c % 3 == 0) {
                        onProgress(IptvHealthProgress(c, total, w, d))
                    }
                    ch.id to alive
                }
            }.awaitAll()
        }

        val working = mutableSetOf<String>()
        val dead = mutableSetOf<String>()
        results.forEach { (id, alive) ->
            if (alive) working.add(id) else dead.add(id)
        }
        IptvHealthSummary(working, dead)
    }

    suspend fun probeStreamUrl(rawStreamUrl: String): Boolean = withContext(Dispatchers.IO) {
        val (cleanUrl, headers) = splitStreamHeaders(rawStreamUrl)
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            return@withContext false
        }
        try {
            // Try fast GET with small read (more accurate than HEAD for HLS/DASH & catches HTML error pages)
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4_000
                    readTimeout = 4_000
                    instanceFollowRedirects = true
                    setRequestProperty("Range", "bytes=0-2047")
                    headers.forEach { (k, v) -> setRequestProperty(k, v) }
                }
                val code = conn.responseCode
                if (code !in 200..299 && code != 206) {
                    // Fallback: some CDNs reject Range header with 416/400, try HEAD
                    conn.disconnect()
                    return@withContext probeHeadOnly(cleanUrl, headers)
                }
                val contentType = conn.contentType.orEmpty().lowercase()
                val lowerUrl = cleanUrl.substringBefore('?').lowercase()
                val isManifestUrl = lowerUrl.endsWith(".m3u8") || lowerUrl.endsWith(".mpd")
                val sampleBytes = ByteArray(1024)
                val readLen = runCatching { conn.inputStream.use { it.read(sampleBytes) } }.getOrDefault(0)
                if (readLen <= 0) return@withContext code in 200..299
                val headText = String(sampleBytes, 0, readLen, Charsets.UTF_8).trimStart()
                val lowerHead = headText.lowercase()
                if (contentType.contains("text/html") || lowerHead.startsWith("<!doctype html") || lowerHead.startsWith("<html")) {
                    return@withContext false
                }
                if (lowerUrl.endsWith(".m3u8") && !headText.contains("#EXTM3U", ignoreCase = true) && !headText.contains("#EXT", ignoreCase = true)) {
                    return@withContext false
                }
                if (lowerUrl.endsWith(".mpd") && !headText.contains("<MPD", ignoreCase = true) && !headText.contains("<?xml", ignoreCase = true)) {
                    return@withContext false
                }
                isManifestUrl || readLen > 0
            } finally {
                conn?.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun probeHeadOnly(cleanUrl: String, headers: Map<String, String>): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 4_000
                readTimeout = 4_000
                instanceFollowRedirects = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    internal fun splitStreamHeaders(raw: String): Pair<String, Map<String, String>> {
        val pipe = raw.indexOf('|')
        if (pipe < 0) return raw.trim() to emptyMap()
        val url = raw.substring(0, pipe).trim()
        val query = raw.substring(pipe + 1)
        val headers = mutableMapOf<String, String>()
        query.split('&').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = pair.substring(0, eq).trim()
                val value = runCatching {
                    URLDecoder.decode(pair.substring(eq + 1).trim(), "UTF-8")
                }.getOrDefault(pair.substring(eq + 1).trim())
                if (key.isNotEmpty() && value.isNotEmpty()) headers[key] = value
            }
        }
        return url to headers
    }
}
