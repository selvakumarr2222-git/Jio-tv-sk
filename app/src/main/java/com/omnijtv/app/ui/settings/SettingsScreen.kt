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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.AccessibilityScale
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.BufferProfile
import com.omnijtv.app.core.model.RemoteDpadMode
import com.omnijtv.app.core.model.UiMode
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    statusMessage: String?,
    onDismissStatus: () -> Unit,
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
    onSetAutoPlayLastChannel: (Boolean) -> Unit,
    onSetBufferProfile: (BufferProfile) -> Unit,
    onSetMaxRetryCount: (Int) -> Unit,
    onSetAudioPriority: (List<String>) -> Unit,
    onImportM3u: (String) -> Unit,
    onResetCatalog: () -> Unit,
    onBack: () -> Unit
) {
    val isTv = LocalIsTv.current
    var showM3uDialog by remember { mutableStateOf(false) }
    var m3uDraft by remember { mutableStateOf("") }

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
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
                color = OmniColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, OmniColors.AccentGreen)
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
            // 1. UI Mode & Elderly Accessibility
            item {
                SettingsSectionCard(title = "Interface & Elderly Accessibility") {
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
                        title = "Free-to-Air Channels Only",
                        subtitle = "Hide subscription channels from the guide",
                        checked = preferences.freeToAirOnly,
                        onCheckedChange = onSetFreeToAirOnly
                    )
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
                    ToggleSettingRow(
                        title = "Auto-Play Last Channel on Startup",
                        subtitle = "Immediately resume your last watched channel when opening the app",
                        checked = preferences.autoPlayLastChannel,
                        onCheckedChange = onSetAutoPlayLastChannel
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
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = { showM3uDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Text("Import M3U Playlist", fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedButton(
                            onClick = onResetCatalog,
                            border = BorderStroke(1.5.dp, OmniColors.SecondaryCyan)
                        ) {
                            Text("Restore Default Channels", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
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
        shape = RoundedCornerShape(18.dp),
        color = OmniColors.Surface,
        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                color = OmniColors.PrimaryGold,
                fontWeight = FontWeight.ExtraBold,
                fontSize = scaledSp(19f)
            )
            Spacer(Modifier.height(2.dp))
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
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) OmniColors.PrimaryGold else OmniColors.SurfaceElevated,
            contentColor = if (selected) OmniColors.OnPrimaryGold else OmniColors.TextPrimary
        ),
        border = BorderStroke(
            1.5.dp,
            if (selected) OmniColors.PrimaryGold else OmniColors.BorderSubtle
        )
    ) {
        Text(
            text = label,
            fontWeight = FontWeight.Bold,
            fontSize = scaledSp(14f)
        )
    }
}
