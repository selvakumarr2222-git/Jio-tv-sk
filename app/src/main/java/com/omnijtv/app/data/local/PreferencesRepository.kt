package com.omnijtv.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.omnijtv.app.core.model.AccessibilityScale
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.AppThemeMode
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.BufferProfile
import com.omnijtv.app.core.model.ChannelSourceType
import com.omnijtv.app.core.model.RemoteDpadMode
import com.omnijtv.app.core.model.UiMode
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "omni_jtv_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val UI_MODE = stringPreferencesKey("ui_mode")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val AUDIO_PRIORITY = stringPreferencesKey("audio_priority")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val REMOTE_DPAD_MODE = stringPreferencesKey("remote_dpad_mode")
        val INVERT_DIRECTION = booleanPreferencesKey("invert_direction")
        val PREFER_HW_DECODE = booleanPreferencesKey("prefer_hw_decode")
        val SHOW_EPG = booleanPreferencesKey("show_epg")
        val FTA_ONLY = booleanPreferencesKey("fta_only")
        val AUTO_PLAY_LAST = booleanPreferencesKey("auto_play_last")
        val LAST_CHANNEL_NUMBER = intPreferencesKey("last_channel_number")
        val BUFFER_PROFILE = stringPreferencesKey("buffer_profile")
        val MAX_RETRY_COUNT = intPreferencesKey("max_retry_count")
        val ACCESSIBILITY_SCALE = stringPreferencesKey("accessibility_scale")
        val CHANNEL_SOURCE_TYPE = stringPreferencesKey("channel_source_type")
        val JIOTV_GO_SERVER_URL = stringPreferencesKey("jiotv_go_server_url")
        val CUSTOM_M3U_URL = stringPreferencesKey("custom_m3u_url")
        val IS_JIO_LOGGED_IN = booleanPreferencesKey("is_jio_logged_in")
        val JIO_PHONE_LAST4 = stringPreferencesKey("jio_phone_last4")
        val GROUP_LANGUAGES_TOGETHER = booleanPreferencesKey("group_languages_together")
        val INCLUDE_MULTI_AUDIO_IN_FILTER = booleanPreferencesKey("include_multi_audio_in_filter")
        val LAUNCH_ON_BOOT = booleanPreferencesKey("launch_on_boot")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VOICE_ENHANCEMENT = booleanPreferencesKey("voice_enhancement")
        val VOLUME_LEVELLING = booleanPreferencesKey("volume_levelling")
        val HIDDEN_CHANNEL_IDS = stringPreferencesKey("hidden_channel_ids")
        val CUSTOM_CHANNEL_ORDER = stringPreferencesKey("custom_channel_order")
        val CUSTOM_CHANNEL_NUMBERS = stringPreferencesKey("custom_channel_numbers")
        val CUSTOM_ASPECT_RATIOS = stringPreferencesKey("custom_aspect_ratios")
        val CUSTOM_CATEGORY_IDS = stringPreferencesKey("custom_category_ids")
        val INCLUDE_IPTV_ORG_TAMIL = booleanPreferencesKey("include_iptv_org_tamil")
        val PREVIOUS_CHANNEL_NUMBER = intPreferencesKey("previous_channel_number")
        val ADDITIONAL_M3U_URLS = stringPreferencesKey("additional_m3u_urls")
        val USE_COMPAT_VIDEO_VIEW = booleanPreferencesKey("use_compat_video_view")
        val DEAD_IPTV_CHANNEL_IDS = stringPreferencesKey("dead_iptv_channel_ids")
        val FAST_CHANNEL_SWITCHING = booleanPreferencesKey("fast_channel_switching")
        val CAPTURE_LOGS = booleanPreferencesKey("capture_logs")
        val PREFERRED_CHANNEL_SOURCES = stringPreferencesKey("preferred_channel_sources")
        val PREFER_HLS_FOR_JIOTV = booleanPreferencesKey("prefer_hls_for_jiotv")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            appLanguage = enumOrDefault(prefs[Keys.APP_LANGUAGE], AppLanguage.TAMIL),
            uiMode = enumOrDefault(prefs[Keys.UI_MODE], UiMode.OMNI),
            defaultQuality = enumOrDefault(prefs[Keys.DEFAULT_QUALITY], VideoQuality.AUTO),
            audioPriorityOrder = prefs[Keys.AUDIO_PRIORITY]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.ifEmpty { null }
                ?: listOf("ta", "en", "hi", "orig"),
            aspectRatioMode = enumOrDefault(prefs[Keys.ASPECT_RATIO], AspectRatioMode.AUTO),
            remoteDpadMode = enumOrDefault(prefs[Keys.REMOTE_DPAD_MODE], RemoteDpadMode.BOTH),
            invertChannelDirection = prefs[Keys.INVERT_DIRECTION] ?: false,
            preferHardwareDecoding = prefs[Keys.PREFER_HW_DECODE] ?: true,
            showEpg = prefs[Keys.SHOW_EPG] ?: true,
            freeToAirOnly = prefs[Keys.FTA_ONLY] ?: false,
            autoPlayLastChannel = prefs[Keys.AUTO_PLAY_LAST] ?: true,
            lastWatchedChannelNumber = prefs[Keys.LAST_CHANNEL_NUMBER],
            bufferProfile = enumOrDefault(prefs[Keys.BUFFER_PROFILE], BufferProfile.BALANCED),
            maxRetryCount = prefs[Keys.MAX_RETRY_COUNT] ?: 5,
            accessibilityScale = enumOrDefault(prefs[Keys.ACCESSIBILITY_SCALE], AccessibilityScale.LARGE),
            channelSourceType = enumOrDefault(prefs[Keys.CHANNEL_SOURCE_TYPE], ChannelSourceType.DEMO),
            jiotvGoServerUrl = prefs[Keys.JIOTV_GO_SERVER_URL].orEmpty(),
            customM3uUrl = prefs[Keys.CUSTOM_M3U_URL].orEmpty(),
            isJioLoggedIn = prefs[Keys.IS_JIO_LOGGED_IN] ?: false,
            jioPhoneLast4 = prefs[Keys.JIO_PHONE_LAST4].orEmpty(),
            groupLanguagesTogether = prefs[Keys.GROUP_LANGUAGES_TOGETHER] ?: true,
            includeMultiAudioInFilter = prefs[Keys.INCLUDE_MULTI_AUDIO_IN_FILTER] ?: true,
            launchOnBoot = prefs[Keys.LAUNCH_ON_BOOT] ?: false,
            themeMode = enumOrDefault(prefs[Keys.THEME_MODE], AppThemeMode.DARK),
            voiceEnhancementEnabled = prefs[Keys.VOICE_ENHANCEMENT] ?: false,
            volumeLevellingEnabled = prefs[Keys.VOLUME_LEVELLING] ?: false,
            hiddenChannelIds = prefs[Keys.HIDDEN_CHANNEL_IDS]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet(),
            customChannelOrder = prefs[Keys.CUSTOM_CHANNEL_ORDER]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList(),
            customChannelNumbers = prefs[Keys.CUSTOM_CHANNEL_NUMBERS]
                ?.split("\n")
                ?.mapNotNull { line ->
                    val sep = line.lastIndexOf('=')
                    if (sep <= 0) null
                    else {
                        val id = line.substring(0, sep).trim()
                        val num = line.substring(sep + 1).trim().toIntOrNull()
                        if (id.isNotEmpty() && num != null && num > 0) id to num else null
                    }
                }
                ?.toMap()
                ?: emptyMap(),
            customAspectRatios = prefs[Keys.CUSTOM_ASPECT_RATIOS]
                ?.split("\n")
                ?.mapNotNull { line ->
                    val sep = line.lastIndexOf('=')
                    if (sep <= 0) null
                    else {
                        val id = line.substring(0, sep).trim()
                        val mode = runCatching {
                            enumValueOf<AspectRatioMode>(line.substring(sep + 1).trim())
                        }.getOrNull()
                        if (id.isNotEmpty() && mode != null) id to mode else null
                    }
                }
                ?.toMap()
                ?: emptyMap(),
            customCategoryChannelIds = prefs[Keys.CUSTOM_CATEGORY_IDS]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet(),
            includeIptvOrgTamil = prefs[Keys.INCLUDE_IPTV_ORG_TAMIL] ?: true,
            previousWatchedChannelNumber = prefs[Keys.PREVIOUS_CHANNEL_NUMBER],
            additionalM3uUrls = prefs[Keys.ADDITIONAL_M3U_URLS]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                ?: emptyList(),
            useCompatibilityVideoView = prefs[Keys.USE_COMPAT_VIDEO_VIEW] ?: false,
            deadIptvChannelIds = prefs[Keys.DEAD_IPTV_CHANNEL_IDS]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet(),
            fastChannelSwitchingEnabled = prefs[Keys.FAST_CHANNEL_SWITCHING] ?: true,
            captureLogsEnabled = prefs[Keys.CAPTURE_LOGS] ?: true,
            preferredChannelSources = prefs[Keys.PREFERRED_CHANNEL_SOURCES]
                ?.split("\n")
                ?.mapNotNull { line ->
                    val sep = line.lastIndexOf('=')
                    if (sep <= 0) null
                    else {
                        val key = line.substring(0, sep).trim()
                        val chId = line.substring(sep + 1).trim()
                        if (key.isNotEmpty() && chId.isNotEmpty()) key to chId else null
                    }
                }
                ?.toMap()
                ?: emptyMap(),
            preferHlsForJioTv = prefs[Keys.PREFER_HLS_FOR_JIOTV] ?: false
        )
    }

    suspend fun completeOnboarding(
        language: AppLanguage,
        quality: VideoQuality,
        audioPriority: List<String>
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = true
            prefs[Keys.APP_LANGUAGE] = language.name
            prefs[Keys.DEFAULT_QUALITY] = quality.name
            prefs[Keys.AUDIO_PRIORITY] = audioPriority.joinToString(",")
        }
    }

    suspend fun setAppLanguage(language: AppLanguage) = update { it[Keys.APP_LANGUAGE] = language.name }
    suspend fun setUiMode(mode: UiMode) = update { it[Keys.UI_MODE] = mode.name }
    suspend fun setDefaultQuality(quality: VideoQuality) = update { it[Keys.DEFAULT_QUALITY] = quality.name }
    suspend fun setAudioPriority(order: List<String>) = update {
        it[Keys.AUDIO_PRIORITY] = order.joinToString(",")
    }
    suspend fun setAspectRatioMode(mode: AspectRatioMode) = update { it[Keys.ASPECT_RATIO] = mode.name }
    suspend fun setRemoteDpadMode(mode: RemoteDpadMode) = update { it[Keys.REMOTE_DPAD_MODE] = mode.name }
    suspend fun setInvertChannelDirection(invert: Boolean) = update { it[Keys.INVERT_DIRECTION] = invert }
    suspend fun setPreferHardwareDecoding(preferHw: Boolean) = update { it[Keys.PREFER_HW_DECODE] = preferHw }
    suspend fun setShowEpg(show: Boolean) = update { it[Keys.SHOW_EPG] = show }
    suspend fun setFreeToAirOnly(ftaOnly: Boolean) = update { it[Keys.FTA_ONLY] = ftaOnly }
    suspend fun setAutoPlayLastChannel(autoPlay: Boolean) = update { it[Keys.AUTO_PLAY_LAST] = autoPlay }
    suspend fun setLastWatchedChannelNumber(number: Int) = update { it[Keys.LAST_CHANNEL_NUMBER] = number }
    suspend fun setBufferProfile(profile: BufferProfile) = update { it[Keys.BUFFER_PROFILE] = profile.name }
    suspend fun setMaxRetryCount(count: Int) = update { it[Keys.MAX_RETRY_COUNT] = count.coerceIn(0, 15) }
    suspend fun setAccessibilityScale(scale: AccessibilityScale) = update { it[Keys.ACCESSIBILITY_SCALE] = scale.name }
    suspend fun setJioTvGoConfig(serverUrl: String, loggedIn: Boolean, phoneLast4: String = "") = update {
        it[Keys.JIOTV_GO_SERVER_URL] = serverUrl.trim()
        it[Keys.IS_JIO_LOGGED_IN] = loggedIn
        if (phoneLast4.isNotEmpty()) it[Keys.JIO_PHONE_LAST4] = phoneLast4
        if (loggedIn) it[Keys.CHANNEL_SOURCE_TYPE] = ChannelSourceType.JIOTV_GO.name
    }
    suspend fun setCustomM3uSource(m3uUrl: String) = update {
        it[Keys.CUSTOM_M3U_URL] = m3uUrl.trim()
        it[Keys.CHANNEL_SOURCE_TYPE] = ChannelSourceType.CUSTOM_M3U.name
    }
    suspend fun setChannelSourceType(sourceType: ChannelSourceType) = update {
        it[Keys.CHANNEL_SOURCE_TYPE] = sourceType.name
        if (sourceType == ChannelSourceType.DEMO) {
            it[Keys.IS_JIO_LOGGED_IN] = false
        }
    }
    suspend fun setGroupLanguagesTogether(group: Boolean) = update {
        it[Keys.GROUP_LANGUAGES_TOGETHER] = group
    }
    suspend fun setIncludeMultiAudioInFilter(include: Boolean) = update {
        it[Keys.INCLUDE_MULTI_AUDIO_IN_FILTER] = include
    }
    suspend fun setLaunchOnBoot(enabled: Boolean) {
        update { it[Keys.LAUNCH_ON_BOOT] = enabled }
        // Mirror synchronously into SharedPreferences so BootReceiver can read instantaneously
        context.getSharedPreferences(BOOT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(BOOT_PREFS_KEY_LAUNCH, enabled)
            .apply()
    }
    suspend fun setThemeMode(mode: AppThemeMode) = update { it[Keys.THEME_MODE] = mode.name }
    suspend fun setVoiceEnhancementEnabled(enabled: Boolean) = update { it[Keys.VOICE_ENHANCEMENT] = enabled }
    suspend fun setVolumeLevellingEnabled(enabled: Boolean) = update { it[Keys.VOLUME_LEVELLING] = enabled }
    suspend fun setHiddenChannelIds(ids: Set<String>) = update {
        it[Keys.HIDDEN_CHANNEL_IDS] = ids.joinToString("\n")
    }
    suspend fun setCustomChannelOrder(order: List<String>) = update {
        it[Keys.CUSTOM_CHANNEL_ORDER] = order.joinToString("\n")
    }
    suspend fun setCustomChannelNumbers(numbers: Map<String, Int>) = update {
        it[Keys.CUSTOM_CHANNEL_NUMBERS] = numbers.entries
            .filter { (_, num) -> num > 0 }
            .joinToString("\n") { (id, num) -> "$id=$num" }
    }
    suspend fun setCustomAspectRatios(ratios: Map<String, AspectRatioMode>) = update {
        it[Keys.CUSTOM_ASPECT_RATIOS] = ratios.entries
            .joinToString("\n") { (id, mode) -> "$id=${mode.name}" }
    }
    suspend fun setCustomCategoryChannelIds(ids: Set<String>) = update {
        it[Keys.CUSTOM_CATEGORY_IDS] = ids.joinToString("\n")
    }
    suspend fun setIncludeIptvOrgTamil(include: Boolean) = update {
        it[Keys.INCLUDE_IPTV_ORG_TAMIL] = include
    }
    suspend fun setAdditionalM3uUrls(urls: List<String>) = update {
        it[Keys.ADDITIONAL_M3U_URLS] = urls
            .map { u -> u.trim() }
            .filter { u -> u.isNotEmpty() }
            .distinct()
            .joinToString("\n")
    }
    suspend fun setUseCompatibilityVideoView(enabled: Boolean) = update {
        it[Keys.USE_COMPAT_VIDEO_VIEW] = enabled
    }
    suspend fun setDeadIptvChannelIds(ids: Set<String>) = update {
        it[Keys.DEAD_IPTV_CHANNEL_IDS] = ids.joinToString("\n")
    }
    suspend fun setFastChannelSwitchingEnabled(enabled: Boolean) = update {
        it[Keys.FAST_CHANNEL_SWITCHING] = enabled
    }
    suspend fun setCaptureLogsEnabled(enabled: Boolean) = update {
        it[Keys.CAPTURE_LOGS] = enabled
    }
    suspend fun setPreferredChannelSources(sources: Map<String, String>) = update {
        it[Keys.PREFERRED_CHANNEL_SOURCES] = sources.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .joinToString("\n") { (k, v) -> "$k=$v" }
    }
    suspend fun setPreferHlsForJioTv(enabled: Boolean) = update {
        it[Keys.PREFER_HLS_FOR_JIOTV] = enabled
    }
    suspend fun setPreviousWatchedChannelNumber(number: Int) = update {
        it[Keys.PREVIOUS_CHANNEL_NUMBER] = number
    }

    suspend fun setLastAndPreviousChannelNumbers(last: Int, previous: Int?) = update {
        it[Keys.LAST_CHANNEL_NUMBER] = last
        if (previous != null) {
            it[Keys.PREVIOUS_CHANNEL_NUMBER] = previous
        }
    }

    suspend fun applyBackup(payload: SettingsBackupPayload) {
        update { prefs ->
            prefs[Keys.APP_LANGUAGE] = payload.appLanguage.name
            prefs[Keys.UI_MODE] = payload.uiMode.name
            prefs[Keys.THEME_MODE] = payload.themeMode.name
            prefs[Keys.ACCESSIBILITY_SCALE] = payload.accessibilityScale.name
            prefs[Keys.DEFAULT_QUALITY] = payload.defaultQuality.name
            prefs[Keys.AUDIO_PRIORITY] = payload.audioPriorityOrder.joinToString(",")
            prefs[Keys.ASPECT_RATIO] = payload.aspectRatioMode.name
            prefs[Keys.PREFER_HW_DECODE] = payload.preferHardwareDecoding
            prefs[Keys.BUFFER_PROFILE] = payload.bufferProfile.name
            prefs[Keys.MAX_RETRY_COUNT] = payload.maxRetryCount.coerceIn(0, 15)
            prefs[Keys.REMOTE_DPAD_MODE] = payload.remoteDpadMode.name
            prefs[Keys.INVERT_DIRECTION] = payload.invertChannelDirection
            prefs[Keys.SHOW_EPG] = payload.showEpg
            prefs[Keys.FTA_ONLY] = payload.freeToAirOnly
            prefs[Keys.GROUP_LANGUAGES_TOGETHER] = payload.groupLanguagesTogether
            prefs[Keys.INCLUDE_MULTI_AUDIO_IN_FILTER] = payload.includeMultiAudioInFilter
            prefs[Keys.AUTO_PLAY_LAST] = payload.autoPlayLastChannel
            prefs[Keys.LAUNCH_ON_BOOT] = payload.launchOnBoot
            prefs[Keys.VOICE_ENHANCEMENT] = payload.voiceEnhancementEnabled
            prefs[Keys.VOLUME_LEVELLING] = payload.volumeLevellingEnabled
            prefs[Keys.HIDDEN_CHANNEL_IDS] = payload.hiddenChannelIds.joinToString("\n")
            prefs[Keys.CUSTOM_CHANNEL_ORDER] = payload.customChannelOrder.joinToString("\n")
            prefs[Keys.CUSTOM_CHANNEL_NUMBERS] = payload.customChannelNumbers.entries
                .filter { (_, num) -> num > 0 }
                .joinToString("\n") { (id, num) -> "$id=$num" }
            prefs[Keys.CUSTOM_ASPECT_RATIOS] = payload.customAspectRatios.entries
                .joinToString("\n") { (id, mode) -> "$id=${mode.name}" }
            prefs[Keys.CUSTOM_CATEGORY_IDS] = payload.customCategoryChannelIds.joinToString("\n")
            prefs[Keys.INCLUDE_IPTV_ORG_TAMIL] = payload.includeIptvOrgTamil
            prefs[Keys.ADDITIONAL_M3U_URLS] = payload.additionalM3uUrls
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("\n")
            if (payload.customM3uUrl.isNotBlank()) {
                prefs[Keys.CUSTOM_M3U_URL] = payload.customM3uUrl.trim()
            }
            prefs[Keys.USE_COMPAT_VIDEO_VIEW] = payload.useCompatibilityVideoView
            prefs[Keys.DEAD_IPTV_CHANNEL_IDS] = payload.deadIptvChannelIds.joinToString("\n")
            prefs[Keys.FAST_CHANNEL_SWITCHING] = payload.fastChannelSwitchingEnabled
            prefs[Keys.CAPTURE_LOGS] = payload.captureLogsEnabled
            prefs[Keys.PREFERRED_CHANNEL_SOURCES] = payload.preferredChannelSources.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .joinToString("\n") { (k, v) -> "$k=$v" }
            prefs[Keys.PREFER_HLS_FOR_JIOTV] = payload.preferHlsForJioTv
        }
        context.getSharedPreferences(BOOT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(BOOT_PREFS_KEY_LAUNCH, payload.launchOnBoot)
            .apply()
    }

    companion object {
        const val BOOT_PREFS_NAME = "omni_jtv_boot"
        const val BOOT_PREFS_KEY_LAUNCH = "launch_on_boot"
    }

    private suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default
}
