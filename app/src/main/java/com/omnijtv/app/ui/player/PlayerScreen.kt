package com.omnijtv.app.ui.player

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.player.AudioTrackOption
import com.omnijtv.app.player.PlaybackUiState
import com.omnijtv.app.player.PlayerTrackAndAspectHelper
import com.omnijtv.app.player.SubtitleTrackOption
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.ChannelNumberPill
import com.omnijtv.app.ui.components.CrossLanguageBadge
import com.omnijtv.app.ui.components.EpgProgramSummary
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.QualityBadgePill
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

private enum class PlayerDrawerPanel {
    NONE,
    AUDIO_SUBTITLES,
    QUALITY_ASPECT
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    exoPlayer: ExoPlayer,
    activeChannelWithEpg: ChannelWithEpg?,
    allChannels: List<ChannelWithEpg>,
    playbackState: PlaybackUiState,
    preferences: UserPreferences,
    crossLanguageBadge: AppLanguage?,
    hudVisible: Boolean,
    quickChannelDrawerOpen: Boolean,
    onToggleHud: () -> Unit,
    onKeepHudAlive: () -> Unit,
    onStepChannel: (Int) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onTogglePlayPause: () -> Unit,
    onRetry: () -> Unit,
    onOpenDialpad: () -> Unit,
    onCloseQuickDrawer: () -> Unit,
    onOpenQuickDrawer: () -> Unit,
    onSelectAudioTrack: (AudioTrackOption) -> Unit,
    onSelectSubtitleTrack: (SubtitleTrackOption?) -> Unit,
    onSelectQualityOverride: (VideoQuality?) -> Unit,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onBackToHome: () -> Unit
) {
    var activeDrawer by remember { mutableStateOf(PlayerDrawerPanel.NONE) }
    val channel = activeChannelWithEpg?.channel

    val computedResizeMode = PlayerTrackAndAspectHelper.resolveResizeMode(
        mode = preferences.aspectRatioMode,
        videoWidth = playbackState.videoInfo.width,
        videoHeight = playbackState.videoInfo.height,
        pixelWidthHeightRatio = playbackState.videoInfo.pixelWidthHeightRatio
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    if (activeDrawer != PlayerDrawerPanel.NONE) {
                        activeDrawer = PlayerDrawerPanel.NONE
                    } else {
                        onToggleHud()
                    }
                }
            )
    ) {
        // Media3 Surface / PlayerView
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    player = exoPlayer
                    resizeMode = computedResizeMode
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                view.resizeMode = computedResizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering Indicator
        if (playbackState.isBuffering && playbackState.errorMessage == null) {
            Surface(
                modifier = Modifier.align(Alignment.Center),
                shape = RoundedCornerShape(18.dp),
                color = OmniColors.Background.copy(alpha = 0.85f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(color = OmniColors.PrimaryGold)
                    Text(
                        text = "Loading ${channel?.name ?: "stream"}...",
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(17f)
                    )
                }
            }
        }

        // Friendly Error / Reconnect Card
        if (playbackState.errorMessage != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 480.dp),
                shape = RoundedCornerShape(20.dp),
                color = OmniColors.Surface.copy(alpha = 0.95f),
                border = BorderStroke(2.dp, OmniColors.DangerRed)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = playbackState.errorMessage,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(17f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Retry", fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedButton(
                            onClick = { onStepChannel(1) },
                            border = BorderStroke(1.5.dp, OmniColors.SecondaryCyan)
                        ) {
                            Text("Next Channel", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // HUD Overlay (Top Bar + Zapping Banner + Large Elderly Controls)
        AnimatedVisibility(
            visible = hudVisible && !quickChannelDrawerOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top gradient bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onBackToHome,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OmniColors.SurfaceElevated,
                            contentColor = OmniColors.TextPrimary
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Guide")
                        Spacer(Modifier.width(6.dp))
                        Text("Guide", fontWeight = FontWeight.Bold, fontSize = scaledSp(15f))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (crossLanguageBadge != null && channel != null) {
                            CrossLanguageBadge(
                                channelLanguage = crossLanguageBadge,
                                channelNumber = channel.channelNumber
                            )
                        }
                        Button(
                            onClick = {
                                onKeepHudAlive()
                                onOpenDialpad()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Dialpad, contentDescription = "Dial Channel Number")
                            Spacer(Modifier.width(6.dp))
                            Text("Dial #", fontWeight = FontWeight.ExtraBold, fontSize = scaledSp(15f))
                        }
                    }
                }

                // Bottom Zapping Banner & Control Strip
                if (channel != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(16.dp),
                        shape = RoundedCornerShape(22.dp),
                        color = OmniColors.Background.copy(alpha = 0.92f),
                        border = BorderStroke(1.5.dp, OmniColors.BorderSubtle)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelNumberPill(number = channel.channelNumber, highlighted = true)
                                Spacer(Modifier.width(12.dp))
                                ChannelLogoBox(channel = channel, size = 60.dp)
                                Spacer(Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = channel.name,
                                            color = OmniColors.TextPrimary,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(20f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        playbackState.videoInfo.resolutionBadge?.let { QualityBadgePill(it) }
                                            ?: channel.qualityBadge?.let { QualityBadgePill(it) }
                                    }
                                    Text(
                                        text = "${channel.language.displayName} • ${preferences.aspectRatioMode.label}",
                                        color = OmniColors.TextMuted,
                                        fontSize = scaledSp(13f)
                                    )
                                    if (preferences.showEpg) {
                                        Spacer(Modifier.height(6.dp))
                                        EpgProgramSummary(
                                            current = activeChannelWithEpg.currentProgram,
                                            next = activeChannelWithEpg.nextProgram
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        onKeepHudAlive()
                                        onToggleFavorite(channel)
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "Favorite",
                                        tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted
                                    )
                                }
                            }

                            // Large Elderly-Friendly Action Buttons
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PlayerActionButton(
                                    icon = Icons.Rounded.KeyboardArrowDown,
                                    label = "CH -",
                                    onClick = {
                                        onKeepHudAlive()
                                        onStepChannel(-1)
                                    }
                                )
                                PlayerActionButton(
                                    icon = Icons.Rounded.KeyboardArrowUp,
                                    label = "CH +",
                                    onClick = {
                                        onKeepHudAlive()
                                        onStepChannel(1)
                                    }
                                )
                                PlayerActionButton(
                                    icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    label = if (playbackState.isPlaying) "Pause" else "Play",
                                    onClick = {
                                        onKeepHudAlive()
                                        onTogglePlayPause()
                                    }
                                )
                                PlayerActionButton(
                                    icon = Icons.Rounded.Audiotrack,
                                    label = "Audio / CC",
                                    onClick = {
                                        onKeepHudAlive()
                                        activeDrawer = PlayerDrawerPanel.AUDIO_SUBTITLES
                                    }
                                )
                                PlayerActionButton(
                                    icon = Icons.Rounded.HighQuality,
                                    label = "Quality / Ratio",
                                    onClick = {
                                        onKeepHudAlive()
                                        activeDrawer = PlayerDrawerPanel.QUALITY_ASPECT
                                    }
                                )
                                PlayerActionButton(
                                    icon = Icons.AutoMirrored.Rounded.List,
                                    label = "Channels",
                                    onClick = {
                                        onKeepHudAlive()
                                        onOpenQuickDrawer()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Channel Drawer (Side sheet — also triggered by D-Pad Up/Down in Mode B)
        AnimatedVisibility(
            visible = quickChannelDrawerOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(min = 300.dp, max = 380.dp),
                color = OmniColors.Surface.copy(alpha = 0.96f),
                border = BorderStroke(2.dp, OmniColors.PrimaryGold)
            ) {
                Column(
                    modifier = Modifier
                        .safeDrawingPadding()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Quick Channels",
                            color = OmniColors.PrimaryGold,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = scaledSp(20f)
                        )
                        IconButton(onClick = onCloseQuickDrawer) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = OmniColors.TextPrimary)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        items(allChannels, key = { it.channel.id }) { item ->
                            val ch = item.channel
                            FocusableCard(
                                onClick = { onSelectChannel(ch) },
                                isSelected = ch.id == channel?.id,
                                cornerRadius = 14.dp
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ChannelNumberPill(
                                        number = ch.channelNumber,
                                        highlighted = ch.id == channel?.id
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ch.name,
                                            color = OmniColors.TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = scaledSp(15f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        item.currentProgram?.let { prog ->
                                            Text(
                                                text = prog.title,
                                                color = OmniColors.SecondaryCyan,
                                                fontSize = scaledSp(12f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Audio & Subtitle Switcher Drawer
        if (activeDrawer == PlayerDrawerPanel.AUDIO_SUBTITLES) {
            PlayerOverlayDrawer(
                title = "Audio Language & Subtitles",
                onDismiss = { activeDrawer = PlayerDrawerPanel.NONE }
            ) {
                Text(
                    text = "Audio Tracks",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                if (playbackState.audioTracks.isEmpty()) {
                    Text(
                        text = "Single default audio stream active",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(14f)
                    )
                } else {
                    playbackState.audioTracks.forEach { track ->
                        DrawerOptionRow(
                            label = track.label,
                            selected = track.isSelected,
                            onClick = { onSelectAudioTrack(track) }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Closed Captions / Subtitles",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                DrawerOptionRow(
                    label = "Off (No Subtitles)",
                    selected = playbackState.subtitlesDisabled,
                    onClick = { onSelectSubtitleTrack(null) }
                )
                playbackState.subtitleTracks.forEach { sub ->
                    DrawerOptionRow(
                        label = sub.label,
                        selected = sub.isSelected,
                        onClick = { onSelectSubtitleTrack(sub) }
                    )
                }
            }
        }

        // Video Quality (up to 4K) & Aspect Ratio Drawer
        if (activeDrawer == PlayerDrawerPanel.QUALITY_ASPECT) {
            val activeQuality = playbackState.activeQualityOverride ?: preferences.defaultQuality
            PlayerOverlayDrawer(
                title = "Picture Quality & Aspect Ratio",
                onDismiss = { activeDrawer = PlayerDrawerPanel.NONE }
            ) {
                Text(
                    text = "Session Picture Quality (Live: ${playbackState.videoInfo.resolutionBadge ?: "Detecting..."})",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                VideoQuality.entries.forEach { q ->
                    DrawerOptionRow(
                        label = q.label,
                        selected = activeQuality == q,
                        onClick = { onSelectQualityOverride(q) }
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Screen Fit / Aspect Ratio",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                AspectRatioMode.entries.forEach { mode ->
                    DrawerOptionRow(
                        label = "${mode.label} — ${mode.description}",
                        selected = preferences.aspectRatioMode == mode,
                        onClick = { onSelectAspectRatio(mode) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = OmniColors.SurfaceElevated,
            contentColor = OmniColors.TextPrimary
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Icon(icon, contentDescription = label)
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            fontWeight = FontWeight.Bold,
            fontSize = scaledSp(14f)
        )
    }
}

@Composable
private fun PlayerOverlayDrawer(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.CenterEnd
    ) {
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(min = 320.dp, max = 440.dp)
                .clickable(enabled = false, onClick = {}),
            color = OmniColors.Surface,
            border = BorderStroke(2.dp, OmniColors.PrimaryGold)
        ) {
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(19f),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = OmniColors.TextPrimary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            content()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FocusableCard(
        onClick = onClick,
        isSelected = selected,
        cornerRadius = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                color = OmniColors.TextPrimary,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                fontSize = scaledSp(15f),
                modifier = Modifier.weight(1f)
            )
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
