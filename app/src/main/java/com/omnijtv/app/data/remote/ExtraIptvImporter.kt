package com.omnijtv.app.data.remote

import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import com.omnijtv.app.data.local.ChannelNumberMapper
import com.omnijtv.app.data.local.M3uParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

enum class ExtraSourceKind(val badge: String) {
    M3U_PLAYLIST("M3U"),
    DIRECT_STREAM("Stream"),
    LIVE_TV_ADDON("Addon")
}

data class ExtraImportResult(
    val kind: ExtraSourceKind,
    val channels: List<Channel>,
    val normalizedUrl: String
)

/**
 * Unified importer supporting:
 * 1. Standard `#EXTM3U` / `.m3u` / `.m3u8` playlists
 * 2. Direct single live stream links (`.m3u8`, `.mpd`, `.ts`, HLS/DASH URLs)
 * 3. Live TV addon manifest links (`stremio://...` / `.../manifest.json`) & generic JSON channel arrays
 *
 * Every source reuses [M3uParser.inferLanguageAndAudio] so Tamil channels stay under Tamil and
 * other languages (Malayalam, Telugu, Kannada, Hindi, English, etc.) auto-route cleanly.
 */
object ExtraIptvImporter {

    private const val MAX_ADDON_CHANNELS = 1_000
    private const val MAX_ADDON_CATALOGS = 20
    private const val MAX_PAGES_PER_CATALOG = 8
    private const val MIN_PAGE_FOR_PAGINATION = 50
    private val supportedAddonTypes = setOf("tv", "channel", "channels", "live", "iptv", "other")

    fun normalizeLink(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        return when {
            trimmed.startsWith("stremio://", ignoreCase = true) ->
                "https://" + trimmed.removePrefix(trimmed.substring(0, "stremio://".length))
            else -> JioTvGoClient.normalizeServerUrl(trimmed)
        }
    }

    fun detectSourceKind(url: String): ExtraSourceKind {
        val clean = url.substringBefore('|').substringBefore('?').lowercase()
        return when {
            clean.endsWith("/manifest.json") || clean.endsWith("manifest.json") -> ExtraSourceKind.LIVE_TV_ADDON
            clean.endsWith(".m3u8") || clean.endsWith(".mpd") || clean.endsWith(".ts") -> ExtraSourceKind.DIRECT_STREAM
            else -> ExtraSourceKind.M3U_PLAYLIST
        }
    }

    fun deriveNameFromStreamUrl(url: String): String {
        val noPipe = url.substringBefore('|')
        val path = runCatching { URI(noPipe).path.orEmpty() }.getOrDefault(noPipe)
        val segments = path.split('/').filter { it.isNotBlank() }
        val candidate = segments.lastOrNull { seg ->
            val l = seg.lowercase()
            l !in setOf("index.m3u8", "master.m3u8", "playlist.m3u8", "live.m3u8", "mono.m3u8", "manifest.mpd", "live", "hls", "ott")
        } ?: segments.lastOrNull().orEmpty()
        return candidate
            .replace(Regex("""\.(m3u8|mpd|ts|m3u)$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""[_.\-]+"""), " ")
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
            .ifBlank { "Custom Live Stream" }
    }

