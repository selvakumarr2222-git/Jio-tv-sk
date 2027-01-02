package com.omnijtv.app.data.local

import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import java.net.URLEncoder

/**
 * Parses standard IPTV #EXTM3U playlists while preserving exact JioTV+ channel numbering
 * via [ChannelNumberMapper], plus optional #EXTVLCOPT / http-user-agent / http-referrer headers
 * used by iptv-org playlists.
 */
object M3uParser {

    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")
    private val displayNoiseRegex = Regex("""\s*(\(\d{3,4}p\)|\[[^\]]+\]|\(India\))""", RegexOption.IGNORE_CASE)

    fun parse(
        m3uContent: String,
        mapper: ChannelNumberMapper,
        existingFavorites: Set<String> = emptySet(),
        defaultLanguage: AppLanguage? = null,
        idPrefix: String = "",
        fallbackNumberStart: Int = 1001,
        reservedNumbers: Set<Int> = emptySet(),
        cleanDisplayNames: Boolean = false
    ): List<Channel> {
        val lines = m3uContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val result = mutableListOf<Channel>()
        val usedInBatch = reservedNumbers.toMutableSet()
        val seenIds = mutableSetOf<String>()
        var pendingMeta: ExtInfMeta? = null
        var pendingManifestType = ""
        var pendingLicenseType = ""
        var pendingLicenseKey = ""
        var pendingUserAgent = ""
        var pendingReferrer = ""
        var fallbackCounter = fallbackNumberStart.coerceAtLeast(1001)

        for (line in lines) {
            when {
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingMeta = parseExtInf(line)
                    pendingManifestType = ""
                    pendingLicenseType = ""
                    pendingLicenseKey = ""
                    pendingUserAgent = sanitizeHeaderValue(pendingMeta.httpUserAgent)
                    pendingReferrer = sanitizeHeaderValue(pendingMeta.httpReferrer)
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':', "").trim()
                    val eq = opt.indexOf('=')
                    if (eq > 0) {
                        val key = opt.substring(0, eq).trim().lowercase()
                        val value = sanitizeHeaderValue(opt.substring(eq + 1).trim())
                        when (key) {
                            "http-user-agent" -> if (value.isNotEmpty()) pendingUserAgent = value
                            "http-referrer", "http-referer" -> if (value.isNotEmpty()) pendingReferrer = value
                        }
                    }
                }
                line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    val prop = line.substringAfter(':', "").trim()
                    val key = prop.substringBefore('=', "").trim().lowercase()
                    val value = prop.substringAfter('=', "").trim()
                    when (key) {
                        "inputstream.adaptive.manifest_type" -> pendingManifestType = value.lowercase()
                        "inputstream.adaptive.license_type" -> pendingLicenseType = value
                        "inputstream.adaptive.license_key" -> pendingLicenseKey = value
                    }
                }
                !line.startsWith("#") && pendingMeta != null -> {
                    val meta = pendingMeta
                    val cleanedName = if (cleanDisplayNames) {
                        meta.name.replace(displayNoiseRegex, "").replace(Regex("\\s+"), " ").trim()
                            .ifEmpty { meta.name }
                    } else {
                        meta.name
                    }
                    val rawBaseId = if (idPrefix.isNotEmpty()) {
                        val raw = meta.tvgId?.trim()?.takeIf { it.isNotEmpty() }
                            ?: cleanedName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                        "$idPrefix$raw"
                    } else {
                        mapper.resolveCanonicalId(meta.tvgId, cleanedName)
                    }
                    // Ensure unique IDs inside a single playlist so Compose Lazy keys never crash
                    var baseId = rawBaseId
                    var dupIdx = 2
                    while (!seenIds.add(baseId)) {
                        baseId = "${rawBaseId}_$dupIdx"
                        dupIdx++
                    }

                    var number = if (idPrefix.isNotEmpty()) {
                        var candidate = fallbackCounter
                        while (candidate in usedInBatch) candidate++
                        candidate
                    } else {
                        mapper.resolveChannelNumber(
                            canonicalId = baseId,
                            channelName = cleanedName,
                            fallbackSeed = fallbackCounter
                        )
                    }
                    if (idPrefix.isEmpty() && !mapper.isExactMapped(baseId)) {
                        while (number in usedInBatch) number++
                    }
                    usedInBatch.add(number)
                    if (idPrefix.isNotEmpty() || !mapper.isExactMapped(baseId)) {
                        fallbackCounter = number + 1
                    }

                    val is4k = meta.name.contains("4K", ignoreCase = true) ||
                        meta.name.contains("UHD", ignoreCase = true) ||
                        meta.name.contains("2160", ignoreCase = true)
                    val isHd = is4k ||
                        meta.name.contains("HD", ignoreCase = true) ||
                        meta.name.contains("1080p", ignoreCase = true) ||
                        meta.name.contains("720p", ignoreCase = true)

                    val finalStreamUrl = buildStreamUrlWithHeaders(
                        rawUrl = line,
                        userAgent = pendingUserAgent,
                        referrer = pendingReferrer
                    )
                    val cleanUrlNoPipe = finalStreamUrl.substringBefore('|')
                    val resolvedMime = when {
                        pendingManifestType == "mpd" || pendingManifestType == "dash" ||
                            cleanUrlNoPipe.contains("/live/mpd/", true) || cleanUrlNoPipe.contains(".mpd", true) ->
                            "application/dash+xml"
                        pendingManifestType == "hls" || cleanUrlNoPipe.contains(".m3u8", true) || cleanUrlNoPipe.contains("/live/", true) ->
                            "application/x-mpegURL"
                        else -> ""
                    }

                    val inferred = inferLanguageAndAudio(
                        tvgLang = meta.tvgLanguage,
                        tvgId = meta.tvgId.orEmpty(),
                        group = meta.groupTitle,
                        name = cleanedName,
                        fallback = defaultLanguage ?: AppLanguage.ENGLISH
                    )
                    val primaryLang = inferred.first
                    val audioLangs = inferred.second

                    result += Channel(
                        id = baseId,
                        channelNumber = number,
                        name = cleanedName,
                        logoUrl = meta.tvgLogo,
                        streamUrl = finalStreamUrl,
                        language = primaryLang,
                        category = inferCategory(meta.tvgType.ifBlank { meta.groupTitle }),
                        isHd = isHd,
                        isUhd4k = is4k,
                        isFreeToAir = !meta.groupTitle.contains("pay", ignoreCase = true),
                        isFavorite = baseId in existingFavorites,
                        availableAudioLanguages = audioLangs,
                        mimeType = resolvedMime,
                        drmLicenseType = pendingLicenseType,
                        drmLicenseUrl = pendingLicenseKey
                    )
                    pendingMeta = null
                    pendingManifestType = ""
                    pendingLicenseType = ""
                    pendingLicenseKey = ""
                    pendingUserAgent = ""
                    pendingReferrer = ""
                }
            }
        }
        return result.sortedBy { it.channelNumber }
    }

    private fun sanitizeHeaderValue(raw: String): String {
        var v = raw.trim()
        // Fix malformed iptv-org lines like http-user-agent="#EXTVLCOPT:http-user-agent=Mozilla/5.0..."
        while (v.startsWith("#EXTVLCOPT:", ignoreCase = true)) {
            v = v.substringAfter('=', "").trim()
        }
        return v
    }

    private fun buildStreamUrlWithHeaders(
        rawUrl: String,
        userAgent: String,
        referrer: String
    ): String {
        if (rawUrl.contains('|') || (userAgent.isBlank() && referrer.isBlank())) return rawUrl
        val parts = mutableListOf<String>()
        if (userAgent.isNotBlank()) {
            parts += "User-Agent=${URLEncoder.encode(userAgent, "UTF-8")}"
        }
        if (referrer.isNotBlank()) {
            parts += "Referer=${URLEncoder.encode(referrer, "UTF-8")}"
        }
        return if (parts.isEmpty()) rawUrl else "$rawUrl|${parts.joinToString("&")}"
    }

    private fun parseExtInf(line: String): ExtInfMeta {
        val attrs = attrRegex.findAll(line).associate {
            it.groupValues[1].lowercase() to it.groupValues[2]
        }
        val displayName = line.substringAfterLast(',', "").trim().ifEmpty {
            attrs["tvg-name"].orEmpty().ifEmpty { "Unknown Channel" }
        }
        return ExtInfMeta(
            tvgId = attrs["tvg-id"],
            tvgLogo = attrs["tvg-logo"].orEmpty(),
            tvgLanguage = attrs["tvg-language"].orEmpty(),
            tvgType = attrs["tvg-type"].orEmpty(),
            groupTitle = attrs["group-title"].orEmpty(),
            httpUserAgent = attrs["http-user-agent"].orEmpty(),
            httpReferrer = attrs["http-referrer"].orEmpty().ifBlank { attrs["http-referer"].orEmpty() },
            name = displayName
        )
    }

    private val langTokenSplitRegex = Regex("""[,;/\s|_]+""")
    private val tamilScriptRegex = Regex("""[\u0B80-\u0BFF]""")
    private val langWordPatterns: List<Pair<Regex, AppLanguage>> = listOf(
        Regex("""\btamil\b""", RegexOption.IGNORE_CASE) to AppLanguage.TAMIL,
        Regex("""\bhindi\b""", RegexOption.IGNORE_CASE) to AppLanguage.HINDI,
        Regex("""\bmalayalam\b""", RegexOption.IGNORE_CASE) to AppLanguage.MALAYALAM,
        Regex("""\btelugu\b""", RegexOption.IGNORE_CASE) to AppLanguage.TELUGU,
        Regex("""\bkannada\b""", RegexOption.IGNORE_CASE) to AppLanguage.KANNADA,
        Regex("""\b(bengali|bangla)\b""", RegexOption.IGNORE_CASE) to AppLanguage.BENGALI,
        Regex("""\bmarathi\b""", RegexOption.IGNORE_CASE) to AppLanguage.MARATHI,
        Regex("""\benglish\b""", RegexOption.IGNORE_CASE) to AppLanguage.ENGLISH
    )

    // Well-known Malayalam networks that often omit tvg-language="mal" in community M3U playlists
    private val knownMalayalamRegex = Regex(
        """\b(asianet|mazhavil|manorama|mmtv|flowers tv|kairali|mathrubhumi|amrita tv|jeevan tv|kaumudy|reporter tv|twenty ?four|24 news|safari tv|media ?one|jaihind|surya tv|surya movies|surya music|surya comedy|kiran tv|we tv|janam tv|news18 kerala|dd malayalam)\b""",
        RegexOption.IGNORE_CASE
    )
    // Malaysian / Malay (ms) networks & non-Tamil Sri Lankan/global feeds that sometimes slip into tam.m3u
    private val explicitTamilProtectRegex = Regex("""\b(tamil|suriya tv|suriyan tv|tamil janam)\b""", RegexOption.IGNORE_CASE)
    private val nonTamilMalayRegex = Regex(
        """\b(malay|malaysia|bahasa|berita rtm|tv1|tv2|okey|sukan rtm|tv6|awani|bernama|monara tv|tv derana|hiru tv|sirasa)\b""",
        RegexOption.IGNORE_CASE
    )
    // Note: intentionally exclude "ind" because addons frequently put ISO-3166 country code "IND" (India) in metadata!
    private val nonTamilTokenRegex = Regex("""^(ms|msa|may|malay|bahasa|si|sin|sinhala|ur|urd|urdu|pa|pan|punjabi|gu|guj|gujarati|or|ori|odia|oriya|as|asm|assamese|id|indonesian)$""", RegexOption.IGNORE_CASE)
    private val knownEnglishHindiRegex = Regex(
        """\b(movies now|ndtv good times|travelxp|dd sports)\b""",
        RegexOption.IGNORE_CASE
    )
    private val countryOnlyTokenRegex = Regex("""^(in|ind|india|us|usa|uk|gbr|sg|sgp|my|mys|lk|lka|ae|are|ca|can|au|aus)$""", RegexOption.IGNORE_CASE)

    private fun inferLanguageFromToken(token: String): AppLanguage? = when (token.lowercase()) {
        "ta", "tam", "tamil" -> AppLanguage.TAMIL
        "hi", "hin", "hindi" -> AppLanguage.HINDI
        "ml", "mal", "malayalam" -> AppLanguage.MALAYALAM
        "te", "tel", "telugu" -> AppLanguage.TELUGU
        "kn", "kan", "kannada" -> AppLanguage.KANNADA
        "bn", "ben", "bengali", "bangla" -> AppLanguage.BENGALI
        "mr", "mar", "marathi" -> AppLanguage.MARATHI
        "en", "eng", "english" -> AppLanguage.ENGLISH
        else -> null
    }

    internal fun inferLanguageAndAudio(
        tvgLang: String,
        tvgId: String = "",
        group: String,
        name: String,
        fallback: AppLanguage = AppLanguage.TAMIL,
        extraContext: String = ""
    ): Pair<AppLanguage, List<String>> {
        val groupAndName = "$group $name"
        val hasExplicitTamil = explicitTamilProtectRegex.containsMatchIn(groupAndName) ||
            tamilScriptRegex.containsMatchIn(groupAndName)
        val hasExplicitNameTamil = explicitTamilProtectRegex.containsMatchIn(name) ||
            tamilScriptRegex.containsMatchIn(name)
        val idLower = tvgId.lowercase()
        val isMalaysianRtmOrFeed = idLower.contains(".my@") && !hasExplicitTamil
        val tokens = if (tvgLang.isNotBlank()) {
            tvgLang.split(langTokenSplitRegex)
                .map { it.trim().trim('[', ']', '"', '\'') }
                .filter { it.isNotEmpty() && !countryOnlyTokenRegex.matches(it) }
        } else {
            emptyList()
        }

        // Gather ALL recognized language tokens (so "en,ta" never drops Tamil!)
        val matchedLangs = mutableListOf<AppLanguage>()
        val nonTamilCodes = mutableListOf<String>()
        for (token in tokens) {
            if (nonTamilTokenRegex.matches(token)) {
                nonTamilCodes += token.lowercase().take(2)
                continue
            }
            val matched = inferLanguageFromToken(token)
            if (matched != null && matched !in matchedLangs) {
                matchedLangs += matched
            }
        }

        // 1. Explicit ISO / language tags from metadata
        if (matchedLangs.isNotEmpty()) {
            val primary = when {
                // If channel name/group/catalog explicitly says Tamil and metadata only says generic English or includes Tamil
                hasExplicitTamil && (AppLanguage.TAMIL in matchedLangs || matchedLangs.all { it == AppLanguage.ENGLISH }) ->
                    AppLanguage.TAMIL
                // Prefer non-English regional language when both English & a regional language are listed (e.g., "en,ta")
                AppLanguage.ENGLISH in matchedLangs && matchedLangs.size > 1 ->
                    matchedLangs.first { it != AppLanguage.ENGLISH }
                else -> matchedLangs.first()
            }
            val mergedAudio = (inferAudioLanguages(name, primary) + matchedLangs.map { it.isoCode } + nonTamilCodes).distinct()
            return primary to mergedAudio
        }
        if (nonTamilCodes.isNotEmpty() && !hasExplicitTamil) {
            return AppLanguage.ENGLISH to nonTamilCodes.distinct()
        }

        // 2. Explicit Malay / Malaysian RTM feeds (keep out of Tamil filter!)
        if ((isMalaysianRtmOrFeed || nonTamilMalayRegex.containsMatchIn(groupAndName)) && !hasExplicitTamil) {
            return AppLanguage.ENGLISH to listOf("ms")
        }

        // 3. Explicit Tamil Unicode script in channel name or context
        if (hasExplicitNameTamil) {
            return AppLanguage.TAMIL to inferAudioLanguages(name, AppLanguage.TAMIL)
        }

        // 4. Explicit language words in group or channel name (takes priority over generic catalog description)
        for ((pattern, lang) in langWordPatterns) {
            if (pattern.containsMatchIn(groupAndName)) {
                return lang to inferAudioLanguages(name, lang)
            }
        }

        // 5. Known Malayalam networks (e.g. Asianet, Surya TV, Manorama, etc.) — protect Tamil Suriya TV / Tamil Janam
        if (!hasExplicitTamil && knownMalayalamRegex.containsMatchIn(name)) {
            return AppLanguage.MALAYALAM to listOf("ml")
        }

        // 6. Known pan-India English/Hindi channels mislabeled in community Tamil playlists
        if (!hasExplicitTamil && knownEnglishHindiRegex.containsMatchIn(name)) {
            return AppLanguage.ENGLISH to listOf("en", "hi")
        }

        // 7. Extra addon context (catalog.name / catalog.id / description / manifest.name)
        if (extraContext.isNotBlank()) {
            if (tamilScriptRegex.containsMatchIn(extraContext)) {
                return AppLanguage.TAMIL to inferAudioLanguages(name, AppLanguage.TAMIL)
            }
            for ((pattern, lang) in langWordPatterns) {
                if (pattern.containsMatchIn(extraContext)) {
                    return lang to inferAudioLanguages(name, lang)
                }
            }
        }

        return fallback to inferAudioLanguages(name, fallback)
    }

    internal fun inferLanguage(
        tvgLang: String,
        group: String,
        name: String,
        fallback: AppLanguage = AppLanguage.ENGLISH
    ): AppLanguage = inferLanguageAndAudio(tvgLang, "", group, name, fallback).first

    /**
     * JioTV's M3U `#EXTINF` only lists one primary `tvg-language`, even for pan-India
     * multi-audio kids/infotainment/movie networks (Hungama, Super Hungama, Disney,
     * Cartoon Network, Pogo, Nick, Discovery, Nat Geo, History TV18, etc.).
     * Enrich `availableAudioLanguages` so they show under Tamil/Telugu/Malayalam/Kannada/etc.
     */
    fun inferAudioLanguages(channelName: String, primary: AppLanguage): List<String> {
        val n = channelName.lowercase()
        val excludedEnglishOnly = listOf(
            "international", "science", "turbo", "people", "music", "select", "prime", "world"
        )
        if (excludedEnglishOnly.any { n.contains(it) }) {
            return listOf(primary.isoCode)
        }
        val panIndiaKidsMultiAudio = listOf(
            "hungama", "super hungama", "disney channel", "disney junior", "marvel hq",
            "cartoon network", "pogo", "nickelodeon", "nick jr", "nick junior", "nick hd",
            "nick", "sonic", "sony yay", "discovery kids"
        )
        val multiAudioSportsAndInfo = listOf(
            "sony sports ten 4", "ten 4", "discovery channel", "animal planet", "history tv18"
        )
        val southMultiAudio = listOf(
            "etv bal bharat", "gubbare", "chutti"
        )
        val base = mutableListOf(primary.isoCode)
        val hasExplicitRegionalName = listOf(
            "tamil", "telugu", "kannada", "malayalam", "malay", "malaysia", "bengali", "bangla",
            "marathi", "hindi", "english", "odia", "oriya", "gujarati",
            "punjabi", "assamese", "bhojpuri", "urdu", "nepali", "kashmiri",
            "rajasthani", "haryanvi", "konkani", "maithili", "marwari", "sanskrit", "sinhala"
        ).any { n.contains(it) }
        when {
            !hasExplicitRegionalName && panIndiaKidsMultiAudio.any { n.contains(it) } -> {
                listOf("en", "hi", "ta", "te", "ml", "kn", "bn", "mr").forEach {
                    if (it !in base) base.add(it)
                }
            }
            !hasExplicitRegionalName && multiAudioSportsAndInfo.any { n.contains(it) } -> {
                listOf("en", "hi", "ta", "te", "ml", "kn").forEach {
                    if (it !in base) base.add(it)
                }
            }
            !hasExplicitRegionalName && southMultiAudio.any { n.contains(it) } -> {
                listOf("ta", "te", "ml", "kn", "hi", "en").forEach {
                    if (it !in base) base.add(it)
                }
            }
        }
        return base
    }

    internal fun inferCategory(group: String): ChannelCategory {
        val normalized = group.lowercase()
        return when {
            normalized.contains("sport") -> ChannelCategory.SPORTS
            normalized.contains("news") -> ChannelCategory.NEWS
            normalized.contains("movie") -> ChannelCategory.MOVIES
            normalized.contains("kid") -> ChannelCategory.KIDS
            normalized.contains("music") -> ChannelCategory.MUSIC
            normalized.contains("info") || normalized.contains("doc") -> ChannelCategory.INFOTAINMENT
            normalized.contains("devot") || normalized.contains("relig") -> ChannelCategory.DEVOTIONAL
            else -> ChannelCategory.ENTERTAINMENT
        }
    }

    private data class ExtInfMeta(
        val tvgId: String?,
        val tvgLogo: String,
        val tvgLanguage: String,
        val tvgType: String,
        val groupTitle: String,
        val httpUserAgent: String,
        val httpReferrer: String,
        val name: String
    )
}
