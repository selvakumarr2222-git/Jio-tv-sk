package com.omnijtv.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class Channel(
    val id: String,
    val channelNumber: Int,
    val name: String,
    val logoUrl: String,
    val streamUrl: String,
    val language: AppLanguage,
    val category: ChannelCategory,
    val isHd: Boolean = false,
    val isUhd4k: Boolean = false,
    val isFreeToAir: Boolean = true,
    val isFavorite: Boolean = false,
    val availableAudioLanguages: List<String> = listOf("orig"),
    val mimeType: String = "",
    val drmLicenseType: String = "",
    val drmLicenseUrl: String = ""
) {
    val qualityBadge: String?
        get() = when {
            isUhd4k -> "4K UHD"
            isHd -> "HD"
            else -> null
        }
}

@Serializable
data class EpgProgram(
    val id: String,
    val channelId: String,
    val title: String,
    val description: String = "",
    val startTimeMs: Long,
    val endTimeMs: Long,
    val category: String = ""
) {
    fun progressFraction(nowMs: Long): Float {
        val duration = (endTimeMs - startTimeMs).coerceAtLeast(1L)
        return ((nowMs - startTimeMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    fun isAiringAt(nowMs: Long): Boolean = nowMs in startTimeMs until endTimeMs
}

data class ChannelWithEpg(
    val channel: Channel,
    val currentProgram: EpgProgram? = null,
    val nextProgram: EpgProgram? = null,
    val dayPrograms: List<EpgProgram> = emptyList(),
    val alternateSources: List<Channel> = emptyList()
)

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val appLanguage: AppLanguage = AppLanguage.TAMIL,
    val uiMode: UiMode = UiMode.OMNI,
    val defaultQuality: VideoQuality = VideoQuality.AUTO,
    val audioPriorityOrder: List<String> = listOf("ta", "en", "hi", "orig"),
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.AUTO,
    val remoteDpadMode: RemoteDpadMode = RemoteDpadMode.BOTH,
    val invertChannelDirection: Boolean = false,
    val preferHardwareDecoding: Boolean = true,
    val showEpg: Boolean = true,
    val freeToAirOnly: Boolean = false,
    val autoPlayLastChannel: Boolean = true,
    val lastWatchedChannelNumber: Int? = null,
    val bufferProfile: BufferProfile = BufferProfile.BALANCED,
    val maxRetryCount: Int = 5,
    val accessibilityScale: AccessibilityScale = AccessibilityScale.LARGE,
    val channelSourceType: ChannelSourceType = ChannelSourceType.DEMO,
    val jiotvGoServerUrl: String = "",
    val customM3uUrl: String = "",
    val isJioLoggedIn: Boolean = false,
    val jioPhoneLast4: String = "",
    val groupLanguagesTogether: Boolean = true,
    val includeMultiAudioInFilter: Boolean = true,
    val launchOnBoot: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val voiceEnhancementEnabled: Boolean = false,
    val volumeLevellingEnabled: Boolean = false,
    val hiddenChannelIds: Set<String> = emptySet(),
    val customChannelOrder: List<String> = emptyList(),
    val customChannelNumbers: Map<String, Int> = emptyMap(),
    val customAspectRatios: Map<String, AspectRatioMode> = emptyMap(),
    val customCategoryChannelIds: Set<String> = emptySet(),
    val includeIptvOrgTamil: Boolean = true,
    val previousWatchedChannelNumber: Int? = null,
    val additionalM3uUrls: List<String> = emptyList(),
    val useCompatibilityVideoView: Boolean = false,
    val deadIptvChannelIds: Set<String> = emptySet(),
    val fastChannelSwitchingEnabled: Boolean = true,
    val captureLogsEnabled: Boolean = true,
    val preferredChannelSources: Map<String, String> = emptyMap(),
    val preferHlsForJioTv: Boolean = false
)
