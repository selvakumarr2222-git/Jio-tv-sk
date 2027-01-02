package com.omnijtv.app.ui.viewmodel

import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.core.model.EpgProgram

/**
 * Pure domain/index helper separating the master channel pool (`allChannels` / `O(1)` lookup map)
 * from the filtered UI pool (`displayedChannels`).
 */
object ChannelIndexEngine {

    fun buildNumberLookupMap(allChannels: List<Channel>): Map<Int, Channel> =
        allChannels.associateBy { it.channelNumber }

    fun findByChannelNumber(
        lookupMap: Map<Int, Channel>,
        number: Int
    ): Channel? = lookupMap[number]

    fun findPrefixMatches(
        allChannels: List<Channel>,
        digitPrefix: String,
        limit: Int = 5
    ): List<Channel> {
        if (digitPrefix.isBlank()) return emptyList()
        return allChannels
            .asSequence()
            .filter { it.channelNumber.toString().startsWith(digitPrefix) }
            .take(limit)
            .toList()
    }

    private val languageTokenRegex = Regex(
        """\b(tamil|telugu|hindi|english|malayalam|kannada|bengali|marathi|gujarati|punjabi|odia|assamese|bhojpuri|urdu|fhd|hd\+|hd|sd|4k|uhd|hevc|h265|h264|1080p|720p|576p|480p|360p|plus|\+)\b""",
        RegexOption.IGNORE_CASE
    )
    private val bracketTagRegex = Regex("""[\[(]([^\]\)]{0,24})[\])]""")
    private val leadingPrefixRegex = Regex("""^(in|ind|ta|tam|ml|mal|te|tel|kn|kan|hi|hin|en|eng)\s*[:|\-]\s*""", RegexOption.IGNORE_CASE)
    private val nonAlnumRegex = Regex("[^a-zA-Z0-9 ]")
    private val whitespaceRegex = Regex("\\s+")
    private val groupKeyCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun normalizeGroupKey(channel: Channel): String {
        val cacheKey = channel.id + "|" + channel.name
        groupKeyCache[cacheKey]?.let { return it }
        val base = channel.name
            .replace(leadingPrefixRegex, "")
            .replace(bracketTagRegex, " ")
            .replace(languageTokenRegex, " ")
            .replace(nonAlnumRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
            .lowercase()
            .ifEmpty { channel.name.lowercase().trim() }
        if (groupKeyCache.size > 4_000) groupKeyCache.clear()
        groupKeyCache[cacheKey] = base
        return base
    }

    /**
     * Produces a friendly human-readable source badge for a channel variant
     * (e.g. "JioTV Go", "IPTV-org", "CNCVerse", or domain/host of an extra M3U/addon link).
     */
    fun resolveSourceLabel(channel: Channel, additionalUrls: List<String> = emptyList()): String {
        val id = channel.id
        return when {
            id.startsWith("iptvorg_") -> "IPTV-org"
            id.startsWith("extra_") -> {
                val hashPrefix = id.substringAfter("extra_").substringBefore('_')
                val matchedUrl = additionalUrls.firstOrNull { url ->
                    val norm = url.trim()
                    Integer.toHexString(norm.lowercase().hashCode()).take(8) == hashPrefix
                }
                val urlLower = (matchedUrl ?: channel.streamUrl).lowercase()
                when {
                    urlLower.contains("cncverse") -> "CNCVerse"
                    urlLower.contains("iptv-org") -> "IPTV-org"
                    matchedUrl != null -> {
                        val host = runCatching { java.net.URI(matchedUrl.substringBefore('|')).host.orEmpty() }
                            .getOrDefault("")
                            .removePrefix("www.")
                        when {
                            host.isNotBlank() -> host.substringBefore('.').replaceFirstChar { it.uppercaseChar() }
                            urlLower.contains("manifest.json") -> "Live Addon"
                            else -> "Extra IPTV"
                        }
                    }
                    urlLower.contains("manifest.json") -> "Live Addon"
                    else -> "Extra IPTV"
                }
            }
            channel.streamUrl.contains("127.0.0.1:5001") ||
                channel.streamUrl.contains("jiotv", ignoreCase = true) ||
                channel.streamUrl.contains("/live/mpd/", ignoreCase = true) -> "JioTV Go"
            else -> "Primary"
        }
    }

    /**
     * Groups duplicate channels across multiple sources (e.g., JioTV Go, IPTV-org, CNCVerse) into
     * ONE representative entry while preserving ALL distinct stream variants so users can switch
     * sources anytime from the tile menu, Player Settings, or Error Card.
     */
    fun groupDuplicateChannelsWithSources(
        channels: List<Channel>,
        preferredLanguage: AppLanguage,
        preferredSourcesByKey: Map<String, String> = emptyMap()
    ): List<Pair<Channel, List<Channel>>> {
        if (channels.isEmpty()) return emptyList()
        return channels
            .groupBy { normalizeGroupKey(it) }
            .map { (groupKey, group) ->
                val distinctSources = group
                    .distinctBy { it.streamUrl.substringBefore('|').trim() }
                    .sortedWith(
                        compareByDescending<Channel> {
                            preferredLanguage != AppLanguage.ALL && it.language == preferredLanguage
                        }
                            .thenByDescending { !it.id.startsWith("iptvorg_") && !it.id.startsWith("extra_") }
                            .thenByDescending { it.isFavorite }
                            .thenByDescending { it.isUhd4k }
                            .thenByDescending { it.isHd }
                            .thenBy { it.channelNumber }
                    )
                if (distinctSources.size == 1) {
                    distinctSources.first() to distinctSources
                } else {
                    val mergedAudio = group
                        .flatMap { it.availableAudioLanguages + it.language.isoCode }
                        .map { it.lowercase() }
                        .distinct()
                    val anchor = distinctSources.first()
                    val preferredId = preferredSourcesByKey[groupKey]
                    val chosen = preferredId?.let { id -> distinctSources.firstOrNull { it.id == id } }
                        ?: anchor
                    chosen.copy(
                        channelNumber = anchor.channelNumber,
                        category = anchor.category,
                        isFavorite = group.any { it.isFavorite },
                        availableAudioLanguages = mergedAudio
                    ) to distinctSources
                }
            }
            .sortedBy { it.first.channelNumber }
    }

    /**
     * Collapses duplicate language/quality variants of the same network into ONE representative card.
     */
    fun groupDuplicateChannels(
        channels: List<Channel>,
        preferredLanguage: AppLanguage
    ): List<Channel> = groupDuplicateChannelsWithSources(channels, preferredLanguage).map { it.first }

    /**
     * Picks the channel to switch to when the currently playing channel is hidden/removed:
     * prefers the next visible channel after [removedId], falling back to the previous visible
     * channel if [removedId] was last, or null if no channels remain.
     */
    fun pickNextAfterRemoval(
        displayed: List<Channel>,
        removedId: String,
        hiddenIds: Set<String>
    ): Channel? {
        val removedIdx = displayed.indexOfFirst { it.id == removedId }
        if (removedIdx >= 0) {
            for (i in (removedIdx + 1) until displayed.size) {
                val candidate = displayed[i]
                if (candidate.id !in hiddenIds) return candidate
            }
            for (i in (removedIdx - 1) downTo 0) {
                val candidate = displayed[i]
                if (candidate.id !in hiddenIds) return candidate
            }
            return null
        }
        return displayed.firstOrNull { it.id !in hiddenIds }
    }

    private val explicitLanguageMap: Map<String, AppLanguage?> = mapOf(
        "tamil" to AppLanguage.TAMIL,
        "telugu" to AppLanguage.TELUGU,
        "hindi" to AppLanguage.HINDI,
        "english" to AppLanguage.ENGLISH,
        "malayalam" to AppLanguage.MALAYALAM,
        "kannada" to AppLanguage.KANNADA,
        "bengali" to AppLanguage.BENGALI,
        "bangla" to AppLanguage.BENGALI,
        "marathi" to AppLanguage.MARATHI,
        // Languages not in AppLanguage enum: never treat as multi-audio for Tamil/etc.
        "odia" to null,
        "oriya" to null,
        "gujarati" to null,
        "punjabi" to null,
        "assamese" to null,
        "bhojpuri" to null,
        "urdu" to null,
        "nepali" to null,
        "kashmiri" to null,
        "rajasthani" to null,
        "haryanvi" to null,
        "konkani" to null,
        "maithili" to null,
        "marwari" to null,
        "sanskrit" to null,
        "malay" to null,
        "malaysia" to null,
        "bahasa" to null,
        "sinhala" to null,
        "berita rtm" to null,
        "monara tv" to null
    )

    // Pre-compiled ONCE at startup (zero per-channel Regex allocation!)
    private val explicitLanguageRegex = Regex(
        """\b(${explicitLanguageMap.keys.joinToString("|") { Regex.escape(it) }})\b""",
        RegexOption.IGNORE_CASE
    )

    private fun hasConflictingExplicitLanguage(channelName: String, target: AppLanguage): Boolean {
        var sawAny = false
        for (match in explicitLanguageRegex.findAll(channelName)) {
            sawAny = true
            if (explicitLanguageMap[match.value.lowercase()] == target) {
                return false
            }
        }
        return sawAny
    }

    fun matchesLanguage(
        channel: Channel,
        languageFilter: AppLanguage,
        includeMultiAudio: Boolean = false
    ): Boolean {
        if (languageFilter == AppLanguage.ALL) return true
        if (hasConflictingExplicitLanguage(channel.name, languageFilter)) return false
        if (channel.language == languageFilter) return true
        return includeMultiAudio &&
            channel.availableAudioLanguages.any { it.equals(languageFilter.isoCode, ignoreCase = true) }
    }

    fun isCrossLanguageSwitch(
        channel: Channel,
        activeBrowsingFilter: AppLanguage,
        includeMultiAudio: Boolean = false
    ): Boolean {
        return !matchesLanguage(channel, activeBrowsingFilter, includeMultiAudio)
    }

    fun applyCustomOrder(
        channels: List<Channel>,
        customOrder: List<String>
    ): List<Channel> {
        if (customOrder.isEmpty()) return channels
        val rank = customOrder.withIndex().associate { (index, id) -> id to index }
        return channels.sortedWith(
            compareBy<Channel> { rank[it.id] ?: Int.MAX_VALUE }
                .thenBy { it.channelNumber }
        )
    }

    fun filterChannels(
        allChannels: List<Channel>,
        epgByChannel: Map<String, List<EpgProgram>>,
        languageFilter: AppLanguage,
        categoryFilter: ChannelCategory,
        freeToAirOnly: Boolean,
        searchQuery: String = "",
        groupLanguagesTogether: Boolean = true,
        includeMultiAudio: Boolean = false,
        hiddenChannelIds: Set<String> = emptySet(),
        customChannelOrder: List<String> = emptyList(),
        customCategoryChannelIds: Set<String> = emptySet(),
        preferredChannelSources: Map<String, String> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): List<ChannelWithEpg> {
        val normalizedQuery = searchQuery.trim().lowercase()

        // If user types a numeric search query in the search bar, also match across ALL languages
        val numericQuery = normalizedQuery.toIntOrNull()

        val filtered = allChannels
            .asSequence()
            .filter { channel ->
                if (numericQuery != null) {
                    channel.channelNumber.toString().contains(normalizedQuery)
                } else if (categoryFilter == ChannelCategory.MY_LIST) {
                    // User's custom category ALWAYS spans ALL languages!
                    val notHidden = channel.id !in hiddenChannelIds
                    val inMyList = channel.id in customCategoryChannelIds
                    val textMatches = normalizedQuery.isEmpty() ||
                        channel.name.lowercase().contains(normalizedQuery) ||
                        channel.channelNumber.toString().contains(normalizedQuery)
                    notHidden && inMyList && textMatches
                } else {
                    val notHidden = channel.id !in hiddenChannelIds
                    val langMatches = matchesLanguage(channel, languageFilter, includeMultiAudio)
                    val ftaMatches = !freeToAirOnly || channel.isFreeToAir
                    val categoryMatches = when (categoryFilter) {
                        ChannelCategory.ALL -> true
                        ChannelCategory.FAVORITES -> channel.isFavorite
                        ChannelCategory.MY_LIST -> channel.id in customCategoryChannelIds
                        else -> channel.category == categoryFilter
                    }
                    val textMatches = normalizedQuery.isEmpty() ||
                        channel.name.lowercase().contains(normalizedQuery) ||
                        channel.channelNumber.toString().contains(normalizedQuery)

                    notHidden && langMatches && ftaMatches && categoryMatches && textMatches
                }
            }
            .toList()

        // Always build a cross-source map by normalized name across visible channels so even
        // when switching directly from Player/Error Card or ungrouped views, all sources remain reachable!
        val visibleByGroupKey = allChannels
            .asSequence()
            .filter { it.id !in hiddenChannelIds }
            .groupBy { normalizeGroupKey(it) }

        val groupedWithSources: List<Pair<Channel, List<Channel>>> =
            if (groupLanguagesTogether && numericQuery == null) {
                groupDuplicateChannelsWithSources(filtered, languageFilter, preferredChannelSources)
            } else {
                filtered.map { ch -> ch to (visibleByGroupKey[normalizeGroupKey(ch)].orEmpty().distinctBy { it.streamUrl.substringBefore('|').trim() }) }
            }

        val sourcesById = groupedWithSources.associate { (ch, srcs) -> ch.id to srcs }
        val grouped = groupedWithSources.map { it.first }

        val finalPool = if (customChannelOrder.isNotEmpty() && numericQuery == null) {
            applyCustomOrder(grouped, customChannelOrder)
        } else {
            grouped
        }

        return finalPool.map { channel ->
            val sources = sourcesById[channel.id].orEmpty().ifEmpty { listOf(channel) }
            val programs = epgByChannel[channel.id].orEmpty()
                .ifEmpty {
                    // Reuse EPG from another source variant (e.g., JioTV Go EPG when watching CNCVerse/IPTV)
                    sources.firstNotNullOfOrNull { v -> epgByChannel[v.id]?.takeIf { it.isNotEmpty() } }.orEmpty()
                }
                .sortedBy { it.startTimeMs }
            val current = programs.firstOrNull { it.isAiringAt(nowMs) }
            val next = programs.firstOrNull { it.startTimeMs > nowMs }
            ChannelWithEpg(
                channel = channel,
                currentProgram = current,
                nextProgram = next,
                dayPrograms = programs,
                alternateSources = sources
            )
        }
    }

    fun computeCategoryCounts(
        allChannels: List<Channel>,
        languageFilter: AppLanguage,
        freeToAirOnly: Boolean,
        groupLanguagesTogether: Boolean = true,
        includeMultiAudio: Boolean = false,
        hiddenChannelIds: Set<String> = emptySet(),
        customCategoryChannelIds: Set<String> = emptySet()
    ): Map<ChannelCategory, Int> {
        val rawScoped = allChannels.filter { channel ->
            channel.id !in hiddenChannelIds &&
                matchesLanguage(channel, languageFilter, includeMultiAudio) &&
                (!freeToAirOnly || channel.isFreeToAir)
        }
        val scoped = if (groupLanguagesTogether) {
            groupDuplicateChannels(rawScoped, languageFilter)
        } else {
            rawScoped
        }
        val counts = mutableMapOf<ChannelCategory, Int>()
        counts[ChannelCategory.ALL] = scoped.size
        counts[ChannelCategory.FAVORITES] = scoped.count { it.isFavorite }
        counts[ChannelCategory.MY_LIST] = allChannels.count {
            it.id !in hiddenChannelIds && it.id in customCategoryChannelIds
        }
        ChannelCategory.entries
            .filter {
                it != ChannelCategory.ALL &&
                    it != ChannelCategory.FAVORITES &&
                    it != ChannelCategory.MY_LIST
            }
            .forEach { cat ->
                counts[cat] = scoped.count { it.category == cat }
            }
        return counts
    }

    fun resolveNextChannel(
        currentChannel: Channel?,
        displayed: List<Channel>,
        allChannels: List<Channel>,
        delta: Int
    ): Channel? {
        if (allChannels.isEmpty()) return null
        if (currentChannel == null) return displayed.firstOrNull() ?: allChannels.firstOrNull()

        val inDisplayedIdx = displayed.indexOfFirst { it.id == currentChannel.id }
        val pool = if (inDisplayedIdx >= 0 && displayed.isNotEmpty()) displayed else allChannels
        val currentIndex = pool.indexOfFirst { it.id == currentChannel.id }
        if (currentIndex < 0) return pool.firstOrNull()

        val nextIndex = ((currentIndex + delta) % pool.size + pool.size) % pool.size
        return pool[nextIndex]
    }
}
