package com.omnijtv.app.player

import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.util.OmniDiagnosticsLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight, zero-decoder channel preloader inspired by Fenyx JioTV Android TV.
 *
 * While the user rests on a channel (1.2s), it quietly warms the next (+1) and previous (-1)
 * channels on a background thread WITHOUT allocating a second hardware video decoder (so it
 * never triggers Amlogic/MediaTek `OMX.*.secure` codec conflicts on low-end TVs):
 * 1. Resolves cross-protocol HTTP redirects (e.g. `127.0.0.1:5001/live/...` -> tokenized CDN URL)
 *    and caches the resolved URL for 25s.
 * 2. Pre-fetches the fresh manifest (`.m3u8` / `.mpd`, up to 128 KB) into RAM with a tight 6s TTL
 *    and serves it one-shot on switch so subsequent live refreshes always hit the network.
 * 3. Warms DNS + TLS keep-alive sockets for adjacent CDNs.
 *
 * Automatically skips credentialed single-connection IPTV URLs so providers never kick the viewer.
 */
class ChannelPreloader {

    data class WarmEntry(
        val originalUrl: String,
        val resolvedUrl: String,
        val manifestBytes: ByteArray?,
        val contentType: String,
        val resolvedAtMs: Long,
        val manifestFetchedAtMs: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var preloadJob: Job? = null
    private val cache = ConcurrentHashMap<String, WarmEntry>()

    @Volatile
    var enabled: Boolean = true

    fun scheduleNeighbors(
        activeChannel: Channel,
        neighbors: List<Channel>,
        isEnabled: Boolean,
        isLowRam: Boolean = false
    ) {
        enabled = isEnabled
        preloadJob?.cancel()
        if (!isEnabled || neighbors.isEmpty()) return

        val targets = neighbors
            .asSequence()
            .filter { it.id != activeChannel.id }
            .filter { canSafelyPreload(it.streamUrl) }
            .distinctBy { it.streamUrl }
            .take(if (isLowRam) 1 else 2)
            .toList()
        if (targets.isEmpty()) return

        preloadJob = scope.launch {
            // Wait briefly until user settles on current channel before warming neighbors
            delay(if (isLowRam) LOW_RAM_SETTLE_DELAY_MS else SETTLE_DELAY_MS)
            evictExpired()
            for (ch in targets) {
                if (isManifestFresh(ch.streamUrl)) continue
                try {
                    warmChannel(ch)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    OmniDiagnosticsLogger.log("PRELOAD", "Skipped #${ch.channelNumber} ${ch.name}: ${t.message}")
                }
            }
        }
    }

    /**
     * Returns a fresh cached redirect target URL (skipping JioTV Go /live/ 302 auth round-trip),
     * or `null` if not cached or expired.
     */
    fun getWarmResolvedUrl(originalUrl: String, nowMs: Long = System.currentTimeMillis()): String? {
        if (!enabled) return null
        val entry = cache[originalUrl] ?: return null
        if (nowMs - entry.resolvedAtMs > REDIRECT_TTL_MS) return null
        return entry.resolvedUrl.takeIf { it.isNotBlank() && it != originalUrl }
    }

    /**
     * Consumes (one-shot!) a fresh pre-fetched manifest for [requestUrl] so ExoPlayer starts
     * immediately from RAM, while subsequent live window polls still go straight to the CDN.
     */
    fun consumeWarmManifest(requestUrl: String, nowMs: Long = System.currentTimeMillis()): WarmEntry? {
        if (!enabled) return null
        val matchKey = cache.entries.firstOrNull { (orig, e) ->
            orig == requestUrl || e.resolvedUrl == requestUrl
        }?.key ?: return null

        val entry = cache[matchKey] ?: return null
        val bytes = entry.manifestBytes ?: return null
        if (nowMs - entry.manifestFetchedAtMs > MANIFEST_TTL_MS) {
            cache[matchKey] = entry.copy(manifestBytes = null)
            return null
        }
        // Clear manifest bytes after one read so live refreshes never serve stale playlists
        cache[matchKey] = entry.copy(manifestBytes = null)
        OmniDiagnosticsLogger.log("PRELOAD", "HIT manifest (${bytes.size}B) for ${safeHost(entry.resolvedUrl)}")
        return entry
    }

    fun clear() {
        preloadJob?.cancel()
        cache.clear()
    }

    private fun isManifestFresh(originalUrl: String): Boolean {
        val e = cache[originalUrl] ?: return false
        val now = System.currentTimeMillis()
        return e.manifestBytes != null && (now - e.manifestFetchedAtMs) < MANIFEST_TTL_MS
    }

    private fun evictExpired() {
        val now = System.currentTimeMillis()
        cache.entries.removeIf { (_, e) -> now - e.resolvedAtMs > REDIRECT_TTL_MS }
    }

    private fun warmChannel(channel: Channel) {
        val startedAt = System.currentTimeMillis()
        val (cleanUrl, headers) = splitPipeHeaders(channel.streamUrl)
        var currentUrl = cleanUrl
        var conn: HttpURLConnection? = null
        try {
            var hops = 0
            while (hops < MAX_REDIRECTS) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Connection", "keep-alive")
                    headers.forEach { (k, v) -> setRequestProperty(k, v) }
                }
                val code = c.responseCode
                if (code in 301..308 && code != 304) {
                    val loc = c.getHeaderField("Location").orEmpty()
                    c.disconnect()
                    if (loc.isBlank()) return
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    hops++
                    continue
                }
                conn = c
                break
            }

            val finalConn = conn ?: return
            val status = finalConn.responseCode
            if (status !in 200..299) {
                OmniDiagnosticsLogger.log("PRELOAD", "HTTP $status warming #${channel.channelNumber} ${channel.name}")
                return
            }

            val contentType = finalConn.contentType.orEmpty().lowercase()
            val urlLower = currentUrl.lowercase()
            val looksLikeManifest = contentType.contains("mpegurl") ||
                contentType.contains("dash") ||
                contentType.contains("xml") ||
                urlLower.contains(".m3u8") ||
                urlLower.contains(".mpd")

            val fetchedBytes = if (looksLikeManifest) {
                finalConn.inputStream.use { input ->
                    val buf = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(4096)
                    while (buf.size() < MAX_MANIFEST_BYTES) {
                        val n = input.read(chunk, 0, minOf(chunk.size, MAX_MANIFEST_BYTES - buf.size()))
                        if (n <= 0) break
                        buf.write(chunk, 0, n)
                    }
                    buf.toByteArray()
                }
            } else {
                // Non-manifest binary stream: read tiny prefix to warm TLS/connection and drop
                runCatching { finalConn.inputStream.close() }
                null
            }
            val manifestBytes = fetchedBytes?.takeIf { isCacheableManifest(it, contentType, currentUrl) }

            val now = System.currentTimeMillis()
            cache[cleanUrl] = WarmEntry(
                originalUrl = cleanUrl,
                resolvedUrl = currentUrl,
                manifestBytes = manifestBytes,
                contentType = contentType,
                resolvedAtMs = now,
                manifestFetchedAtMs = now
            )
            // Keep size strictly bounded
            if (cache.size > MAX_CACHE_ENTRIES) {
                val oldestKey = cache.entries.minByOrNull { it.value.resolvedAtMs }?.key
                if (oldestKey != null) cache.remove(oldestKey)
            }
            val elapsed = now - startedAt
            val skippedLeaf = fetchedBytes != null && manifestBytes == null
            OmniDiagnosticsLogger.log(
                "PRELOAD",
                "Warmed #${channel.channelNumber} ${channel.name} (${manifestBytes?.size ?: 0}B${if (skippedLeaf) " leaf-skip" else ""}, host=${safeHost(currentUrl)}) in ${elapsed}ms"
            )
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun safeHost(url: String): String =
        runCatching { URL(url).host }.getOrDefault("?")

    private fun splitPipeHeaders(raw: String): Pair<String, Map<String, String>> {
        val idx = raw.indexOf('|')
        if (idx < 0) return raw.trim() to emptyMap()
        val base = raw.substring(0, idx).trim()
        val map = mutableMapOf<String, String>()
        raw.substring(idx + 1).split('&').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = pair.substring(0, eq).trim()
                val v = runCatching {
                    java.net.URLDecoder.decode(pair.substring(eq + 1).trim(), "UTF-8")
                }.getOrDefault(pair.substring(eq + 1).trim())
                if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
            }
        }
        return base to map
    }

    companion object {
        private const val SETTLE_DELAY_MS = 700L
        private const val LOW_RAM_SETTLE_DELAY_MS = 2_500L
        private const val REDIRECT_TTL_MS = 25_000L
        private const val MANIFEST_TTL_MS = 6_000L
        private const val MAX_REDIRECTS = 5
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 5_000
        private const val MAX_MANIFEST_BYTES = 128 * 1024
        private const val MAX_CACHE_ENTRIES = 6

        private val singleViewerCredRegex = Regex(
            """(?i)([?&](username|user|password|pass|mac)=|/live/[^/]+/[^/]+/|/movie/[^/]+/[^/]+/|/series/[^/]+/[^/]+/)"""
        )

        /**
         * Avoid preloading single-connection credentialed Xtream/IPTV streams so providers
         * don't reject or kick the active stream for concurrent access.
         */
        internal fun canSafelyPreload(streamUrl: String): Boolean {
            val clean = streamUrl.substringBefore('|').trim()
            if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return false
            return !singleViewerCredRegex.containsMatchIn(clean)
        }

        /**
         * Only cache manifests that are safe to hold for a few seconds:
         * - HLS master playlists (`#EXT-X-STREAM-INF`)
         * - DASH manifests (`<MPD` / `.mpd`)
         *
         * Never cache leaf HLS media playlists (`chunks.m3u8` / `#EXTINF:` without
         * `#EXT-X-STREAM-INF`), because short sliding live windows expire before playback
         * starts and cause `BEHIND_LIVE_WINDOW` / HTTP 404 errors on stale `.ts` segments.
         */
        internal fun isCacheableManifest(bytes: ByteArray, contentType: String, url: String): Boolean {
            if (bytes.isEmpty()) return false
            val preview = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
            val isHlsMaster = preview.contains("#EXT-X-STREAM-INF", ignoreCase = true)
            val isDash = preview.contains("<MPD", ignoreCase = true) ||
                contentType.contains("dash", ignoreCase = true) ||
                url.contains(".mpd", ignoreCase = true)
            return isHlsMaster || isDash
        }
    }
}
