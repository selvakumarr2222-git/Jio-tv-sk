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

    fun matchesLanguage(channel: Channel, languageFilter: AppLanguage): Boolean {
        if (languageFilter == AppLanguage.ALL) return true
        return channel.language == languageFilter ||
            channel.availableAudioLanguages.any { it.equals(languageFilter.isoCode, ignoreCase = true) }
    }

    fun isCrossLanguageSwitch(
        channel: Channel,
        activeBrowsingFilter: AppLanguage
    ): Boolean {
        return !matchesLanguage(channel, activeBrowsingFilter)
    }

    fun filterChannels(
        allChannels: List<Channel>,
        epgByChannel: Map<String, List<EpgProgram>>,
        languageFilter: AppLanguage,
        categoryFilter: ChannelCategory,
        freeToAirOnly: Boolean,
        searchQuery: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): List<ChannelWithEpg> {
        val normalizedQuery = searchQuery.trim().lowercase()

        // If user types a numeric search query in the search bar, also match across ALL languages
        val numericQuery = normalizedQuery.toIntOrNull()

        return allChannels
            .asSequence()
            .filter { channel ->
                if (numericQuery != null) {
                    channel.channelNumber.toString().contains(normalizedQuery)
                } else {
                    val langMatches = matchesLanguage(channel, languageFilter)
                    val ftaMatches = !freeToAirOnly || channel.isFreeToAir
                    val categoryMatches = when (categoryFilter) {
                        ChannelCategory.ALL -> true
                        ChannelCategory.FAVORITES -> channel.isFavorite
                        else -> channel.category == categoryFilter
                    }
                    val textMatches = normalizedQuery.isEmpty() ||
                        channel.name.lowercase().contains(normalizedQuery) ||
                        channel.channelNumber.toString().contains(normalizedQuery)

                    langMatches && ftaMatches && categoryMatches && textMatches
                }
            }
            .map { channel ->
                val programs = epgByChannel[channel.id].orEmpty()
                val current = programs.firstOrNull { it.isAiringAt(nowMs) }
                val next = programs.firstOrNull { it.startTimeMs > nowMs }
                ChannelWithEpg(
                    channel = channel,
                    currentProgram = current,
                    nextProgram = next
                )
            }
            .toList()
    }

    fun computeCategoryCounts(
        allChannels: List<Channel>,
        languageFilter: AppLanguage,
        freeToAirOnly: Boolean
    ): Map<ChannelCategory, Int> {
        val scoped = allChannels.filter { channel ->
            matchesLanguage(channel, languageFilter) &&
                (!freeToAirOnly || channel.isFreeToAir)
        }
        val counts = mutableMapOf<ChannelCategory, Int>()
        counts[ChannelCategory.ALL] = scoped.size
        counts[ChannelCategory.FAVORITES] = scoped.count { it.isFavorite }
        ChannelCategory.entries
            .filter { it != ChannelCategory.ALL && it != ChannelCategory.FAVORITES }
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
