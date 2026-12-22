package com.omnijtv.app.data.local

import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory

/**
 * Parses standard IPTV #EXTM3U playlists while preserving exact JioTV+ channel numbering
 * via [ChannelNumberMapper].
 */
object M3uParser {

    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")

    fun parse(
        m3uContent: String,
        mapper: ChannelNumberMapper,
        existingFavorites: Set<String> = emptySet()
    ): List<Channel> {
        val lines = m3uContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val result = mutableListOf<Channel>()
        var pendingMeta: ExtInfMeta? = null
        var pendingManifestType = ""
        var pendingLicenseType = ""
        var pendingLicenseKey = ""
        var fallbackCounter = 1001

        for (line in lines) {
            when {
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingMeta = parseExtInf(line)
                    pendingManifestType = ""
                    pendingLicenseType = ""
                    pendingLicenseKey = ""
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
                    val canonicalId = mapper.resolveCanonicalId(meta.tvgId, meta.name)
                    val number = mapper.resolveChannelNumber(
                        canonicalId = canonicalId,
                        channelName = meta.name,
                        fallbackSeed = fallbackCounter
                    )
                    if (!mapper.isExactMapped(canonicalId)) {
                        fallbackCounter = number + 1
                    }

                    val is4k = meta.name.contains("4K", ignoreCase = true) ||
                        meta.name.contains("UHD", ignoreCase = true) ||
                        meta.name.contains("2160", ignoreCase = true)
                    val isHd = is4k || meta.name.contains("HD", ignoreCase = true)

                    val resolvedMime = when {
                        pendingManifestType == "mpd" || pendingManifestType == "dash" ||
                            line.contains("/live/mpd/", true) || line.contains(".mpd", true) ->
                            "application/dash+xml"
                        pendingManifestType == "hls" || line.contains(".m3u8", true) || line.contains("/live/", true) ->
                            "application/x-mpegURL"
                        else -> ""
                    }

                    val primaryLang = inferLanguage(meta.tvgLanguage, meta.groupTitle, meta.name)
                    val audioLangs = inferAudioLanguages(meta.name, primaryLang)

                    result += Channel(
                        id = canonicalId,
                        channelNumber = number,
                        name = meta.name,
                        logoUrl = meta.tvgLogo,
                        streamUrl = line,
                        language = primaryLang,
                        category = inferCategory(meta.tvgType.ifBlank { meta.groupTitle }),
                        isHd = isHd,
                        isUhd4k = is4k,
                        isFreeToAir = !meta.groupTitle.contains("pay", ignoreCase = true),
                        isFavorite = canonicalId in existingFavorites,
                        availableAudioLanguages = audioLangs,
                        mimeType = resolvedMime,
                        drmLicenseType = pendingLicenseType,
                        drmLicenseUrl = pendingLicenseKey
                    )
                    pendingMeta = null
                    pendingManifestType = ""
                    pendingLicenseType = ""
                    pendingLicenseKey = ""
                }
            }
        }
        return result.sortedBy { it.channelNumber }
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
            name = displayName
        )
    }

    private fun inferLanguage(tvgLang: String, group: String, name: String): AppLanguage {
        val combined = "$tvgLang $group $name".lowercase()
        return when {
            combined.contains("tamil") || combined.contains("ta") && tvgLang.equals("ta", true) -> AppLanguage.TAMIL
            combined.contains("hindi") || tvgLang.equals("hi", true) -> AppLanguage.HINDI
            combined.contains("malayalam") || tvgLang.equals("ml", true) -> AppLanguage.MALAYALAM
            combined.contains("telugu") || tvgLang.equals("te", true) -> AppLanguage.TELUGU
            combined.contains("kannada") || tvgLang.equals("kn", true) -> AppLanguage.KANNADA
            combined.contains("bengali") || combined.contains("bangla") || tvgLang.equals("bn", true) -> AppLanguage.BENGALI
            combined.contains("marathi") || tvgLang.equals("mr", true) -> AppLanguage.MARATHI
            else -> AppLanguage.ENGLISH
        }
    }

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
            "tamil", "telugu", "kannada", "malayalam", "bengali", "bangla",
            "marathi", "hindi", "english", "odia", "oriya", "gujarati",
            "punjabi", "assamese", "bhojpuri", "urdu", "nepali", "kashmiri",
            "rajasthani", "haryanvi", "konkani", "maithili", "marwari", "sanskrit"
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

    private fun inferCategory(group: String): ChannelCategory {
        val normalized = group.lowercase()
        return when {
            normalized.contains("sport") -> ChannelCategory.SPORTS
            normalized.contains("news") -> ChannelCategory.NEWS
            normalized.contains("movie") -> ChannelCategory.MOVIES
            normalized.contains("kid") -> ChannelCategory.KIDS
            normalized.contains("music") -> ChannelCategory.MUSIC
            normalized.contains("info") || normalized.contains("doc") -> ChannelCategory.INFOTAINMENT
            normalized.contains("devot") -> ChannelCategory.DEVOTIONAL
            else -> ChannelCategory.ENTERTAINMENT
        }
    }

    private data class ExtInfMeta(
        val tvgId: String?,
        val tvgLogo: String,
        val tvgLanguage: String,
        val tvgType: String,
        val groupTitle: String,
        val name: String
    )
}