    suspend fun fetchAndParse(
        rawUrl: String,
        prefix: String,
        mapper: ChannelNumberMapper,
        existingFavorites: Set<String>,
        reservedNumbers: Set<Int>,
        customName: String? = null,
        defaultLanguage: AppLanguage = AppLanguage.TAMIL,
        fallbackNumberStart: Int = 4001
    ): ApiResult<ExtraImportResult> = withContext(Dispatchers.IO) {
        val normalized = normalizeLink(rawUrl)
        val baseUrlNoPipe = normalized.substringBefore('|')
        if (!baseUrlNoPipe.startsWith("http://", ignoreCase = true) &&
            !baseUrlNoPipe.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext ApiResult.Error("Link must start with http://, https://, or stremio://")
        }

        val cleanPathLower = baseUrlNoPipe.substringBefore('?').lowercase()

        // 1. Live TV Addon manifest.json (Stremio-style)
        if (cleanPathLower.endsWith("manifest.json")) {
            return@withContext fetchAndParseAddonManifest(
                manifestUrl = normalized,
                prefix = prefix,
                existingFavorites = existingFavorites,
                reservedNumbers = reservedNumbers,
                defaultLanguage = defaultLanguage,
                fallbackNumberStart = fallbackNumberStart
            )
        }

        // 2. Fetch body to distinguish #EXTM3U playlist vs direct HLS/DASH stream vs JSON feed
        when (val resp = JioTvGoClient.fetchUrlText(baseUrlNoPipe)) {
            is ApiResult.Success -> {
                val body = resp.data.trimStart('\uFEFF').trim()
                when {
                    // Multi-channel M3U/M3U8 playlist (#EXTINF entries)
                    body.contains("#EXTINF", ignoreCase = true) -> {
                        val parsed = M3uParser.parse(
                            m3uContent = body,
                            mapper = mapper,
                            existingFavorites = existingFavorites,
                            defaultLanguage = defaultLanguage,
                            idPrefix = prefix,
                            fallbackNumberStart = fallbackNumberStart,
                            reservedNumbers = reservedNumbers,
                            cleanDisplayNames = true
                        )
                        if (parsed.isEmpty()) {
                            ApiResult.Error("Playlist loaded, but no valid #EXTINF channels were found.")
                        } else {
                            ApiResult.Success(ExtraImportResult(ExtraSourceKind.M3U_PLAYLIST, parsed, normalized))
                        }
                    }

                    // Direct HLS variant/media .m3u8 playlist (no #EXTINF channel entries, has #EXTM3U / stream tags)
                    body.startsWith("#EXTM3U", ignoreCase = true) ||
                        body.startsWith("<MPD", ignoreCase = true) ||
                        cleanPathLower.endsWith(".m3u8") ||
                        cleanPathLower.endsWith(".mpd") -> {
                        val ch = buildSingleStreamChannel(
                            url = normalized,
                            prefix = prefix,
                            customName = customName,
                            defaultLanguage = defaultLanguage,
                            existingFavorites = existingFavorites,
                            reservedNumbers = reservedNumbers,
                            fallbackNumberStart = fallbackNumberStart
                        )
                        ApiResult.Success(ExtraImportResult(ExtraSourceKind.DIRECT_STREAM, listOf(ch), normalized))
                    }

                    // JSON addon manifest or generic JSON channel list
                    body.startsWith("{") -> {
                        val root = runCatching { JSONObject(body) }.getOrNull()
                        if (root != null && root.has("catalogs")) {
                            fetchAndParseAddonManifest(
                                manifestUrl = normalized,
                                prefix = prefix,
                                existingFavorites = existingFavorites,
                                reservedNumbers = reservedNumbers,
                                defaultLanguage = defaultLanguage,
                                fallbackNumberStart = fallbackNumberStart,
                                preloadedManifest = root
                            )
                        } else {
                            val generic = parseGenericJsonChannels(
                                body = body,
                                prefix = prefix,
                                existingFavorites = existingFavorites,
                                reservedNumbers = reservedNumbers,
                                defaultLanguage = defaultLanguage,
                                fallbackNumberStart = fallbackNumberStart
                            )
                            if (generic.isEmpty()) {
                                ApiResult.Error("URL did not return a playable M3U, M3U8, or Live TV addon manifest.")
                            } else {
                                ApiResult.Success(ExtraImportResult(ExtraSourceKind.LIVE_TV_ADDON, generic, normalized))
                            }
                        }
                    }

                    body.startsWith("[") -> {
                        val generic = parseGenericJsonChannels(
                            body = body,
                            prefix = prefix,
                            existingFavorites = existingFavorites,
                            reservedNumbers = reservedNumbers,
                            defaultLanguage = defaultLanguage,
                            fallbackNumberStart = fallbackNumberStart
                        )
                        if (generic.isEmpty()) {
                            ApiResult.Error("JSON feed contained no playable stream URLs.")
                        } else {
                            ApiResult.Success(ExtraImportResult(ExtraSourceKind.LIVE_TV_ADDON, generic, normalized))
                        }
                    }

                    else -> ApiResult.Error("Unsupported link content. Paste an M3U playlist, direct .m3u8/.mpd stream, or Live TV addon manifest.json URL.")
                }
            }
            is ApiResult.Error -> {
                // If user pasted a direct .m3u8/.mpd/.ts link whose server blocks plain GET or requires headers,
                // still allow adding it explicitly as a direct stream so ExoPlayer can try playing it!
                if (cleanPathLower.endsWith(".m3u8") || cleanPathLower.endsWith(".mpd") || cleanPathLower.endsWith(".ts")) {
                    val ch = buildSingleStreamChannel(
                        url = normalized,
                        prefix = prefix,
                        customName = customName,
                        defaultLanguage = defaultLanguage,
                        existingFavorites = existingFavorites,
                        reservedNumbers = reservedNumbers,
                        fallbackNumberStart = fallbackNumberStart
                    )
                    ApiResult.Success(ExtraImportResult(ExtraSourceKind.DIRECT_STREAM, listOf(ch), normalized))
                } else {
                    resp
                }
            }
        }
    }

