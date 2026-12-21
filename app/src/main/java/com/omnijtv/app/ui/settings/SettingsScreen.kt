package com.omnijtv.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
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
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    statusMessage: String?,
    isSourceBusy: Boolean,
    otpSentForNumber: String?,
    embeddedServerState: EmbeddedServerState,
    embeddedServerLog: String,
    onStartEmbeddedServer: () -> Unit,
    onStopEmbeddedServer: () -> Unit,
    onDismissStatus: () -> Unit,
    onSendJioOtp: (serverUrl: String, mobileNumber: String) -> Unit,
    onVerifyJioOtp: (serverUrl: String, mobileNumber: String, otp: String) -> Unit,
    onSyncJioTvGo: (serverUrl: String) -> Unit,
    onSyncCustomM3uUrl: (m3uUrl: String) -> Unit,
    onSetUiMode: (UiMode) -> Unit,
    onSetAccessibilityScale: (AccessibilityScale) -> Unit,
    onSetAppLanguage: (AppLanguage) -> Unit,
    onSetDefaultQuality: (VideoQuality) -> Unit,
    onSetAspectRatioMode: (AspectRatioMode) -> Unit,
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
    onRestoreChannel: (String) -> Unit,
    onRestoreAllHiddenChannels: () -> Unit,
    onResetCustomOrder: () -> Unit,
    onSetBufferProfile: (BufferProfile) -> Unit,
    onSetMaxRetryCount: (Int) -> Unit,
    onSetAudioPriority: (List<String>) -> Unit,
    onImportM3u: (String) -> Unit,
    onResetCatalog: () -> Unit,
    onBack: () -> Unit
) {
    val isTv = LocalIsTv.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val sendOtpFocus = remember { FocusRequester() }
    val verifyOtpFocus = remember { FocusRequester() }
    var showM3uDialog by remember { mutableStateOf(false) }
    var m3uDraft by remember { mutableStateOf("") }
    var serverUrlInput by remember(preferences.jiotvGoServerUrl) {
        mutableStateOf(preferences.jiotvGoServerUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL })
    }
    var showAdvancedServerOptions by remember { mutableStateOf(false) }
    var mobileInput by remember { mutableStateOf("") }
    var otpInput by remember { mutableStateOf("") }
    var customM3uUrlInput by remember(preferences.customM3uUrl) {
        mutableStateOf(preferences.customM3uUrl)
    }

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
                    .padding(horizontal = if (isTv) 32.dp else 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = OmniColors.TextPrimary
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Settings",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = scaledSp(24f)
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
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
                color = OmniColors.SurfaceElevated,
                border = BorderStroke(
                    1.5.dp,
                    if (isErrorBanner) OmniColors.DangerRed else OmniColors.AccentGreen
                )
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusMessage,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onDismissStatus) {
                        Text("OK", color = OmniColors.PrimaryGold)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = if (isTv) 36.dp else 16.dp,
                vertical = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 0. JioTV Account Sign-In & Live Channel Source
            item {
                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OmniColors.PrimaryGold,
                    unfocusedBorderColor = OmniColors.BorderSubtle,
                    focusedTextColor = OmniColors.TextPrimary,
                    unfocusedTextColor = OmniColors.TextPrimary,
                    focusedPlaceholderColor = OmniColors.TextMuted,
                    unfocusedPlaceholderColor = OmniColors.TextMuted,
                    focusedLabelColor = OmniColors.PrimaryGold,
                    unfocusedLabelColor = OmniColors.TextSecondary,
                    cursorColor = OmniColors.PrimaryGold,
                    focusedContainerColor = OmniColors.Background,
                    unfocusedContainerColor = OmniColors.Background
                )
                SettingsSectionCard(title = "JioTV Account & Live Channel Source") {
                    val statusLabel = when (preferences.channelSourceType) {
                        ChannelSourceType.JIOTV_GO -> if (preferences.isJioLoggedIn && preferences.jioPhoneLast4.isNotEmpty()) {
                            "Active: JioTV Go (Signed in ••••${preferences.jioPhoneLast4})"
                        } else {
                            "Active: JioTV Go Server"
                        }
                        ChannelSourceType.CUSTOM_M3U -> "Active: Custom M3U Playlist"
                        ChannelSourceType.DEMO -> "Active: Demo Test Streams (No Jio account linked)"
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (preferences.channelSourceType == ChannelSourceType.DEMO) {
                            OmniColors.PrimaryGold.copy(alpha = 0.16f)
                        } else {
                            OmniColors.AccentGreen.copy(alpha = 0.18f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (preferences.channelSourceType == ChannelSourceType.DEMO) OmniColors.PrimaryGold else OmniColors.AccentGreen
                        )
                    ) {
                        Text(
                            text = statusLabel,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            color = OmniColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = scaledSp(14f)
                        )
                    }

                    // Built-in JioTV Go Server status (runs directly inside this app — no Termux/PC needed)
                    val (serverStatusText, serverColor) = when (embeddedServerState) {
                        is EmbeddedServerState.Running -> "Built-in Server: Running (${embeddedServerState.url})" to OmniColors.AccentGreen
                        is EmbeddedServerState.Starting -> "Built-in Server: Starting on this device..." to OmniColors.PrimaryGold
                        is EmbeddedServerState.Error -> "Built-in Server Error: ${embeddedServerState.message}" to OmniColors.DangerRed
                        EmbeddedServerState.Stopped -> "Built-in Server: Stopped" to OmniColors.TextMuted
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = serverColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, serverColor)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (embeddedServerState is EmbeddedServerState.Starting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = OmniColors.PrimaryGold,
                                        strokeWidth = 2.dp
                                    )
                                }
                                Text(
                                    text = serverStatusText,
                                    color = OmniColors.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(13.5f)
                                )
                            }
                            if (embeddedServerState is EmbeddedServerState.Error && embeddedServerLog.isNotBlank()) {
                                Text(
                                    text = embeddedServerLog.lines().takeLast(3).joinToString("\n"),
                                    color = OmniColors.TextSecondary,
                                    fontSize = scaledSp(11.5f)
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        serverUrlInput = EmbeddedJioTvGoService.LOCAL_SERVER_URL
                                        onStartEmbeddedServer()
                                    },
                                    border = BorderStroke(1.dp, OmniColors.AccentGreen)
                                ) {
                                    Text(
                                        text = if (embeddedServerState is EmbeddedServerState.Running) "Restart Server" else "Start Built-in Server",
                                        color = OmniColors.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = scaledSp(13f)
                                    )
                                }
                                if (embeddedServerState is EmbeddedServerState.Running || embeddedServerState is EmbeddedServerState.Starting) {
                                    OutlinedButton(
                                        onClick = onStopEmbeddedServer,
                                        border = BorderStroke(1.dp, OmniColors.DangerRed)
                                    ) {
                                        Text(
                                            text = "Stop",
                                            color = OmniColors.TextPrimary,
                                            fontSize = scaledSp(13f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "Enter your 10-digit Jio mobile number below and tap Send Jio OTP. No Termux, PC, or external server is required.",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(13.5f)
                    )

                    OutlinedTextField(
                        value = mobileInput,
                        onValueChange = { mobileInput = it.filter { ch -> ch.isDigit() }.take(10) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.DirectionDown -> {
                                            keyboardController?.hide()
                                            if (mobileInput.length == 10) {
                                                runCatching { sendOtpFocus.requestFocus() }
                                                    .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                            } else {
                                                focusManager.moveFocus(FocusDirection.Down)
                                            }
                                            true
                                        }
                                        Key.DirectionUp -> {
                                            keyboardController?.hide()
                                            focusManager.moveFocus(FocusDirection.Up)
                                            true
                                        }
                                        Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                                            if (mobileInput.length == 10) {
                                                keyboardController?.hide()
                                                runCatching { sendOtpFocus.requestFocus() }
                                                    .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        else -> false
                                    }
                                } else {
                                    false
                                }
                            },
                        label = { Text("Jio Mobile Number (+91)") },
                        prefix = { Text("+91 ", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold) },
                        placeholder = { Text("10-digit Jio number") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = {
                                keyboardController?.hide()
                                runCatching { sendOtpFocus.requestFocus() }
                                    .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                            },
                            onDone = {
                                keyboardController?.hide()
                                runCatching { sendOtpFocus.requestFocus() }
                                    .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                            }
                        ),
                        colors = fieldColors
                    )

                    if (otpSentForNumber != null) {
                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { otpInput = it.filter { ch -> ch.isDigit() }.take(8) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown) {
                                        when (event.key) {
                                            Key.DirectionDown -> {
                                                keyboardController?.hide()
                                                runCatching { verifyOtpFocus.requestFocus() }
                                                    .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                                true
                                            }
                                            Key.DirectionUp -> {
                                                keyboardController?.hide()
                                                focusManager.moveFocus(FocusDirection.Up)
                                                true
                                            }
                                            Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                                                if (otpInput.length >= 4) {
                                                    keyboardController?.hide()
                                                    runCatching { verifyOtpFocus.requestFocus() }
                                                        .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                                    true
                                                } else {
                                                    false
                                                }
                                            }
                                            else -> false
                                        }
                                    } else {
                                        false
                                    }
                                },
                            label = { Text("OTP Code") },
                            placeholder = { Text("Enter SMS OTP") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    keyboardController?.hide()
                                    runCatching { verifyOtpFocus.requestFocus() }
                                        .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                }
                            ),
                            colors = fieldColors
                        )
                    }

                    val targetServerUrl = serverUrlInput.trim().ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
                    val canSendToBuiltIn = targetServerUrl != EmbeddedJioTvGoService.LOCAL_SERVER_URL ||
                        embeddedServerState is EmbeddedServerState.Running

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (otpSentForNumber != null) {
                            var verifyFocused by remember { mutableStateOf(false) }
                            Button(
                                onClick = {
                                    onVerifyJioOtp(targetServerUrl, otpSentForNumber, otpInput)
                                },
                                enabled = !isSourceBusy && otpInput.length >= 4 && canSendToBuiltIn,
                                modifier = Modifier
                                    .focusRequester(verifyOtpFocus)
                                    .onFocusChanged { verifyFocused = it.isFocused },
                                border = if (verifyFocused) BorderStroke(3.dp, OmniColors.PrimaryGold) else null,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OmniColors.AccentGreen,
                                    contentColor = Color.Black
                                )
                            ) {
                                Text("Verify OTP & Load Channels", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        var sendFocused by remember { mutableStateOf(false) }
                        Button(
                            onClick = { onSendJioOtp(targetServerUrl, mobileInput) },
                            enabled = !isSourceBusy && mobileInput.length == 10 && canSendToBuiltIn,
                            modifier = Modifier
                                .focusRequester(sendOtpFocus)
                                .onFocusChanged { sendFocused = it.isFocused },
                            border = if (sendFocused) BorderStroke(3.dp, Color.White) else null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Text(
                                text = if (otpSentForNumber != null) "Resend OTP" else "Send Jio OTP",
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        var syncFocused by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = { onSyncJioTvGo(targetServerUrl) },
                            enabled = !isSourceBusy && canSendToBuiltIn,
                            modifier = Modifier.onFocusChanged { syncFocused = it.isFocused },
                            border = BorderStroke(
                                if (syncFocused) 3.dp else 1.5.dp,
                                if (syncFocused) OmniColors.PrimaryGold else OmniColors.SecondaryCyan
                            )
                        ) {
                            Text("Sync Existing Login", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Advanced toggle for external server or custom M3U URL
                    OutlinedButton(
                        onClick = { showAdvancedServerOptions = !showAdvancedServerOptions },
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text(
                            text = if (showAdvancedServerOptions) "Hide Advanced Server / M3U Options" else "Advanced: External Server or M3U URL",
                            color = OmniColors.TextSecondary,
                            fontSize = scaledSp(13f)
                        )
                    }

                    if (showAdvancedServerOptions) {
                        OutlinedTextField(
                            value = serverUrlInput,
                            onValueChange = { serverUrlInput = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("JioTV Go Server URL") },
                            placeholder = { Text("http://127.0.0.1:5001") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            colors = fieldColors
                        )

                        OutlinedTextField(
                            value = customM3uUrlInput,
                            onValueChange = { customM3uUrlInput = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Or Custom M3U Playlist URL") },
                            placeholder = { Text("https://example.com/playlist.m3u") },
                            colors = fieldColors
                        )
                        Button(
                            onClick = { onSyncCustomM3uUrl(customM3uUrlInput) },
                            enabled = !isSourceBusy && customM3uUrlInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.SecondaryCyan,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Text("Load M3U URL", fontWeight = FontWeight.ExtraBold)
                        }
                    }

                    if (isSourceBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = OmniColors.PrimaryGold)
                            Text("Connecting & syncing channels...", color = OmniColors.TextSecondary)
                        }
                    }
                }
            }

            // 1. UI Mode & Elderly Accessibility
            item {
                SettingsSectionCard(title = "Theme & Elderly Accessibility") {
                    Text(
                        text = "App Theme",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            ChoiceChipButton(
                                label = mode.label,
                                selected = preferences.themeMode == mode,
                                onClick = { onSetThemeMode(mode) }
                            )
                        }
                    }
                    Text(
                        text = "Note: Most Android TV boxes report Dark permanently and lack a system theme switch, so choose Light or Dark manually on TV.",
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(12f)
                    )

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Interface Mode",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(6.dp))
                    UiMode.entries.forEach { mode ->
                        SelectionRow(
                            title = mode.title,
                            subtitle = mode.subtitle,
                            selected = preferences.uiMode == mode,
                            onClick = { onSetUiMode(mode) }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Text & Tile Size",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccessibilityScale.entries.forEach { scale ->
                            ChoiceChipButton(
                                label = scale.label,
                                selected = preferences.accessibilityScale == scale,
                                onClick = { onSetAccessibilityScale(scale) }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    ToggleSettingRow(
                        title = "Show Program Guide (EPG)",
                        subtitle = "Display current & next TV show names and progress bars",
                        checked = preferences.showEpg,
                        onCheckedChange = onSetShowEpg
                    )
                }
            }

            // 2. Remote Control Mapping (TV Mode)
            item {
                SettingsSectionCard(title = "Remote Control (TV / STB Mode)") {
                    RemoteDpadMode.entries.forEach { mode ->
                        SelectionRow(
                            title = mode.title,
                            subtitle = mode.description,
                            selected = preferences.remoteDpadMode == mode,
                            onClick = { onSetRemoteDpadMode(mode) }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    ToggleSettingRow(
                        title = "Invert Channel Up / Down Direction",
                        subtitle = if (preferences.invertChannelDirection) {
                            "Up goes to lower channel number; Down goes to higher number"
                        } else {
                            "Normal: Up goes to next higher channel number"
                        },
                        checked = preferences.invertChannelDirection,
                        onCheckedChange = onSetInvertChannelDirection
                    )
                }
            }

            // 3. Language & Channel Filter
            item {
                SettingsSectionCard(title = "Language & Channel Filters") {
                    Text(
                        text = "Primary Browsing Language (Dialing # still searches ALL languages)",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppLanguage.selectableBrowsingLanguages.forEach { lang ->
                            ChoiceChipButton(
                                label = "${lang.displayName} (${lang.nativeName})",
                                selected = preferences.appLanguage == lang,
                                onClick = { onSetAppLanguage(lang) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Preferred Multi-Audio Priority",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(6.dp))
                    val audioPresets = listOf(
                        "Tamil > English > Hindi" to listOf("ta", "en", "hi", "orig"),
                        "English > Tamil > Hindi" to listOf("en", "ta", "hi", "orig"),
                        "Hindi > English > Tamil" to listOf("hi", "en", "ta", "orig"),
                        "Malayalam > English" to listOf("ml", "en", "ta", "orig"),
                        "Telugu > English" to listOf("te", "en", "ta", "orig")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        audioPresets.forEach { (label, list) ->
                            ChoiceChipButton(
                                label = label,
                                selected = preferences.audioPriorityOrder == list,
                                onClick = { onSetAudioPriority(list) }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    ToggleSettingRow(
                        title = "Group Languages Together",
                        subtitle = "Combine duplicate multi-language channels (e.g. Discovery Kids, Cartoon Network) into one card",
                        checked = preferences.groupLanguagesTogether,
                        onCheckedChange = onSetGroupLanguagesTogether
                    )
                    ToggleSettingRow(
                        title = "Include Multi-Audio Kids Feeds in Language Filter",
                        subtitle = "Off keeps Tamil/Hindi/English strictly single-language; On also shows multi-audio kids networks",
                        checked = preferences.includeMultiAudioInFilter,
                        onCheckedChange = onSetIncludeMultiAudioInFilter
                    )
                    ToggleSettingRow(
                        title = "Free-to-Air Channels Only",
                        subtitle = "Hide subscription channels from the guide",
                        checked = preferences.freeToAirOnly,
                        onCheckedChange = onSetFreeToAirOnly
                    )
                }
            }

            // 3b. Startup & TV Power-On
            item {
                SettingsSectionCard(title = "Startup & TV Power-On") {
                    ToggleSettingRow(
                        title = "Play Last Played Channel When Opening App",
                        subtitle = "Resume your last watched channel automatically when Omni JTV starts",
                        checked = preferences.autoPlayLastChannel,
                        onCheckedChange = onSetAutoPlayLastChannel
                    )
                    ToggleSettingRow(
                        title = "Open App When TV Turns On",
                        subtitle = "Automatically launch Omni JTV when your Android TV or set-top box powers on",
                        checked = preferences.launchOnBoot,
                        onCheckedChange = onSetLaunchOnBoot
                    )
                }
            }

            // 3c. Audio Enhancement (Voice Boost & Volume Levelling)
            item {
                SettingsSectionCard(title = "Audio Enhancement") {
                    ToggleSettingRow(
                        title = "Voice Enhancement (Clear Dialogue)",
                        subtitle = "Reduces deep background bass/music and boosts human speech frequencies (1–3.5 kHz)",
                        checked = preferences.voiceEnhancementEnabled,
                        onCheckedChange = onSetVoiceEnhancementEnabled
                    )
                    ToggleSettingRow(
                        title = "Volume Levelling",
                        subtitle = "Tames sudden loud movie music and evens out loudness differences between channels",
                        checked = preferences.volumeLevellingEnabled,
                        onCheckedChange = onSetVolumeLevellingEnabled
                    )
                    val note = audioFxStatus.hardwareNote
                        ?: "Works best on PCM / Stereo output (phones, tablets, Bluetooth, TV PCM mode). HDMI Dolby passthrough may bypass Android AudioFX."
                    Text(
                        text = note,
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(12f)
                    )
                }
            }

            // 3d. Manage Channels (Removed & Custom Reordering)
            item {
                val removedChannels = allChannels.filter { it.id in preferences.hiddenChannelIds }
                SettingsSectionCard(title = "Manage Channels (Reorder & Restore)") {
                    Text(
                        text = "Tap the ⋮ button on any channel on the Home screen to move it up/down, jump to an exact position #, or remove it. Your order and removed channels are saved across restarts, updates, and playlist refreshes.",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(13.5f)
                    )

                    if (preferences.customChannelOrder.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onResetCustomOrder,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, OmniColors.SecondaryCyan)
                        ) {
                            Text("Reset Custom Channel Order", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Removed Channels (${removedChannels.size})",
                            color = OmniColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = scaledSp(15f)
                        )
                        if (removedChannels.isNotEmpty()) {
                            Button(
                                onClick = onRestoreAllHiddenChannels,
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OmniColors.AccentGreen,
                                    contentColor = Color.Black
                                )
                            ) {
                                Text("Restore All", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    if (removedChannels.isEmpty()) {
                        Text(
                            text = "No channels removed.",
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(13f)
                        )
                    } else {
                        removedChannels.forEach { ch ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "#${ch.channelNumber} • ${ch.name}",
                                    color = OmniColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = scaledSp(14.5f),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { onRestoreChannel(ch.id) },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, OmniColors.AccentGreen)
                                ) {
                                    Text("Restore", color = OmniColors.AccentGreen, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }

            // 4. 4K Video Quality, Aspect Ratio & Buffer Tuning
            item {
                SettingsSectionCard(title = "4K Playback, Aspect Ratio & Buffering") {
                    Text(
                        text = "Default Picture Quality",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VideoQuality.entries.forEach { quality ->
                            ChoiceChipButton(
                                label = quality.label,
                                selected = preferences.defaultQuality == quality,
                                onClick = { onSetDefaultQuality(quality) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Aspect Ratio Handling",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(6.dp))
                    AspectRatioMode.entries.forEach { mode ->
                        SelectionRow(
                            title = mode.label,
                            subtitle = mode.description,
                            selected = preferences.aspectRatioMode == mode,
                            onClick = { onSetAspectRatioMode(mode) }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    ToggleSettingRow(
                        title = "Prefer Hardware Video Decoding",
                        subtitle = "Recommended for smooth 4K 2160p playback & battery efficiency",
                        checked = preferences.preferHardwareDecoding,
                        onCheckedChange = onSetPreferHardwareDecoding
                    )

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Live Stream Buffer Profile",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BufferProfile.entries.forEach { profile ->
                            ChoiceChipButton(
                                label = profile.label,
                                selected = preferences.bufferProfile == profile,
                                onClick = { onSetBufferProfile(profile) }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-Reconnect Retries: ${preferences.maxRetryCount}",
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(16f)
                            )
                            Text(
                                text = "Automatic stream recovery attempts on network drops",
                                color = OmniColors.TextMuted,
                                fontSize = scaledSp(13f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onSetMaxRetryCount(preferences.maxRetryCount - 1) }) {
                                Text("-", fontWeight = FontWeight.ExtraBold, color = OmniColors.TextPrimary)
                            }
                            OutlinedButton(onClick = { onSetMaxRetryCount(preferences.maxRetryCount + 1) }) {
                                Text("+", fontWeight = FontWeight.ExtraBold, color = OmniColors.TextPrimary)
                            }
                        }
                    }
                }
            }

            // 5. Playlist & Channel Number Persistence
            item {
                SettingsSectionCard(title = "Playlist & JioTV+ Channel Numbers") {
                    Text(
                        text = "Channel numbers are locked to channel_number_map.json so refreshing playlists never shifts your memorized numbers.",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(14f)
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showM3uDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Text("Paste M3U Text", fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedButton(
                            onClick = onResetCatalog,
                            border = BorderStroke(1.5.dp, OmniColors.SecondaryCyan)
                        ) {
                            Text("Restore Demo Channels", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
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
                        .height(180.dp),
                    placeholder = { Text("#EXTM3U\n#EXTINF:-1 tvg-id=\"jtv_sun_tv_hd\",Sun TV HD\nhttps://...") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportM3u(m3uDraft)
                        m3uDraft = ""
                        showM3uDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.PrimaryGold,
                        contentColor = OmniColors.OnPrimaryGold
                    )
                ) {
                    Text("Import", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showM3uDialog = false }) {
                    Text("Cancel", color = OmniColors.TextPrimary)
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = OmniColors.Surface,
        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                color = OmniColors.PrimaryGold,
                fontWeight = FontWeight.ExtraBold,
                fontSize = scaledSp(18f)
            )
            content()
        }
    }
}

@Composable
private fun SelectionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FocusableCard(
        onClick = onClick,
        isSelected = selected,
        cornerRadius = 14.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = OmniColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                Text(
                    text = subtitle,
                    color = OmniColors.TextSecondary,
                    fontSize = scaledSp(13f)
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected",
                    tint = OmniColors.PrimaryGold
                )
            }
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    FocusableCard(
        onClick = { onCheckedChange(!checked) },
        isSelected = checked,
        cornerRadius = 14.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = OmniColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                Text(
                    text = subtitle,
                    color = OmniColors.TextSecondary,
                    fontSize = scaledSp(13f)
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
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
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) OmniColors.PrimaryGold else OmniColors.SurfaceElevated,
            contentColor = if (selected) OmniColors.OnPrimaryGold else OmniColors.TextPrimary
        ),
        border = BorderStroke(
            if (focused) 3.dp else 1.dp,
            when {
                focused -> if (selected) Color.White else OmniColors.PrimaryGold
                selected -> OmniColors.PrimaryGold
                else -> OmniColors.BorderSubtle
            }
        )
    ) {
        Text(
            text = label,
            fontWeight = FontWeight.Bold,
            fontSize = scaledSp(13.5f),
            maxLines = 1,
            softWrap = false
        )
    }
}
