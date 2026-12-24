package com.omnijtv.app.data.local

import android.content.Context
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import com.omnijtv.app.core.model.EpgProgram
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class SeedChannelDto(
    val id: String,
    val name: String,
    val logoUrl: String = "",
    val streamUrl: String,
    val language: String = "ENGLISH",
    val category: String = "ENTERTAINMENT",
    val isHd: Boolean = false,
    val isUhd4k: Boolean = false,
    val isFreeToAir: Boolean = true,
    val availableAudioLanguages: List<String> = listOf("orig")
)

@Serializable
private data class SeedEpgDto(
    val channelId: String,
    val currentTitle: String,
    val currentDesc: String = "",
    val nextTitle: String,
    val offsetMinutes: Int = -15,
    val durationMinutes: Int = 60
)

class SeedDataLoader(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    fun loadChannelNumberMapper(): ChannelNumberMapper {
        val raw = context.assets.open("channel_number_map.json")
            .bufferedReader()
            .use { it.readText() }
        return ChannelNumberMapper.fromJson(raw)
    }

    fun loadBundledIptvOrgTamilM3u(): String =
        context.assets.open("iptv_org_tamil.m3u")
            .bufferedReader()
            .use { it.readText() }

    fun loadSeedChannels(
        mapper: ChannelNumberMapper,
        existingFavorites: Set<String> = emptySet()
    ): List<Channel> {
        val raw = context.assets.open("sample_channels.json")
            .bufferedReader()
            .use { it.readText() }
        val dtos = json.decodeFromString<List<SeedChannelDto>>(raw)
        return dtos.mapIndexed { index, dto ->
            val canonicalId = mapper.resolveCanonicalId(dto.id, dto.name)
            val number = mapper.resolveChannelNumber(
                canonicalId = canonicalId,
                channelName = dto.name,
                fallbackSeed = 1001 + index
            )
            Channel(
                id = canonicalId,
                channelNumber = number,
                name = dto.name,
                logoUrl = dto.logoUrl,
                streamUrl = dto.streamUrl,
                language = runCatching { AppLanguage.valueOf(dto.language) }.getOrDefault(AppLanguage.ENGLISH),
                category = runCatching { ChannelCategory.valueOf(dto.category) }.getOrDefault(ChannelCategory.ENTERTAINMENT),
                isHd = dto.isHd,
                isUhd4k = dto.isUhd4k,
                isFreeToAir = dto.isFreeToAir,
                isFavorite = canonicalId in existingFavorites,
                availableAudioLanguages = dto.availableAudioLanguages.ifEmpty { listOf("orig") }
            )
        }.sortedBy { it.channelNumber }
    }

    fun loadSeedEpg(nowMs: Long = System.currentTimeMillis()): List<EpgProgram> {
        val raw = context.assets.open("sample_epg.json")
            .bufferedReader()
            .use { it.readText() }
        val dtos = json.decodeFromString<List<SeedEpgDto>>(raw)
        val programs = mutableListOf<EpgProgram>()
        dtos.forEach { dto ->
            val currentStart = nowMs + dto.offsetMinutes * 60_000L
            val currentEnd = currentStart + dto.durationMinutes * 60_000L
            val nextEnd = currentEnd + dto.durationMinutes * 60_000L

            programs += EpgProgram(
                id = "${dto.channelId}_cur",
                channelId = dto.channelId,
                title = dto.currentTitle,
                description = dto.currentDesc,
                startTimeMs = currentStart,
                endTimeMs = currentEnd
            )
            programs += EpgProgram(
                id = "${dto.channelId}_next",
                channelId = dto.channelId,
                title = dto.nextTitle,
                description = "Up next on ${dto.channelId}",
                startTimeMs = currentEnd,
                endTimeMs = nextEnd
            )
        }
        return programs
    }
}