    internal fun buildSingleStreamChannel(
        url: String,
        prefix: String,
        customName: String? = null,
        defaultLanguage: AppLanguage = AppLanguage.TAMIL,
        existingFavorites: Set<String> = emptySet(),
        reservedNumbers: Set<Int> = emptySet(),
        fallbackNumberStart: Int = 4001
    ): Channel {
        val displayName = customName?.trim()?.takeIf { it.isNotEmpty() } ?: deriveNameFromStreamUrl(url)
        val id = "${prefix}stream"
        var number = fallbackNumberStart
        while (number in reservedNumbers) number++
        val noPipe = url.substringBefore('|').lowercase()
        val mime = when {
            noPipe.contains(".mpd") -> "application/dash+xml"
            noPipe.contains(".m3u8") -> "application/x-mpegURL"
            else -> ""
        }
        val (lang, audio) = M3uParser.inferLanguageAndAudio(
            tvgLang = "",
            tvgId = "",
            group = "",
            name = displayName,
            fallback = defaultLanguage
        )
        return Channel(
            id = id,
            channelNumber = number,
            name = displayName,
            logoUrl = "",
            streamUrl = url,
            language = lang,
            category = M3uParser.inferCategory(displayName),
            isHd = displayName.contains("HD", true) || displayName.contains("1080", true) || displayName.contains("720", true),
            isUhd4k = displayName.contains("4K", true) || displayName.contains("UHD", true),
            isFreeToAir = true,
            isFavorite = id in existingFavorites,
            availableAudioLanguages = audio,
            mimeType = mime
        )
    }

