package com.omnijtv.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import com.omnijtv.app.core.model.EpgProgram

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val id: String,
    val channelNumber: Int,
    val name: String,
    val logoUrl: String,
    val streamUrl: String,
    val language: String,
    val category: String,
    val isHd: Boolean,
    val isUhd4k: Boolean,
    val isFreeToAir: Boolean,
    val isFavorite: Boolean,
    val availableAudioLanguages: String,
    val mimeType: String = "",
    val drmLicenseType: String = "",
    val drmLicenseUrl: String = ""
) {
    fun toDomain(): Channel = Channel(
        id = id,
        channelNumber = channelNumber,
        name = name,
        logoUrl = logoUrl,
        streamUrl = streamUrl,
        language = runCatching { AppLanguage.valueOf(language) }.getOrDefault(AppLanguage.ENGLISH),
        category = runCatching { ChannelCategory.valueOf(category) }.getOrDefault(ChannelCategory.ENTERTAINMENT),
        isHd = isHd,
        isUhd4k = isUhd4k,
        isFreeToAir = isFreeToAir,
        isFavorite = isFavorite,
        availableAudioLanguages = availableAudioLanguages
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("orig") },
        mimeType = mimeType,
        drmLicenseType = drmLicenseType,
        drmLicenseUrl = drmLicenseUrl
    )

    companion object {
        fun fromDomain(channel: Channel): ChannelEntity = ChannelEntity(
            id = channel.id,
            channelNumber = channel.channelNumber,
            name = channel.name,
            logoUrl = channel.logoUrl,
            streamUrl = channel.streamUrl,
            language = channel.language.name,
            category = channel.category.name,
            isHd = channel.isHd,
            isUhd4k = channel.isUhd4k,
            isFreeToAir = channel.isFreeToAir,
            isFavorite = channel.isFavorite,
            availableAudioLanguages = channel.availableAudioLanguages.joinToString(","),
            mimeType = channel.mimeType,
            drmLicenseType = channel.drmLicenseType,
            drmLicenseUrl = channel.drmLicenseUrl
        )
    }
}

@Entity(
    tableName = "epg_programs",
    indices = [
        Index(value = ["channelId"]),
        Index(value = ["startTimeMs"]),
        Index(value = ["endTimeMs"])
    ]
)
data class EpgEntity(
    @PrimaryKey val id: String,
    val channelId: String,
    val title: String,
    val description: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val category: String
) {
    fun toDomain(): EpgProgram = EpgProgram(
        id = id,
        channelId = channelId,
        title = title,
        description = description,
        startTimeMs = startTimeMs,
        endTimeMs = endTimeMs,
        category = category
    )

    companion object {
        fun fromDomain(program: EpgProgram): EpgEntity = EpgEntity(
            id = program.id,
            channelId = program.channelId,
            title = program.title,
            description = program.description,
            startTimeMs = program.startTimeMs,
            endTimeMs = program.endTimeMs,
            category = program.category
        )
    }
}
