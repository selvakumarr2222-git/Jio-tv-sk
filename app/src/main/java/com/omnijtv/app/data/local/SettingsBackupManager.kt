package com.omnijtv.app.data.local

import com.omnijtv.app.core.model.AccessibilityScale
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.AppThemeMode
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.BufferProfile
import com.omnijtv.app.core.model.RemoteDpadMode
import com.omnijtv.app.core.model.UiMode
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Shareable, privacy-safe snapshot of Omni JTV user settings, channel order,
 * hidden channels, and custom channel numbers.
 * Intentionally excludes Jio login status, phone number, tokens, and server secrets.
 */
@Serializable
data class SettingsBackupPayload(
    val version: Int = 1,
    val app: String = "OmniJTV",
    val appLanguage: AppLanguage = AppLanguage.TAMIL,
    val uiMode: UiMode = UiMode.OMNI,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val accessibilityScale: AccessibilityScale = AccessibilityScale.LARGE,
    val defaultQuality: VideoQuality = VideoQuality.AUTO,
    val audioPriorityOrder: List<String> = listOf("ta", "en", "hi", "orig"),
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.AUTO,
    val preferHardwareDecoding: Boolean = true,
    val bufferProfile: BufferProfile = BufferProfile.BALANCED,
    val maxRetryCount: Int = 5,
    val remoteDpadMode: RemoteDpadMode = RemoteDpadMode.BOTH,
    val invertChannelDirection: Boolean = false,
    val showEpg: Boolean = true,
    val freeToAirOnly: Boolean = false,
    val groupLanguagesTogether: Boolean = true,
    val includeMultiAudioInFilter: Boolean = true,
    val autoPlayLastChannel: Boolean = true,
    val launchOnBoot: Boolean = false,
    val voiceEnhancementEnabled: Boolean = false,
    val volumeLevellingEnabled: Boolean = false,
    val hiddenChannelIds: List<String> = emptyList(),
    val customChannelOrder: List<String> = emptyList(),
    val customChannelNumbers: Map<String, Int> = emptyMap(),
    val customAspectRatios: Map<String, AspectRatioMode> = emptyMap(),
    val customCategoryChannelIds: List<String> = emptyList(),
    val includeIptvOrgTamil: Boolean = true,
    val additionalM3uUrls: List<String> = emptyList(),
    val customM3uUrl: String = "",
    val useCompatibilityVideoView: Boolean = false,
    val deadIptvChannelIds: List<String> = emptyList(),
    val fastChannelSwitchingEnabled: Boolean = true,
    val captureLogsEnabled: Boolean = true,
    val preferredChannelSources: Map<String, String> = emptyMap(),
    val preferHlsForJioTv: Boolean = false
)

object SettingsBackupManager {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun exportToJson(prefs: UserPreferences): String {
        val payload = SettingsBackupPayload(
            appLanguage = prefs.appLanguage,
            uiMode = prefs.uiMode,
            themeMode = prefs.themeMode,
            accessibilityScale = prefs.accessibilityScale,
            defaultQuality = prefs.defaultQuality,
            audioPriorityOrder = prefs.audioPriorityOrder,
            aspectRatioMode = prefs.aspectRatioMode,
            preferHardwareDecoding = prefs.preferHardwareDecoding,
            bufferProfile = prefs.bufferProfile,
            maxRetryCount = prefs.maxRetryCount,
            remoteDpadMode = prefs.remoteDpadMode,
            invertChannelDirection = prefs.invertChannelDirection,
            showEpg = prefs.showEpg,
            freeToAirOnly = prefs.freeToAirOnly,
            groupLanguagesTogether = prefs.groupLanguagesTogether,
            includeMultiAudioInFilter = prefs.includeMultiAudioInFilter,
            autoPlayLastChannel = prefs.autoPlayLastChannel,
            launchOnBoot = prefs.launchOnBoot,
            voiceEnhancementEnabled = prefs.voiceEnhancementEnabled,
            volumeLevellingEnabled = prefs.volumeLevellingEnabled,
            hiddenChannelIds = prefs.hiddenChannelIds.toList(),
            customChannelOrder = prefs.customChannelOrder,
            customChannelNumbers = prefs.customChannelNumbers,
            customAspectRatios = prefs.customAspectRatios,
            customCategoryChannelIds = prefs.customCategoryChannelIds.toList(),
            includeIptvOrgTamil = prefs.includeIptvOrgTamil,
            additionalM3uUrls = prefs.additionalM3uUrls,
            customM3uUrl = prefs.customM3uUrl,
            useCompatibilityVideoView = prefs.useCompatibilityVideoView,
            deadIptvChannelIds = prefs.deadIptvChannelIds.toList(),
            fastChannelSwitchingEnabled = prefs.fastChannelSwitchingEnabled,
            captureLogsEnabled = prefs.captureLogsEnabled,
            preferredChannelSources = prefs.preferredChannelSources,
            preferHlsForJioTv = prefs.preferHlsForJioTv
        )
        return json.encodeToString(SettingsBackupPayload.serializer(), payload)
    }

    fun parseBackupJson(rawJson: String): Result<SettingsBackupPayload> = runCatching {
        val trimmed = rawJson
            .replace("\uFEFF", "")
            .trim()
        require(trimmed.startsWith("{")) { "Selected file is not a valid Omni JTV settings JSON." }
        json.decodeFromString(SettingsBackupPayload.serializer(), trimmed)
    }
}