    private suspend fun fetchAndParseAddonManifest(
        manifestUrl: String,
        prefix: String,
        existingFavorites: Set<String>,
        reservedNumbers: Set<Int>,
        defaultLanguage: AppLanguage,
        fallbackNumberStart: Int,
        preloadedManifest: JSONObject? = null
    ): ApiResult<ExtraImportResult> {
        val manifest = preloadedManifest ?: when (val m = JioTvGoClient.fetchUrlText(manifestUrl)) {
            is ApiResult.Success -> runCatching { JSONObject(m.data.trimStart('\uFEFF')) }.getOrNull()
            is ApiResult.Error -> return m
        } ?: return ApiResult.Error("Addon manifest.json could not be parsed.")

        val baseUrl = manifestUrl.substringBefore('?').let {
            if (it.endsWith("/manifest.json", ignoreCase = true)) {
                it.substringBeforeLast("/manifest.json")
            } else {
                it.substringBeforeLast('/')
            }
        }
        val manifestName = manifest.optString("name").trim()
        val catalogs = manifest.optJSONArray("catalogs") ?: return ApiResult.Error("Addon manifest has no catalogs.")
        data class AddonCatalog(
            val type: String,
            val id: String,
            val name: String,
            val hasSkip: Boolean,
            val genreOptions: List<String>
        )
        val allValidCatalogs = mutableListOf<AddonCatalog>()
        val tvCatalogs = mutableListOf<AddonCatalog>()
        for (i in 0 until catalogs.length()) {
            val cat = catalogs.optJSONObject(i) ?: continue
            val type = cat.optString("type").trim()
            val id = cat.optString("id").trim()
            val catName = cat.optString("name").trim()
            if (type.isEmpty() || id.isEmpty()) continue
            var hasSkip = false
            val genreOptions = mutableListOf<String>()
            val extraArr = cat.optJSONArray("extra")
            if (extraArr != null) {
                for (j in 0 until extraArr.length()) {
                    val ex = extraArr.optJSONObject(j) ?: continue
                    val exName = ex.optString("name").trim().lowercase()
                    if (exName == "skip") hasSkip = true
                    if (exName == "genre") {
                        genreOptions += jsonArrayToList(ex.optJSONArray("options"))
                    }
                }
            }
            val parsedCat = AddonCatalog(type, id, catName, hasSkip, genreOptions.distinct())
            allValidCatalogs.add(parsedCat)
            if (type.lowercase() in supportedAddonTypes) {
                tvCatalogs.add(parsedCat)
            }
        }
        val selectedCatalogs = tvCatalogs.ifEmpty { allValidCatalogs }
        if (selectedCatalogs.isEmpty()) {
            return ApiResult.Error("Addon contains no Live TV / channel catalogs.")
        }

        // Prioritize catalogs mentioning Tamil or the user's default language so they are never truncated
        val prioritizedCatalogs = selectedCatalogs.sortedByDescending { cat ->
            val label = "${cat.name} ${cat.id} ${cat.genreOptions.joinToString(" ")}".lowercase()
            when {
                cat.name.lowercase().contains("tamil") || cat.id.lowercase().contains("tamil") -> 4
                cat.genreOptions.any { it.contains("tamil", true) } -> 3
                label.contains(defaultLanguage.displayName.lowercase()) -> 2
                else -> 0
            }
        }

        data class AddonMeta(val type: String, val metaId: String, val obj: JSONObject, val catalogLabel: String)
        val metas = mutableListOf<AddonMeta>()
        val seenMetaIds = mutableSetOf<String>()

        suspend fun fetchCatalogPages(cat: AddonCatalog, genreOption: String?, labelOverride: String) {
            var skip = 0
            var pagesFetched = 0
            while (pagesFetched < MAX_PAGES_PER_CATALOG && metas.size < MAX_ADDON_CHANNELS) {
                val extraParts = mutableListOf<String>()
                if (!genreOption.isNullOrBlank()) extraParts += "genre=${encodePath(genreOption)}"
                if (skip > 0) extraParts += "skip=$skip"
                val catUrl = if (extraParts.isEmpty()) {
                    "$baseUrl/catalog/${encodePath(cat.type)}/${encodePath(cat.id)}.json"
                } else {
                    "$baseUrl/catalog/${encodePath(cat.type)}/${encodePath(cat.id)}/${extraParts.joinToString("&")}.json"
                }
                val catResp = JioTvGoClient.fetchUrlText(catUrl)
                if (catResp !is ApiResult.Success) break
                val arr = runCatching { JSONObject(catResp.data.trimStart('\uFEFF')).optJSONArray("metas") }.getOrNull()
                    ?: break
                if (arr.length() == 0) break

                var addedThisPage = 0
                for (i in 0 until arr.length()) {
                    if (metas.size >= MAX_ADDON_CHANNELS) break
                    val obj = arr.optJSONObject(i) ?: continue
                    val metaId = obj.optString("id").trim()
                    if (metaId.isNotEmpty() && seenMetaIds.add(metaId)) {
                        metas.add(AddonMeta(cat.type, metaId, obj, labelOverride))
                        addedThisPage++
                    }
                }
                pagesFetched++
                val shouldPaginate = (cat.hasSkip || arr.length() >= MIN_PAGE_FOR_PAGINATION) && addedThisPage > 0
                if (!shouldPaginate) break
                skip += arr.length()
            }
        }

        val genreQueriesUsed = mutableListOf<String>()
        for (cat in prioritizedCatalogs.take(MAX_ADDON_CATALOGS)) {
            if (metas.size >= MAX_ADDON_CHANNELS) break
            val baseLabel = listOf(cat.name, cat.id).filter { it.isNotBlank() }.joinToString(" ")
            val matchingGenres = prioritizeGenreOptions(cat.genreOptions, defaultLanguage)
            if (matchingGenres.isNotEmpty()) {
                for (g in matchingGenres) {
                    if (metas.size >= MAX_ADDON_CHANNELS) break
                    genreQueriesUsed += g
                    fetchCatalogPages(cat, g, listOf(g, baseLabel).filter { it.isNotBlank() }.joinToString(" "))
                }
            }
            if (metas.size < MAX_ADDON_CHANNELS) {
                fetchCatalogPages(cat, null, baseLabel)
            }
        }
        if (metas.isEmpty()) {
            return ApiResult.Error("Addon catalog returned no Live TV channels.")
        }

        // Resolve Tamil / default-language metas FIRST so huge addons never drop them on timeout/cap
        val prioritizedMetas = metas.sortedByDescending { meta ->
            val obj = meta.obj
            val hint = "${meta.catalogLabel} ${obj.optString("name")} ${extractLanguageHint(obj)} ${jsonArrayToList(obj.optJSONArray("genres")).joinToString(" ")}".lowercase()
            when {
                hint.contains("tamil") || Regex("""\bta(m)?\b""").containsMatchIn(hint) -> 3
                hint.contains(defaultLanguage.displayName.lowercase()) -> 2
                else -> 0
            }
        }

        val semaphore = Semaphore(6)
        val resolvedRaw = coroutineScope {
            prioritizedMetas.map { meta ->
                async {
                    try {
                        val metaObj = meta.obj
                        val metaId = meta.metaId
                        val name = metaObj.optString("name").ifBlank { metaId }
                        val logo = metaObj.optString("poster").ifBlank { metaObj.optString("logo") }
                        val genresList = jsonArrayToList(metaObj.optJSONArray("genres"))
                            .ifEmpty { jsonArrayToList(metaObj.optJSONArray("genre")) }
                        val genres = genresList.joinToString(";")
                        val langHint = extractLanguageHint(metaObj)
                        val description = metaObj.optString("description").trim()
                        val effectiveGroup = listOf(genres, meta.catalogLabel)
                            .filter { it.isNotBlank() }
                            .joinToString(";")
                        val extraContext = listOf(description, manifestName)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")

                        val inlineStream = metaObj.optString("streamUrl")
                            .ifBlank { metaObj.optString("url") }
                        val streamUrl = if (inlineStream.startsWith("http", true)) {
                            inlineStream
                        } else {
                            semaphore.withPermit {
                                val sUrl = "$baseUrl/stream/${encodePath(meta.type)}/${encodePath(metaId)}.json"
                                when (val sResp = JioTvGoClient.fetchUrlText(sUrl)) {
                                    is ApiResult.Success -> pickStreamUrlFromAddonJson(sResp.data)
                                    is ApiResult.Error -> ""
                                }
                            }
                        }
                        if (streamUrl.isBlank()) return@async null

                        val (lang, audio) = M3uParser.inferLanguageAndAudio(
                            tvgLang = langHint,
                            tvgId = metaId,
                            group = effectiveGroup,
                            name = name,
                            fallback = defaultLanguage,
                            extraContext = extraContext
                        )
                        val noPipe = streamUrl.substringBefore('|').lowercase()
                        val mime = when {
                            noPipe.contains(".mpd") -> "application/dash+xml"
                            noPipe.contains(".m3u8") -> "application/x-mpegURL"
                            else -> ""
                        }
                        val safeMetaId = metaId.replace(Regex("[^a-zA-Z0-9._@-]+"), "_")
                        Triple(
                            "$prefix$safeMetaId",
                            streamUrl,
                            Channel(
                                id = "$prefix$safeMetaId",
                                channelNumber = 0,
                                name = name,
                                logoUrl = logo,
                                streamUrl = streamUrl,
                                language = lang,
                                category = M3uParser.inferCategory(genres.ifBlank { name }),
                                isHd = name.contains("HD", true) || name.contains("1080", true) || name.contains("720", true),
                                isUhd4k = name.contains("4K", true) || name.contains("UHD", true),
                                isFreeToAir = true,
                                isFavorite = "$prefix$safeMetaId" in existingFavorites,
                                availableAudioLanguages = audio,
                                mimeType = mime
                            )
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }

        if (resolvedRaw.isEmpty()) {
            return ApiResult.Error("Addon channels loaded, but none returned playable HTTP stream URLs.")
        }

        val usedNumbers = reservedNumbers.toMutableSet()
        val seenIds = mutableSetOf<String>()
        var nextNum = fallbackNumberStart
        val numbered = resolvedRaw.map { (_, _, ch) ->
            var id = ch.id
            var dup = 2
            while (!seenIds.add(id)) {
                id = "${ch.id}_$dup"
                dup++
            }
            while (nextNum in usedNumbers) nextNum++
            usedNumbers.add(nextNum)
            ch.copy(id = id, channelNumber = nextNum++, isFavorite = id in existingFavorites)
        }
        val tamilCount = numbered.count { it.language == AppLanguage.TAMIL }
        com.omnijtv.app.core.util.OmniDiagnosticsLogger.log(
            "ADDON",
            "Loaded \"$manifestName\": catalogs=${selectedCatalogs.size}, genres=${genreQueriesUsed.take(6)}, metas=${metas.size}, playable=${numbered.size}, tamil=$tamilCount"
        )
        return ApiResult.Success(ExtraImportResult(ExtraSourceKind.LIVE_TV_ADDON, numbered, manifestUrl))
    }

    /**
     * Picks genre options matching Tamil or the user's preferred language FIRST so huge multi-language
     * Stremio Live TV addons (like CNCVerse) fetch 100% of Tamil channels before any cap or pagination.
     */
    internal fun prioritizeGenreOptions(
        options: List<String>,
        defaultLanguage: AppLanguage
    ): List<String> {
        val defLower = defaultLanguage.displayName.lowercase()
        return options
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { opt ->
                val l = opt.lowercase()
                l.contains("tamil") ||
                    Regex("""\bta(m)?\b""").containsMatchIn(l) ||
                    (defLower.isNotBlank() && l.contains(defLower))
            }
            .distinctBy { it.lowercase() }
            .sortedByDescending { it.contains("tamil", ignoreCase = true) }
    }

    internal fun pickStreamUrlFromAddonJson(rawJson: String): String {
        val streams = runCatching { JSONObject(rawJson.trimStart('\uFEFF')).optJSONArray("streams") }.getOrNull()
            ?: return ""
        for (i in 0 until streams.length()) {
            val s = streams.optJSONObject(i) ?: continue
            val url = s.optString("url").trim()
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) continue
            val reqHeaders = s.optJSONObject("behaviorHints")
                ?.optJSONObject("proxyHeaders")
                ?.optJSONObject("request")
            val ua = reqHeaders?.optString("User-Agent").orEmpty()
                .ifBlank { reqHeaders?.optString("user-agent").orEmpty() }
            val ref = reqHeaders?.optString("Referer").orEmpty()
                .ifBlank { reqHeaders?.optString("referer").orEmpty() }
            if (url.contains('|') || (ua.isBlank() && ref.isBlank())) return url
            val parts = mutableListOf<String>()
            if (ua.isNotBlank()) parts += "User-Agent=${URLEncoder.encode(ua, "UTF-8")}"
            if (ref.isNotBlank()) parts += "Referer=${URLEncoder.encode(ref, "UTF-8")}"
            return if (parts.isEmpty()) url else "$url|${parts.joinToString("&")}"
        }
        return ""
    }

    internal fun parseGenericJsonChannels(
        body: String,
        prefix: String,
        existingFavorites: Set<String>,
        reservedNumbers: Set<Int>,
        defaultLanguage: AppLanguage,
        fallbackNumberStart: Int
    ): List<Channel> {
        val arr: JSONArray = when {
            body.trimStart().startsWith("[") -> runCatching { JSONArray(body) }.getOrNull()
            else -> runCatching {
                val obj = JSONObject(body)
                obj.optJSONArray("channels") ?: obj.optJSONArray("items") ?: obj.optJSONArray("metas")
            }.getOrNull()
        } ?: return emptyList()

        val usedNumbers = reservedNumbers.toMutableSet()
        val seenIds = mutableSetOf<String>()
        var nextNum = fallbackNumberStart
        val out = mutableListOf<Channel>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").ifBlank { o.optString("streamUrl") }.ifBlank { o.optString("stream") }.trim()
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) continue
            val name = o.optString("name").ifBlank { o.optString("title") }.ifBlank { deriveNameFromStreamUrl(url) }
            val logo = o.optString("logo").ifBlank { o.optString("poster") }.ifBlank { o.optString("tvgLogo") }
            val langHint = extractLanguageHint(o)
            val group = o.optString("group")
                .ifBlank { o.optString("category") }
                .ifBlank { jsonArrayToList(o.optJSONArray("genres")).joinToString(";") }
            val description = o.optString("description").trim()
            val rawId = o.optString("id").ifBlank { name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_') }
            var id = "$prefix$rawId"
            var dup = 2
            while (!seenIds.add(id)) {
                id = "${prefix}${rawId}_$dup"
                dup++
            }
            while (nextNum in usedNumbers) nextNum++
            usedNumbers.add(nextNum)
            val (lang, audio) = M3uParser.inferLanguageAndAudio(
                tvgLang = langHint,
                tvgId = rawId,
                group = group,
                name = name,
                fallback = defaultLanguage,
                extraContext = description
            )
            val noPipe = url.substringBefore('|').lowercase()
            val mime = when {
                noPipe.contains(".mpd") -> "application/dash+xml"
                noPipe.contains(".m3u8") -> "application/x-mpegURL"
                else -> ""
            }
            out += Channel(
                id = id,
                channelNumber = nextNum++,
                name = name,
                logoUrl = logo,
                streamUrl = url,
                language = lang,
                category = M3uParser.inferCategory(group.ifBlank { name }),
                isHd = name.contains("HD", true) || name.contains("1080", true),
                isUhd4k = name.contains("4K", true) || name.contains("UHD", true),
                isFreeToAir = true,
                isFavorite = id in existingFavorites,
                availableAudioLanguages = audio,
                mimeType = mime
            )
        }
        return out
    }

    internal fun extractLanguageHint(obj: JSONObject): String {
        val parts = mutableListOf<String>()
        listOf("language", "languages", "lang", "audioLanguage").forEach { key ->
            when (val raw = obj.opt(key)) {
                is JSONArray -> {
                    for (i in 0 until raw.length()) {
                        val s = raw.optString(i).trim()
                        if (s.isNotEmpty()) parts += s
                    }
                }
                is String -> {
                    val s = raw.trim()
                    if (s.isNotEmpty()) parts += s
                }
            }
        }
        return parts.distinct().joinToString(",")
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { idx -> arr.optString(idx).takeIf { it.isNotBlank() } }
    }

    private fun encodePath(segment: String): String =
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
}
