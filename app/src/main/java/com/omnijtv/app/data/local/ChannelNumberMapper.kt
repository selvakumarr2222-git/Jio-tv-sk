package com.omnijtv.app.data.local

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ChannelNumberMapConfig(
    val version: Int = 1,
    val provider: String = "JioTV+",
    val channels: Map<String, Int> = emptyMap(),
    val aliases: Map<String, String> = emptyMap()
)

/**
 * Resolves and preserves exact JioTV+ channel numbers across playlist refreshes.
 * Ensures mapped channels keep their canonical number and unmapped channels get
 * deterministic non-colliding fallback numbers starting at 1001.
 */
class ChannelNumberMapper(
    private val config: ChannelNumberMapConfig
) {
    private val usedNumbers = config.channels.values.toMutableSet()
    private val normalizedAliases: Map<String, String> =
        config.aliases.entries.associate { (k, v) -> normalize(k) to v }

    fun resolveCanonicalId(rawId: String?, channelName: String): String {
        val cleanedId = rawId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanedId != null && config.channels.containsKey(cleanedId)) {
            return cleanedId
        }
        val aliasHit = normalizedAliases[normalize(channelName)]
        if (aliasHit != null) {
            return aliasHit
        }
        return cleanedId ?: "custom_${normalize(channelName).replace(' ', '_')}"
    }

    fun resolveChannelNumber(canonicalId: String, channelName: String, fallbackSeed: Int = 1001): Int {
        config.channels[canonicalId]?.let { return it }
        normalizedAliases[normalize(channelName)]?.let { mappedId ->
            config.channels[mappedId]?.let { return it }
        }
        var candidate = fallbackSeed.coerceAtLeast(1001)
        while (candidate in usedNumbers) {
            candidate++
        }
        usedNumbers.add(candidate)
        return candidate
    }

    fun isExactMapped(canonicalId: String): Boolean = config.channels.containsKey(canonicalId)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(jsonText: String): ChannelNumberMapper {
            val parsed = json.decodeFromString(ChannelNumberMapConfig.serializer(), jsonText)
            return ChannelNumberMapper(parsed)
        }

        private fun normalize(value: String): String =
            value.lowercase()
                .replace(Regex("[^a-z0-9 ]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
    }
}
