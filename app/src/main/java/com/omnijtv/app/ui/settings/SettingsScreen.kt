package com.omnijtv.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnijtv.app.core.model.AccessibilityScale
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.AppThemeMode
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.BufferProfile
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelSourceType
import com.omnijtv.app.core.model.RemoteDpadMode
import com.omnijtv.app.core.model.UiMode
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.player.AudioFxStatus
import com.omnijtv.app.server.EmbeddedJioTvGoService
import com.omnijtv.app.server.EmbeddedServerState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.ChannelNumberPill
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.tvFocusRing
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Concise, scannable Settings screen optimized for both phones and Android TV D-pad remotes.
 * Every option uses short clear labels and compact pills with zero text clutter or inline
 * keyboard-trapping fields.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    statusMessage: String?,
    isSourceBusy: Boolean,
    isEpgSyncing: Boolean = false,
    isCheckingIptvHealth: Boolean = false,
    iptvHealthStatus: String? = null,
    embeddedServerState: EmbeddedServerState,
    embeddedServerLog: String? = null,
    onStartEmbeddedServer: () -> Unit,
    onStopEmbeddedServer: () -> Unit,
    onDismissStatus: () -> Unit,
    onOpenJioLoginDialog: () -> Unit,
    onSyncJioTvGo: (serverUrl: String) -> Unit,
    onSyncEpg: () -> Unit = {},
    onSyncCustomM3uUrl: (m3uUrl: String) -> Unit,
    onSetUiMode: (UiMode) -> Unit,
    onSetAccessibilityScale: (AccessibilityScale) -> Unit,
    onSetAppLanguage: (AppLanguage) -> Unit,
    onSetDefaultQuality: (VideoQuality) -> Unit,
    onSetAspectRatioMode: (AspectRatioMode) -> Unit,
    onSetUseCompatibilityVideoView: (Boolean) -> Unit = {},
    onSetRemoteDpadMode: (RemoteDpadMode) -> Unit,
    onSetInvertChannelDirection: (Boolean) -> Unit,
    onSetPreferHardwareDecoding: (Boolean) -> Unit,
    onSetShowEpg: (Boolean) -> Unit,
    onSetFreeToAirOnly: (Boolean) -> Unit,
    onSetGroupLanguagesTogether: (Boolean) -> Unit,
    onSetIncludeMultiAudioInFilter: (Boolean) -> Unit,
    onSetAutoPlayLastChannel: (Boolean) -> Unit,
    onSetLaunchOnBoot: (Boolean) -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetVoiceEnhancementEnabled: (Boolean) -> Unit,
    onSetVolumeLevellingEnabled: (Boolean) -> Unit,
    audioFxStatus: AudioFxStatus,
    allChannels: List<Channel>,
    onHideChannel: (Channel) -> Unit = {},
    onRestoreChannel: (String) -> Unit,
    onRestoreAllHiddenChannels: () -> Unit,
    onResetCustomOrder: () -> Unit,
    onResetAllCustomNumbers: () -> Unit = {},
    onExportSettingsJson: () -> String = { "{}" },
    onSaveSettingsBackup: () -> Unit = {},
    onShareSettingsBackup: () -> Unit = {},
    onImportSettingsBackupFile: () -> Unit = {},
    onImportSettingsBackupJson: (String) -> Unit = {},
    onImportSettingsJsonSync: ((String) -> String)? = null,
    onSetBufferProfile: (BufferProfile) -> Unit,
    onSetMaxRetryCount: (Int) -> Unit,
    onSetAudioPriority: (List<String>) -> Unit,
    onImportM3u: (String) -> Unit,
    onResetCatalog: () -> Unit,
    onSetIncludeIptvOrgTamil: (Boolean) -> Unit = {},
    onSyncIptvOrgTamil: () -> Unit = {},
    onAddAdditionalM3uUrl: (String, String?, AppLanguage) -> Unit = { _, _, _ -> },
    onSyncAdditionalM3uUrl: (String) -> Unit = {},
    onRemoveAdditionalM3uUrl: (String) -> Unit = {},
    onCheckIptvHealth: () -> Unit = {},
    onRecheckDisabledIptv: () -> Unit = {},
    onEnableDeadIptvChannel: (String) -> Unit = {},
    onSetFastChannelSwitchingEnabled: (Boolean) -> Unit = {},
    onSetPreferHlsForJioTv: (Boolean) -> Unit = {},
    onSetCaptureLogsEnabled: (Boolean) -> Unit = {},
    onClearLogs: () -> Unit = {},
    onBuildLogsReport: () -> String = { "No logs available." },
    onShareLogs: () -> Unit = {},
    onBack: () -> Unit
) {
    val isTv = LocalIsTv.current
    var showM3uDialog by remember { mutableStateOf(false) }
    var m3uDraft by remember { mutableStateOf("") }
    var showAddExtraIptvDialog by remember { mutableStateOf(false) }
    var extraIptvUrlDraft by remember { mutableStateOf("") }
    var extraIptvNameDraft by remember { mutableStateOf("") }
    var extraIptvLangDraft by remember { mutableStateOf(AppLanguage.TAMIL) }
    var showPhoneTransferDialog by remember { mutableStateOf(false) }
    var showImportJsonDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var importJsonDraft by remember { mutableStateOf("") }
    var showManageChannelsDialog by remember { mutableStateOf(false) }
    var serverUrlInput by remember(preferences.jiotvGoServerUrl) {
        mutableStateOf(preferences.jiotvGoServerUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL })
    }
    var showAdvancedServerOptions by remember { mutableStateOf(false) }
    var customM3uUrlInput by remember(preferences.customM3uUrl) {
        mutableStateOf(preferences.customM3uUrl)
    }

    val targetServerUrl = serverUrlInput.trim().ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
    val canConnect = targetServerUrl != EmbeddedJioTvGoService.LOCAL_SERVER_URL ||
        embeddedServerState is EmbeddedServerState.Running

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OmniColors.Background)
    ) {
        // Header
        Surface(color = OmniColors.Surface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isTv) 32.dp else 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.tvFocusRing()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = OmniColors.TextPrimary
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Settings",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = scaledSp(22f)
                )
            }
        }

        if (statusMessage != null) {
            val isErrorBanner = statusMessage.contains("could not", ignoreCase = true) ||
                statusMessage.contains("failed", ignoreCase = true) ||
                statusMessage.contains("no valid", ignoreCase = true) ||
                statusMessage.contains("error", ignoreCase = true)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp),
                color = OmniColors.SurfaceElevated,
                border = BorderStroke(
                    1.dp,
                    if (isErrorBanner) OmniColors.DangerRed else OmniColors.PrimaryGold
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusMessage,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scaledSp(13f),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onDismissStatus,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .tvFocusRing()
                    ) {
                        Text("OK", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = if (isTv) 36.dp else 14.dp,
                vertical = 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Account & Source
            item {
                SettingsSectionCard(title = "Account & Source") {
                    val accountLabel = when (preferences.channelSourceType) {
                        ChannelSourceType.JIOTV_GO -> if (preferences.isJioLoggedIn && preferences.jioPhoneLast4.isNotEmpty()) {
                            "JioTV Go ••••${preferences.jioPhoneLast4}"
                        } else {
                            "JioTV Go"
                        }
                        ChannelSourceType.CUSTOM_M3U -> "Custom M3U"
                        ChannelSourceType.DEMO -> "Demo (Not signed in)"
                    }
                    val (serverLabel, serverColor) = when (embeddedServerState) {
                        is EmbeddedServerState.Running -> "Server Running" to OmniColors.PrimaryGold
                        is EmbeddedServerState.Starting -> "Server Starting..." to OmniColors.PrimaryGold
                        is EmbeddedServerState.Error -> "Server Error" to OmniColors.DangerRed
                        EmbeddedServerState.Stopped -> "Server Stopped" to OmniColors.TextMuted
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = accountLabel,
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(15f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (embeddedServerState is EmbeddedServerState.Starting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        color = OmniColors.PrimaryGold,
                                        strokeWidth = 2.dp
                                    )
                                }
                                Text(
                                    text = serverLabel,
                                    color = serverColor,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = scaledSp(12f)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    serverUrlInput = EmbeddedJioTvGoService.LOCAL_SERVER_URL
                                    onStartEmbeddedServer()
                                },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(34.dp)
                                    .tvFocusRing(),
                                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                            ) {
                                Text(
                                    text = if (embeddedServerState is EmbeddedServerState.Running) "Restart" else "Start",
                                    color = OmniColors.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(12f)
                                )
                            }
                            if (embeddedServerState is EmbeddedServerState.Running || embeddedServerState is EmbeddedServerState.Starting) {
                                OutlinedButton(
                                    onClick = onStopEmbeddedServer,
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(34.dp)
                                        .tvFocusRing(borderColor = OmniColors.DangerRed),
                                    border = BorderStroke(1.dp, OmniColors.DangerRed.copy(alpha = 0.7f))
                                ) {
                                    Text("Stop", color = OmniColors.DangerRed, fontSize = scaledSp(12f))
                                }
                            }
                        }
                    }

                    if (embeddedServerState is EmbeddedServerState.Error) {
                        val liveLog by EmbeddedJioTvGoService.logTail.collectAsStateWithLifecycle()
                        val effectiveLog = embeddedServerLog ?: liveLog
                        if (effectiveLog.isNotBlank()) {
                            Text(
                                text = effectiveLog.lines().lastOrNull { it.isNotBlank() }.orEmpty(),
                                color = OmniColors.DangerRed,
                                fontSize = scaledSp(11.5f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = onOpenJioLoginDialog,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .tvFocusRing(borderColor = Color.White)
                        ) {
                            Text(
                                text = if (preferences.isJioLoggedIn) "Edit Jio Number" else "Sign in Jio Number",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(13f)
                            )
                        }
                        OutlinedButton(
                            onClick = { onSyncJioTvGo(targetServerUrl) },
                            enabled = !isSourceBusy && canConnect,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                        ) {
                            Text("Sync Channels", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onSyncEpg,
                            enabled = !isEpgSyncing && canConnect,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                        ) {
                            Text(
                                text = if (isEpgSyncing) "Syncing..." else "Sync Guide",
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(12.5f)
                            )
                        }
                        OutlinedButton(
                            onClick = { showAdvancedServerOptions = !showAdvancedServerOptions },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                        ) {
                            Text(
                                text = if (showAdvancedServerOptions) "Hide Advanced" else "Advanced",
                                color = OmniColors.TextSecondary,
                                fontSize = scaledSp(12.5f)
                            )
                        }
                    }

                    if (showAdvancedServerOptions) {
                        val fieldColors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OmniColors.PrimaryGold,
                            unfocusedBorderColor = OmniColors.BorderSubtle,
                            focusedTextColor = OmniColors.TextPrimary,
                            unfocusedTextColor = OmniColors.TextPrimary,
                            focusedLabelColor = OmniColors.PrimaryGold,
                            unfocusedLabelColor = OmniColors.TextSecondary,
                            cursorColor = OmniColors.PrimaryGold,
                            focusedContainerColor = OmniColors.Background,
                            unfocusedContainerColor = OmniColors.Background
                        )
                        OutlinedTextField(
                            value = serverUrlInput,
                            onValueChange = { serverUrlInput = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Server URL") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            colors = fieldColors
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = customM3uUrlInput,
                                onValueChange = { customM3uUrlInput = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                label = { Text("M3U URL") },
                                colors = fieldColors
                            )
                            Button(
                                onClick = { onSyncCustomM3uUrl(customM3uUrlInput) },
                                enabled = !isSourceBusy && customM3uUrlInput.isNotBlank(),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.tvFocusRing(borderColor = Color.White),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OmniColors.PrimaryGold,
                                    contentColor = OmniColors.OnPrimaryGold
                                )
                            ) {
                                Text("Load", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }

                    if (isSourceBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = OmniColors.PrimaryGold,
                                strokeWidth = 2.dp
                            )
                            Text("Syncing...", color = OmniColors.TextSecondary, fontSize = scaledSp(12.5f))
                        }
                    }
                }
            }

            // 2. Appearance
            item {
                SettingsSectionCard(title = "Appearance") {
                    LabeledChipGroup(label = "Theme") {
                        AppThemeMode.entries.forEach { mode ->
                            ChoiceChipButton(
                                label = if (mode == AppThemeMode.SYSTEM) "System" else mode.label,
                                selected = preferences.themeMode == mode,
                                onClick = { onSetThemeMode(mode) }
                            )
                        }
                    }
                    LabeledChipGroup(label = "Layout") {
                        UiMode.entries.forEach { mode ->
                            ChoiceChipButton(
                                label = mode.title,
                                selected = preferences.uiMode == mode,
                                onClick = { onSetUiMode(mode) }
                            )
                        }
                    }
                    LabeledChipGroup(label = "Text Size") {
                        AccessibilityScale.entries.forEach { scale ->
                            ChoiceChipButton(
                                label = scale.label,
                                selected = preferences.accessibilityScale == scale,
                                onClick = { onSetAccessibilityScale(scale) }
                            )
                        }
                    }
                    CompactToggleRow(
                        title = "Show Program Guide (EPG)",
                        checked = preferences.showEpg,
                        onCheckedChange = onSetShowEpg
                    )
                }
            }

            // 3. Language & Filters
            item {
                SettingsSectionCard(title = "Language & Filters") {
                    LabeledChipGroup(label = "Browsing Language") {
                        AppLanguage.selectableBrowsingLanguages.forEach { lang ->
                            ChoiceChipButton(
                                label = if (lang == AppLanguage.ALL) "All" else lang.displayName,
                                selected = preferences.appLanguage == lang,
                                onClick = { onSetAppLanguage(lang) }
                            )
                        }
                    }
                    LabeledChipGroup(label = "Audio Priority") {
                        val audioPresets = listOf(
                            "Tamil" to listOf("ta", "en", "hi", "orig"),
                            "English" to listOf("en", "ta", "hi", "orig"),
                            "Hindi" to listOf("hi", "en", "ta", "orig"),
                            "Malayalam" to listOf("ml", "en", "ta", "orig"),
                            "Telugu" to listOf("te", "en", "ta", "orig")
                        )
                        audioPresets.forEach { (label, list) ->
                            ChoiceChipButton(
                                label = label,
                                selected = preferences.audioPriorityOrder == list,
                                onClick = { onSetAudioPriority(list) }
                            )
                        }
                    }
                    HorizontalDivider(color = OmniColors.BorderSubtle)
                    CompactToggleRow(
                        title = "Group Languages Together",
                        checked = preferences.groupLanguagesTogether,
                        onCheckedChange = onSetGroupLanguagesTogether
                    )
                    CompactToggleRow(
                        title = "Include Multi-Audio Channels",
                        checked = preferences.includeMultiAudioInFilter,
                        onCheckedChange = onSetIncludeMultiAudioInFilter
                    )
                    CompactToggleRow(
                        title = "Free-to-Air Only",
                        checked = preferences.freeToAirOnly,
                        onCheckedChange = onSetFreeToAirOnly
                    )
                }
            }

            // 4. Playback
            item {
                SettingsSectionCard(title = "Playback") {
                    LabeledChipGroup(label = "Video Quality") {
                        VideoQuality.entries.forEach { quality ->
                            val shortLabel = when (quality) {
                                VideoQuality.AUTO -> "Auto (4K)"
                                VideoQuality.UHD_4K -> "4K"
                                VideoQuality.FHD_1080P -> "1080p"
                                VideoQuality.HD_720P -> "720p"
                                VideoQuality.SD_480P -> "480p"
                                VideoQuality.LOW_360P -> "360p"
                            }
                            ChoiceChipButton(
                                label = shortLabel,
                                selected = preferences.defaultQuality == quality,
                                onClick = { onSetDefaultQuality(quality) }
                            )
                        }
                    }
                    LabeledChipGroup(label = "Aspect Ratio") {
                        AspectRatioMode.entries.forEach { mode ->
                            val shortLabel = when (mode) {
                                AspectRatioMode.AUTO -> "Auto"
                                AspectRatioMode.FIT -> "Fit"
                                AspectRatioMode.FILL -> "Fill"
                                AspectRatioMode.ZOOM -> "Zoom"
                            }
                            ChoiceChipButton(
                                label = shortLabel,
                                selected = preferences.aspectRatioMode == mode,
                                onClick = { onSetAspectRatioMode(mode) }
                            )
                        }
                    }
                    LabeledChipGroup(label = "Buffer") {
                        BufferProfile.entries.forEach { profile ->
                            val shortLabel = when (profile) {
                                BufferProfile.LOW_LATENCY -> "Fast"
                                BufferProfile.BALANCED -> "Balanced"
                                BufferProfile.HIGH_BUFFER -> "High"
                            }
                            ChoiceChipButton(
                                label = shortLabel,
                                selected = preferences.bufferProfile == profile,
                                onClick = { onSetBufferProfile(profile) }
                            )
                        }
                    }
                    HorizontalDivider(color = OmniColors.BorderSubtle)
                    CompactToggleRow(
                        title = "Fast channel switching",
                        checked = preferences.fastChannelSwitchingEnabled,
                        onCheckedChange = onSetFastChannelSwitchingEnabled
                    )
                    Text(
                        text = "While resting on a channel, gets neighboring channels ready so they open in about half the time.",
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(11.5f)
                    )
                    CompactToggleRow(
                        title = "Prefer HLS (HD, no DRM)",
                        checked = preferences.preferHlsForJioTv,
                        onCheckedChange = onSetPreferHlsForJioTv
                    )
                    Text(
                        text = "Plays JioTV HD streams without Widevine DRM — fixes blurry L3 quality and decoder errors on older TVs.",
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(11.5f)
                    )
                    CompactToggleRow(
                        title = "Hardware Decoding",
                        checked = preferences.preferHardwareDecoding,
                        onCheckedChange = onSetPreferHardwareDecoding
                    )
                    CompactToggleRow(
                        title = "TV Aspect Ratio Compatibility (TextureView)",
                        checked = preferences.useCompatibilityVideoView,
                        onCheckedChange = onSetUseCompatibilityVideoView
                    )
                    if (preferences.useCompatibilityVideoView) {
                        Text(
                            text = "Fixes Fit/Fill/Zoom on older TVs. Turn off if DRM channels show a black screen.",
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(11.5f)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Auto-Reconnect Retries (3s)",
                            color = OmniColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = scaledSp(14.5f)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onSetMaxRetryCount(preferences.maxRetryCount - 1) },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier
                                    .size(34.dp)
                                    .tvFocusRing(),
                                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                            ) {
                                Text("−", fontWeight = FontWeight.ExtraBold, color = OmniColors.TextPrimary)
                            }
                            Text(
                                text = preferences.maxRetryCount.toString(),
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(15f)
                            )
                            OutlinedButton(
                                onClick = { onSetMaxRetryCount(preferences.maxRetryCount + 1) },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier
                                    .size(34.dp)
                                    .tvFocusRing(),
                                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                            ) {
                                Text("+", fontWeight = FontWeight.ExtraBold, color = OmniColors.TextPrimary)
                            }
                        }
                    }
                }
            }

            // 5. Audio
            item {
                SettingsSectionCard(title = "Audio") {
                    CompactToggleRow(
                        title = "Voice Enhancement",
                        checked = preferences.voiceEnhancementEnabled,
                        onCheckedChange = onSetVoiceEnhancementEnabled
                    )
                    CompactToggleRow(
                        title = "Volume Levelling",
                        checked = preferences.volumeLevellingEnabled,
                        onCheckedChange = onSetVolumeLevellingEnabled
                    )
                    audioFxStatus.hardwareNote?.let { note ->
                        Text(
                            text = note,
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(11.5f)
                        )
                    }
                }
            }

            // 6. Remote Control & Startup
            item {
                SettingsSectionCard(title = "Remote & Startup") {
                    LabeledChipGroup(label = "Channel Switching") {
                        RemoteDpadMode.entries.forEach { mode ->
                            val shortLabel = when (mode) {
                                RemoteDpadMode.DPAD_ONLY -> "D-Pad"
                                RemoteDpadMode.CHANNEL_BUTTONS_ONLY -> "CH+/-"
                                RemoteDpadMode.BOTH -> "Both"
                            }
                            ChoiceChipButton(
                                label = shortLabel,
                                selected = preferences.remoteDpadMode == mode,
                                onClick = { onSetRemoteDpadMode(mode) }
                            )
                        }
                    }
                    HorizontalDivider(color = OmniColors.BorderSubtle)
                    CompactToggleRow(
                        title = "Invert Channel Up / Down",
                        checked = preferences.invertChannelDirection,
                        onCheckedChange = onSetInvertChannelDirection
                    )
                    CompactToggleRow(
                        title = "Play Last Channel on Open",
                        checked = preferences.autoPlayLastChannel,
                        onCheckedChange = onSetAutoPlayLastChannel
                    )
                    CompactToggleRow(
                        title = "Open App on TV Power-On",
                        checked = preferences.launchOnBoot,
                        onCheckedChange = onSetLaunchOnBoot
                    )
                }
            }

            // 7. Manage Channels & Playlist
            item {
                val removedChannels = allChannels.filter { it.id in preferences.hiddenChannelIds }
                val iptvOrgCount = allChannels.count { it.id.startsWith("iptvorg_") }
                SettingsSectionCard(title = "Channels & Playlist") {
                    CompactToggleRow(
                        title = "Include IPTV-org Tamil (${if (iptvOrgCount > 0) "$iptvOrgCount" else "100+"})",
                        checked = preferences.includeIptvOrgTamil,
                        onCheckedChange = onSetIncludeIptvOrgTamil
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { showManageChannelsDialog = true },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing(borderColor = Color.White)
                        ) {
                            Text("Remove Channels", fontWeight = FontWeight.ExtraBold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onSyncIptvOrgTamil,
                            enabled = !isSourceBusy,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                        ) {
                            Text("Update IPTV-org Tamil", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = { showAddExtraIptvDialog = true },
                            enabled = !isSourceBusy,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                        ) {
                            Text("Add M3U8 / Addon", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onCheckIptvHealth,
                            enabled = !isCheckingIptvHealth && !isSourceBusy,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                        ) {
                            Text(
                                text = if (isCheckingIptvHealth) "Checking..." else "Check IPTV Health",
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(12.5f)
                            )
                        }
                        if (preferences.deadIptvChannelIds.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onRecheckDisabledIptv,
                                enabled = !isCheckingIptvHealth,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.tvFocusRing(),
                                border = BorderStroke(1.dp, OmniColors.SecondaryCyan)
                            ) {
                                Text(
                                    text = "Re-check Offline (${preferences.deadIptvChannelIds.size})",
                                    color = OmniColors.SecondaryCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(12.5f)
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showM3uDialog = true },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                        ) {
                            Text("Paste M3U", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onResetCatalog,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                        ) {
                            Text("Restore Demo", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        if (preferences.customChannelOrder.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onResetCustomOrder,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.tvFocusRing(),
                                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                            ) {
                                Text("Reset Order", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                            }
                        }
                        if (preferences.customChannelNumbers.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onResetAllCustomNumbers,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.tvFocusRing(),
                                border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                            ) {
                                Text(
                                    text = "Reset Numbers (${preferences.customChannelNumbers.size})",
                                    color = OmniColors.PrimaryGold,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(12.5f)
                                )
                            }
                        }
                    }

                    if (iptvHealthStatus != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isCheckingIptvHealth) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = OmniColors.PrimaryGold,
                                    strokeWidth = 2.dp
                                )
                            }
                            Text(
                                text = iptvHealthStatus,
                                color = OmniColors.SecondaryCyan,
                                fontSize = scaledSp(12f),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (preferences.additionalM3uUrls.isNotEmpty()) {
                        HorizontalDivider(color = OmniColors.BorderSubtle)
                        Text(
                            text = "Additional IPTV / M3U8 / Addon Links (${preferences.additionalM3uUrls.size})",
                            color = OmniColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = scaledSp(13.5f)
                        )
                        preferences.additionalM3uUrls.forEach { url ->
                            androidx.compose.runtime.key(url) {
                                val prefix = remember(url) {
                                    com.omnijtv.app.data.repository.ChannelRepository.additionalPlaylistPrefix(url)
                                }
                                val linkCount = remember(allChannels, prefix) {
                                    allChannels.count { it.id.startsWith(prefix) }
                                }
                                val kindBadge = remember(url) {
                                    com.omnijtv.app.data.remote.ExtraIptvImporter.detectSourceKind(url).badge
                                }
                                Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "[$kindBadge] $url",
                                        color = OmniColors.TextPrimary,
                                        fontSize = scaledSp(12.5f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$linkCount channel(s) • auto-sorted by language",
                                        color = OmniColors.TextMuted,
                                        fontSize = scaledSp(11f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onSyncAdditionalM3uUrl(url) },
                                    enabled = !isSourceBusy,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, OmniColors.PrimaryGold),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(32.dp)
                                        .tvFocusRing()
                                ) {
                                    Text("Sync", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(11.5f))
                                }
                                OutlinedButton(
                                    onClick = { onRemoveAdditionalM3uUrl(url) },
                                    enabled = !isSourceBusy,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, OmniColors.DangerRed.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(32.dp)
                                        .tvFocusRing(borderColor = OmniColors.DangerRed)
                                ) {
                                        Text("Remove", color = OmniColors.DangerRed, fontWeight = FontWeight.Bold, fontSize = scaledSp(11.5f))
                                    }
                                }
                            }
                        }
                    }

                    val disabledOffline = remember(allChannels, preferences.deadIptvChannelIds) {
                        allChannels.filter { it.id in preferences.deadIptvChannelIds }
                    }
                    if (disabledOffline.isNotEmpty()) {
                        HorizontalDivider(color = OmniColors.BorderSubtle)
                        Text(
                            text = "Offline / Disabled IPTV Channels (${disabledOffline.size})",
                            color = OmniColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = scaledSp(13.5f)
                        )
                        disabledOffline.take(25).forEach { ch ->
                            androidx.compose.runtime.key("dead_${ch.id}") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "#${ch.channelNumber} • ${ch.name} (${ch.language.displayName})",
                                        color = OmniColors.TextMuted,
                                        fontSize = scaledSp(12.5f),
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    OutlinedButton(
                                        onClick = { onEnableDeadIptvChannel(ch.id) },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, OmniColors.PrimaryGold),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .height(30.dp)
                                            .tvFocusRing()
                                    ) {
                                        Text("Enable", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(11.5f))
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Removed Channels (${removedChannels.size})",
                            color = OmniColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = scaledSp(13.5f)
                        )
                        if (removedChannels.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onRestoreAllHiddenChannels,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, OmniColors.PrimaryGold),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(32.dp)
                                    .tvFocusRing()
                            ) {
                                Text("Restore All", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(12f))
                            }
                        }
                    }

                    removedChannels.forEach { ch ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "#${ch.channelNumber} • ${ch.name}",
                                color = OmniColors.TextPrimary,
                                fontSize = scaledSp(13.5f),
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            OutlinedButton(
                                onClick = { onRestoreChannel(ch.id) },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, OmniColors.BorderSubtle),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(32.dp)
                                    .tvFocusRing()
                            ) {
                                Text("Restore", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(12f))
                            }
                        }
                    }
                }
            }
            // 8. Backup & Share Settings (excludes Jio login/phone number)
            item {
                SettingsSectionCard(title = "Backup & Share") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { showPhoneTransferDialog = true },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing(borderColor = Color.White)
                        ) {
                            Text("Phone Browser (Wi-Fi)", fontWeight = FontWeight.ExtraBold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onSaveSettingsBackup,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.PrimaryGold),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing()
                        ) {
                            Text("Save File", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onShareSettingsBackup,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.PrimaryGold),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing()
                        ) {
                            Text("Share", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onImportSettingsBackupFile,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing()
                        ) {
                            Text("Import File", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = { showImportJsonDialog = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing()
                        ) {
                            Text("Paste JSON", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                    }
                    Text(
                        text = if (isTv) {
                            "Includes all IPTV, .m3u8 & addon links (auto-synced on import). Use Phone Browser (Wi-Fi) to upload/download JSON or grab logs without a TV file picker."
                        } else {
                            "Includes IPTV, .m3u8 & addon links (auto-synced on import). Excludes Jio login & phone number."
                        },
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(11.5f)
                    )
                }
            }

            // 9. Diagnostics & Logs (privacy-safe — tokens & passwords automatically redacted)
            item {
                SettingsSectionCard(title = "Diagnostics & Logs") {
                    CompactToggleRow(
                        title = "Capture Playback Logs",
                        checked = preferences.captureLogsEnabled,
                        onCheckedChange = onSetCaptureLogsEnabled
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { showLogsDialog = true },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing(borderColor = Color.White)
                        ) {
                            Text("View Logs", fontWeight = FontWeight.ExtraBold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onShareLogs,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.SecondaryCyan),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing(borderColor = OmniColors.SecondaryCyan)
                        ) {
                            Text("Share Logs", color = OmniColors.SecondaryCyan, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = { showPhoneTransferDialog = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.PrimaryGold),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing()
                        ) {
                            Text("Download via Wi-Fi", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                        OutlinedButton(
                            onClick = onClearLogs,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .tvFocusRing()
                        ) {
                            Text("Clear", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = scaledSp(12.5f))
                        }
                    }
                    Text(
                        text = "Tokens & passwords are automatically redacted. On TV, tap 'Download via Wi-Fi' and open the address on your phone to save omni_jtv_logs.txt.",
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(11.5f)
                    )
                }
            }
        }
    }

    if (showLogsDialog) {
        val logText = remember(showLogsDialog) { onBuildLogsReport() }
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            containerColor = OmniColors.Surface,
            title = {
                Text("Omni JTV Logs", color = OmniColors.PrimaryGold, fontWeight = FontWeight.ExtraBold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .background(OmniColors.Background, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = logText,
                        color = OmniColors.TextPrimary,
                        fontSize = scaledSp(10.5f),
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onShareLogs()
                        showLogsDialog = false
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing(borderColor = Color.White),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.PrimaryGold,
                        contentColor = OmniColors.OnPrimaryGold
                    )
                ) {
                    Text("Share", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showLogsDialog = false },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing()
                ) {
                    Text("Close", color = OmniColors.TextPrimary)
                }
            }
        )
    }

    if (showPhoneTransferDialog) {
        PhoneTransferDialog(
            onExportSettingsJson = onExportSettingsJson,
            onImportSettingsJson = onImportSettingsBackupJson,
            onImportSettingsJsonSync = onImportSettingsJsonSync,
            onGetLogsText = onBuildLogsReport,
            onAddIptvLink = { url, name -> onAddAdditionalM3uUrl(url, name, AppLanguage.TAMIL) },
            onDismiss = { showPhoneTransferDialog = false }
        )
    }

    if (showImportJsonDialog) {
        AlertDialog(
            onDismissRequest = { showImportJsonDialog = false },
            containerColor = OmniColors.Surface,
            title = {
                Text("Import Settings JSON", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                OutlinedTextField(
                    value = importJsonDraft,
                    onValueChange = { importJsonDraft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    placeholder = { Text("Paste shared Omni JTV settings JSON...") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportSettingsBackupJson(importJsonDraft)
                        importJsonDraft = ""
                        showImportJsonDialog = false
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing(borderColor = Color.White),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.PrimaryGold,
                        contentColor = OmniColors.OnPrimaryGold
                    )
                ) {
                    Text("Import", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showImportJsonDialog = false },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing()
                ) {
                    Text("Cancel", color = OmniColors.TextPrimary)
                }
            }
        )
    }

    if (showM3uDialog) {
        AlertDialog(
            onDismissRequest = { showM3uDialog = false },
            containerColor = OmniColors.Surface,
            title = {
                Text("Paste #EXTM3U Playlist", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                OutlinedTextField(
                    value = m3uDraft,
                    onValueChange = { m3uDraft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    placeholder = { Text("#EXTM3U\n#EXTINF:-1,Channel Name\nhttps://...") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportM3u(m3uDraft)
                        m3uDraft = ""
                        showM3uDialog = false
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing(borderColor = Color.White),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.PrimaryGold,
                        contentColor = OmniColors.OnPrimaryGold
                    )
                ) {
                    Text("Import", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showM3uDialog = false },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing()
                ) {
                    Text("Cancel", color = OmniColors.TextPrimary)
                }
            }
        )
    }

    if (showAddExtraIptvDialog) {
        AlertDialog(
            onDismissRequest = { showAddExtraIptvDialog = false },
            containerColor = OmniColors.Surface,
            title = {
                Text("Add M3U / .m3u8 / Live TV Addon", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Supports #EXTM3U playlists, direct .m3u8/.mpd streams, and Stremio-style Live TV addon manifest.json links. Auto-sorts channels by language filter.",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(12f)
                    )
                    OutlinedTextField(
                        value = extraIptvUrlDraft,
                        onValueChange = { extraIptvUrlDraft = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        label = { Text("M3U / .m3u8 / Addon URL") },
                        placeholder = { Text("https://.../playlist.m3u or .m3u8 or manifest.json") }
                    )
                    OutlinedTextField(
                        value = extraIptvNameDraft,
                        onValueChange = { extraIptvNameDraft = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Channel Name (optional for .m3u8)") },
                        placeholder = { Text("Auto-detected from URL if empty") }
                    )
                    LabeledChipGroup(label = "Default Language (if untagged)") {
                        listOf(
                            AppLanguage.TAMIL,
                            AppLanguage.MALAYALAM,
                            AppLanguage.TELUGU,
                            AppLanguage.KANNADA,
                            AppLanguage.HINDI,
                            AppLanguage.ENGLISH
                        ).forEach { lang ->
                            ChoiceChipButton(
                                label = lang.displayName,
                                selected = extraIptvLangDraft == lang,
                                onClick = { extraIptvLangDraft = lang }
                            )
                        }
                    }
                    if (isTv) {
                        OutlinedButton(
                            onClick = {
                                showAddExtraIptvDialog = false
                                showPhoneTransferDialog = true
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.tvFocusRing(),
                            border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                        ) {
                            Text("Easier on TV: Send from Phone Browser (Wi-Fi)", color = OmniColors.PrimaryGold, fontSize = scaledSp(12f))
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddAdditionalM3uUrl(
                            extraIptvUrlDraft,
                            extraIptvNameDraft.trim().ifBlank { null },
                            extraIptvLangDraft
                        )
                        extraIptvUrlDraft = ""
                        extraIptvNameDraft = ""
                        showAddExtraIptvDialog = false
                    },
                    enabled = extraIptvUrlDraft.isNotBlank() && !isSourceBusy,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing(borderColor = Color.White),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.PrimaryGold,
                        contentColor = OmniColors.OnPrimaryGold
                    )
                ) {
                    Text("Add & Sync", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showAddExtraIptvDialog = false },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing()
                ) {
                    Text("Cancel", color = OmniColors.TextPrimary)
                }
            }
        )
    }

    if (showManageChannelsDialog) {
        ManageChannelsVisibilityDialog(
            allChannels = allChannels,
            activeLanguage = preferences.appLanguage,
            hiddenChannelIds = preferences.hiddenChannelIds,
            onHideChannel = onHideChannel,
            onRestoreChannel = onRestoreChannel,
            onDismiss = { showManageChannelsDialog = false }
        )
    }
}

@Composable
private fun PhoneTransferDialog(
    onExportSettingsJson: () -> String,
    onImportSettingsJson: (String) -> Unit,
    onImportSettingsJsonSync: ((String) -> String)? = null,
    onGetLogsText: () -> String = { "No logs captured yet." },
    onAddIptvLink: (url: String, name: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var serverUrl by remember { mutableStateOf<String?>(null) }
    var lastEvent by remember { mutableStateOf("Waiting for your phone on the same Wi-Fi...") }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    androidx.compose.runtime.DisposableEffect(Unit) {
        val server = com.omnijtv.app.server.TvTransferServer(
            getSettingsJson = onExportSettingsJson,
            onImportSettingsJson = { raw ->
                val resultMsg = if (onImportSettingsJsonSync != null) {
                    // Runs on TvTransferServer background thread — waits for actual DataStore commit!
                    onImportSettingsJsonSync(raw)
                } else {
                    val valid = com.omnijtv.app.data.local.SettingsBackupManager.parseBackupJson(raw)
                    if (valid.isSuccess) {
                        mainHandler.post { onImportSettingsJson(raw) }
                        "Imported successfully on TV!"
                    } else {
                        "Invalid JSON: ${valid.exceptionOrNull()?.message ?: "check format"}"
                    }
                }
                mainHandler.post { lastEvent = resultMsg }
                resultMsg
            },
            onAddIptvLink = { url, name ->
                mainHandler.post {
                    onAddIptvLink(url, name)
                    lastEvent = "Added link from phone: $url"
                }
                "Sent to TV! Syncing now..."
            },
            getLogsText = onGetLogsText
        )
        serverUrl = server.start()
        onDispose { server.stop() }
    }

    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    var copiedUrl by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OmniColors.Surface,
        title = {
            Text("Phone Browser Transfer (Wi-Fi)", color = OmniColors.PrimaryGold, fontWeight = FontWeight.ExtraBold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Open this address in Chrome/Safari on your phone (same Wi-Fi) to upload/download Settings JSON or send M3U/.m3u8/Addon links without any TV file picker:",
                    color = OmniColors.TextSecondary,
                    fontSize = scaledSp(13f)
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = OmniColors.Background,
                    border = BorderStroke(1.5.dp, OmniColors.PrimaryGold)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(
                                text = serverUrl ?: "Could not start local server (check Wi-Fi)",
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(20f)
                            )
                        }
                        if (serverUrl != null) {
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(
                                        androidx.compose.ui.text.AnnotatedString(serverUrl.orEmpty())
                                    )
                                    copiedUrl = true
                                    lastEvent = "Copied URL to clipboard!"
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.tvFocusRing(),
                                border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                            ) {
                                Text(
                                    text = if (copiedUrl) "Copied URL!" else "Copy URL",
                                    color = OmniColors.PrimaryGold,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(13f)
                                )
                            }
                        }
                    }
                }
                Text(
                    text = lastEvent,
                    color = OmniColors.TextMuted,
                    fontSize = scaledSp(12f)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(50),
                modifier = Modifier.tvFocusRing(borderColor = Color.White),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OmniColors.PrimaryGold,
                    contentColor = OmniColors.OnPrimaryGold
                )
            ) {
                Text("Done", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun ManageChannelsVisibilityDialog(
    allChannels: List<Channel>,
    activeLanguage: AppLanguage,
    hiddenChannelIds: Set<String>,
    onHideChannel: (Channel) -> Unit,
    onRestoreChannel: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var textInputActive by remember { mutableStateOf(false) }
    var showOnlyActiveLang by remember { mutableStateOf(activeLanguage != AppLanguage.ALL) }

    val filtered = remember(allChannels, query, showOnlyActiveLang, activeLanguage) {
        val trimmed = query.trim().lowercase()
        allChannels.filter { ch ->
            val langOk = !showOnlyActiveLang || activeLanguage == AppLanguage.ALL ||
                ch.language == activeLanguage ||
                ch.availableAudioLanguages.any { it.equals(activeLanguage.isoCode, ignoreCase = true) }
            val qOk = trimmed.isEmpty() ||
                ch.name.lowercase().contains(trimmed) ||
                ch.channelNumber.toString().contains(trimmed)
            langOk && qOk
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler { onDismiss() }
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 22.dp),
            shape = RoundedCornerShape(24.dp),
            color = OmniColors.Surface,
            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
            shadowElevation = if (com.omnijtv.app.ui.theme.LocalIsLowRamTv.current) 0.dp else 20.dp
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Remove / Restore Channels",
                            color = OmniColors.PrimaryGold,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = scaledSp(18.5f)
                        )
                        Text(
                            text = "Removed: ${hiddenChannelIds.size} of ${allChannels.size}",
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(12f)
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.tvFocusRing()) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = OmniColors.TextPrimary)
                    }
                }

                if (activeLanguage != AppLanguage.ALL) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoiceChipButton(
                            label = activeLanguage.displayName,
                            selected = showOnlyActiveLang,
                            onClick = { showOnlyActiveLang = true }
                        )
                        ChoiceChipButton(
                            label = "All Languages",
                            selected = !showOnlyActiveLang,
                            onClick = { showOnlyActiveLang = false }
                        )
                    }
                }

                if (textInputActive) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Filter by channel name or #...") }
                    )
                } else {
                    FocusableCard(
                        onClick = { textInputActive = true },
                        cornerRadius = 14.dp,
                        containerColor = OmniColors.Background
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = OmniColors.PrimaryGold, modifier = Modifier.size(18.dp))
                            Text(
                                text = query.ifEmpty { "Tap to filter by name or #..." },
                                color = if (query.isEmpty()) OmniColors.TextMuted else OmniColors.TextPrimary,
                                fontSize = scaledSp(13.5f)
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }, contentType = { "manage_vis_row" }) { ch ->
                        val isHidden = ch.id in hiddenChannelIds
                        FocusableCard(
                            onClick = {
                                if (isHidden) onRestoreChannel(ch.id) else onHideChannel(ch)
                            },
                            isSelected = !isHidden,
                            cornerRadius = 14.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelLogoBox(channel = ch, size = 38.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ch.name,
                                        color = if (isHidden) OmniColors.TextMuted else OmniColors.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = scaledSp(14.5f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ch.language.displayName} • ${if (isHidden) "Removed" else "Visible"}",
                                        color = if (isHidden) OmniColors.DangerRed else OmniColors.TextMuted,
                                        fontSize = scaledSp(11.5f)
                                    )
                                }
                                ChannelNumberPill(number = ch.channelNumber, compact = true)
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = if (isHidden) Icons.Rounded.Restore else Icons.Rounded.DeleteOutline,
                                    contentDescription = if (isHidden) "Restore" else "Remove",
                                    tint = if (isHidden) OmniColors.PrimaryGold else OmniColors.DangerRed,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = OmniColors.Surface,
        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title.uppercase(),
                color = OmniColors.PrimaryGold,
                fontWeight = FontWeight.ExtraBold,
                fontSize = scaledSp(11.5f),
                letterSpacing = scaledSp(0.8f)
            )
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabeledChipGroup(
    label: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = OmniColors.TextSecondary,
            fontWeight = FontWeight.SemiBold,
            fontSize = scaledSp(12.5f)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun CompactToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    FocusableCard(
        onClick = { onCheckedChange(!checked) },
        isSelected = false,
        containerColor = Color.Transparent,
        cornerRadius = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = OmniColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = scaledSp(14.5f),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = OmniColors.OnPrimaryGold,
                    checkedTrackColor = OmniColors.PrimaryGold
                )
            )
        }
    }
}

@Composable
private fun ChoiceChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        modifier = Modifier
            .height(36.dp)
            .onFocusChanged { focused = it.isFocused },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) OmniColors.PrimaryGold else OmniColors.SurfaceElevated,
            contentColor = if (selected) OmniColors.OnPrimaryGold else OmniColors.TextPrimary
        ),
        border = BorderStroke(
            if (focused) 2.5.dp else 1.dp,
            when {
                focused -> if (selected) Color.White else OmniColors.PrimaryGold
                selected -> OmniColors.PrimaryGold
                else -> OmniColors.BorderSubtle
            }
        )
    ) {
        Text(
            text = label,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            fontSize = scaledSp(12.5f),
            maxLines = 1,
            softWrap = false
        )
    }
}
