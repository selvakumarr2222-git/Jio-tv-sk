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
        """\b(tamil|telugu|hindi|english|malayalam|kannada|bengali|marathi|gujarati|punjabi|odia|assamese|bhojpuri|urdu|hd\+|hd|sd|4k|uhd|plus|\+)\b""",
        RegexOption.IGNORE_CASE
    )
    private val nonAlnumRegex = Regex("[^a-zA-Z0-9 ]")
    private val whitespaceRegex = Regex("\\s+")

    fun normalizeGroupKey(channel: Channel): String {
        val base = channel.name
            .replace(languageTokenRegex, " ")
            .replace(nonAlnumRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
            .lowercase()
        return base.ifEmpty { channel.name.lowercase().trim() }
    }

    /**
     * Collapses duplicate language/quality variants of the same network (e.g., "Discovery Kids",
     * "Discovery Kids Tamil", "Discovery Kids Hindi") into ONE representative card, preferring:
     * 1. Channel matching [preferredLanguage]
     * 2. Favorite channel
     * 3. Higher quality (4K > HD > SD)
     * 4. Lower channel number
     */
    fun groupDuplicateChannels(
        channels: List<Channel>,
        preferredLanguage: AppLanguage
    ): List<Channel> {
        if (channels.isEmpty()) return emptyList()
        return channels
            .groupBy { normalizeGroupKey(it) }
            .values
            .map { group ->
                if (group.size == 1) {
                    group.first()
                } else {
                    val mergedAudio = group
                        .flatMap { it.availableAudioLanguages + it.language.isoCode }
                        .map { it.lowercase() }
                        .distinct()
                    val best = group.sortedWith(
                        compareByDescending<Channel> {
                            preferredLanguage != AppLanguage.ALL && it.language == preferredLanguage
                        }
                            .thenByDescending { !it.id.startsWith("iptvorg_") && !it.id.startsWith("extra_") }
                            .thenByDescending { it.isFavorite }
                            .thenByDescending { it.isUhd4k }
                            .thenByDescending { it.isHd }
                            .thenBy { it.channelNumber }
                    ).first()
                    best.copy(availableAudioLanguages = mergedAudio)
                }
            }
            .sortedBy { it.channelNumber }
    }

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

        val grouped = if (groupLanguagesTogether && numericQuery == null) {
            groupDuplicateChannels(filtered, languageFilter)
        } else {
            filtered
        }

        val finalPool = if (customChannelOrder.isNotEmpty() && numericQuery == null) {
            applyCustomOrder(grouped, customChannelOrder)
        } else {
            grouped
        }

        return finalPool.map { channel ->
            val programs = epgByChannel[channel.id].orEmpty().sortedBy { it.startTimeMs }
            val current = programs.firstOrNull { it.isAiringAt(nowMs) }
            val next = programs.firstOrNull { it.startTimeMs > nowMs }
            ChannelWithEpg(
                channel = channel,
                currentProgram = current,
                nextProgram = next,
                dayPrograms = programs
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
