package com.omnijtv.app.ui.player

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.graphics.Matrix
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.TextureView
import android.widget.FrameLayout
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.omnijtv.app.R
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.AspectRatioMode
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.player.AudioTrackOption
import com.omnijtv.app.player.PlaybackUiState
import com.omnijtv.app.player.PlayerTrackAndAspectHelper
import com.omnijtv.app.player.SubtitleTrackOption
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.ChannelManageDialog
import com.omnijtv.app.ui.components.ChannelNumberPill
import com.omnijtv.app.ui.components.CrossLanguageBadge
import com.omnijtv.app.ui.components.EpgProgramSummary
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.ManageSheetMode
import com.omnijtv.app.ui.components.QualityBadgePill
import com.omnijtv.app.ui.components.tvFocusRing
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.omnijtv.app.ui.theme.DarkOmniPalette
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.LocalOmniPalette
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

private enum class PlayerDrawerPanel {
    NONE,
    OPTIONS_MENU,
    AUDIO_SUBTITLES,
    QUALITY_ASPECT,
    SOURCES
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    exoPlayer: ExoPlayer,
    activeChannelWithEpg: ChannelWithEpg?,
    allChannels: List<ChannelWithEpg>,
    masterChannels: List<Channel> = emptyList(),
    playbackState: PlaybackUiState,
    preferences: UserPreferences,
    crossLanguageBadge: AppLanguage?,
    hudVisible: Boolean,
    infoBannerVisible: Boolean = false,
    quickChannelDrawerOpen: Boolean,
    onToggleHud: () -> Unit,
    onKeepHudAlive: () -> Unit,
    onStepChannel: (Int) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onSelectChannelSource: (Channel) -> Unit = onSelectChannel,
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
    onSelectChannelAspectRatio: (String, AspectRatioMode?) -> Unit = { _, _ -> },
    onToggleCompatibilityVideoView: (Boolean) -> Unit = {},
    onDisableDeadIptvChannel: (Channel) -> Unit = {},
    onSeekBy: (Long) -> Unit = {},
    onBackToHome: () -> Unit,
    previousChannel: Channel? = null,
    onRecallLastChannel: () -> Unit = {},
    onToggleVoiceEnhancement: (Boolean) -> Unit = {},
    onToggleVolumeLevelling: (Boolean) -> Unit = {},
    onToggleMyList: (Channel) -> Unit = {},
    onHideChannel: (Channel) -> Unit = {},
    onSetChannelNumber: (Channel, Int) -> Unit = { _, _ -> },
    onSwapChannelNumbers: (Channel, Channel) -> Unit = { _, _ -> },
    onResetChannelNumber: (String) -> Unit = {},
    onModalOpenChange: (Boolean) -> Unit = {},
    onInputFocusChange: (Boolean) -> Unit = {},
    onPlayerViewAttached: () -> Unit = {},
    onPlayerViewDetached: () -> Unit = {}
) {
    // Always keep player overlays cinema-dark high-contrast over live video, even in Light theme
    CompositionLocalProvider(LocalOmniPalette provides DarkOmniPalette) {
    var activeDrawer by remember { mutableStateOf(PlayerDrawerPanel.NONE) }
    var editNumberDialogOpen by remember { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val channel = activeChannelWithEpg?.channel
    val channelAspectOverride = channel?.id?.let { preferences.customAspectRatios[it] }
    val effectiveAspectRatio = channelAspectOverride ?: preferences.aspectRatioMode
    val currentClockText = rememberCurrentClockText()

    // Pause HUD auto-hide & remote channel step while any drawer or number-editor modal is open
    LaunchedEffect(activeDrawer, editNumberDialogOpen) {
        onModalOpenChange(activeDrawer != PlayerDrawerPanel.NONE || editNumberDialogOpen)
    }

    // Signal ExoPlayer once PlayerView's SurfaceView has mounted so deferred cold-start DRM never
    // starts rendering to a missing surface (fixes black screen on "Play last channel on open").
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onPlayerViewDetached() }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        onPlayerViewAttached()
    }

    val computedResizeMode = PlayerTrackAndAspectHelper.resolveResizeMode(
        mode = effectiveAspectRatio,
        videoWidth = playbackState.videoInfo.width,
        videoHeight = playbackState.videoInfo.height,
        pixelWidthHeightRatio = playbackState.videoInfo.pixelWidthHeightRatio,
        containerWidth = containerSize.width,
        containerHeight = containerSize.height
    )

    var dragAccumulator by remember { mutableStateOf(0f) }
    val playPauseFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    LaunchedEffect(hudVisible, quickChannelDrawerOpen, activeDrawer) {
        if (hudVisible && !quickChannelDrawerOpen && activeDrawer == PlayerDrawerPanel.NONE && isLandscape) {
            withFrameNanos { }
            withFrameNanos { }
            runCatching { playPauseFocus.requestFocus() }
        }
    }

    LaunchedEffect(playbackState.errorMessage != null, quickChannelDrawerOpen, activeDrawer) {
        if (playbackState.errorMessage != null && !quickChannelDrawerOpen && activeDrawer == PlayerDrawerPanel.NONE && !editNumberDialogOpen) {
            withFrameNanos { }
            withFrameNanos { }
            runCatching { retryFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(activeDrawer, quickChannelDrawerOpen) {
                if (activeDrawer != PlayerDrawerPanel.NONE || quickChannelDrawerOpen) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumulator = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragAccumulator += dragAmount },
                    onDragEnd = {
                        when {
                            dragAccumulator < -90f -> onStepChannel(1)  // Swipe left -> next channel
                            dragAccumulator > 90f -> onStepChannel(-1)  // Swipe right -> prev channel
                        }
                        dragAccumulator = 0f
                    },
                    onDragCancel = { dragAccumulator = 0f }
                )
            }
            .pointerInput(activeDrawer) {
                detectTapGestures {
                    if (activeDrawer != PlayerDrawerPanel.NONE) {
                        activeDrawer = PlayerDrawerPanel.NONE
                    } else {
                        onToggleHud()
                    }
                }
            }
    ) {
        // Use zero-copy hardware SurfaceView by default on ALL devices (prevents GPU stutter on low-end TVs
        // AND keeps Widevine L1 DRM working). TextureView + GPU Matrix is only used when the user explicitly
        // turns on "TV Aspect Ratio Compatibility (TextureView)".
        val isTv = LocalIsTv.current
        val useCompatTextureView = preferences.useCompatibilityVideoView
        key(useCompatTextureView) {
            val lastAppliedKeyRef = remember { arrayOfNulls<Any>(1) }
            AndroidView(
                factory = { ctx ->
                    val created = if (useCompatTextureView) {
                        LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView
                    } else {
                        PlayerView(ctx).apply {
                            useController = false
                            keepScreenOn = true
                        }
                    }
                    created.apply {
                        useController = false
                        keepScreenOn = true
                        setKeepContentOnPlayerReset(true)
                        player = exoPlayer
                        val applyKey = listOf(
                            effectiveAspectRatio,
                            computedResizeMode,
                            playbackState.videoInfo.width,
                            playbackState.videoInfo.height,
                            playbackState.videoInfo.pixelWidthHeightRatio,
                            containerSize.width,
                            containerSize.height,
                            useCompatTextureView
                        )
                        lastAppliedKeyRef[0] = applyKey
                        applyPlayerAspectRatio(
                            view = this,
                            exoPlayer = exoPlayer,
                            mode = effectiveAspectRatio,
                            resizeMode = computedResizeMode,
                            videoInfo = playbackState.videoInfo,
                            containerWidth = containerSize.width,
                            containerHeight = containerSize.height,
                            isTextureView = useCompatTextureView
                        )
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    // Only touch LayoutParams/Matrix/requestLayout when aspect ratio or video/container size
                    // ACTUALLY changes — never during normal playback frames, clock ticks, or bitrate updates!
                    val applyKey = listOf(
                        effectiveAspectRatio,
                        computedResizeMode,
                        playbackState.videoInfo.width,
                        playbackState.videoInfo.height,
                        playbackState.videoInfo.pixelWidthHeightRatio,
                        containerSize.width,
                        containerSize.height,
                        useCompatTextureView
                    )
                    if (lastAppliedKeyRef[0] != applyKey) {
                        lastAppliedKeyRef[0] = applyKey
                        applyPlayerAspectRatio(
                            view = view,
                            exoPlayer = exoPlayer,
                            mode = effectiveAspectRatio,
                            resizeMode = computedResizeMode,
                            videoInfo = playbackState.videoInfo,
                            containerWidth = containerSize.width,
                            containerHeight = containerSize.height,
                            isTextureView = useCompatTextureView
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Delayed Buffering Indicator (5s threshold so channels that open within 5s never flash a spinner)
        var showDelayedSpinner by remember { mutableStateOf(false) }
        LaunchedEffect(playbackState.isBuffering, playbackState.errorMessage) {
            if (playbackState.isBuffering && playbackState.errorMessage == null) {
                delay(5_000L)
                showDelayedSpinner = true
            } else {
                showDelayedSpinner = false
            }
        }
        if (showDelayedSpinner && playbackState.errorMessage == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .background(Color.Black.copy(alpha = 0.42f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = OmniColors.PrimaryGold,
                    strokeWidth = 3.5.dp,
                    modifier = Modifier.size(38.dp)
                )
            }
        }

        // Friendly Error / Reconnect Card (focusable on TV remote)
        if (playbackState.errorMessage != null) {
            val isIptvChannel = channel != null &&
                (channel.id.startsWith("iptvorg_") || channel.id.startsWith("extra_"))
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 520.dp),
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
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scaledSp(15f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier
                                .focusRequester(retryFocus)
                                .tvFocusRing(borderColor = Color.White),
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
                            modifier = Modifier.tvFocusRing(),
                            border = BorderStroke(1.5.dp, OmniColors.SecondaryCyan)
                        ) {
                            Text("Next Channel", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                        }
                        val altSources = activeChannelWithEpg?.alternateSources.orEmpty()
                        if (altSources.size > 1) {
                            OutlinedButton(
                                onClick = { activeDrawer = PlayerDrawerPanel.SOURCES },
                                modifier = Modifier.tvFocusRing(borderColor = OmniColors.PrimaryGold),
                                border = BorderStroke(1.5.dp, OmniColors.PrimaryGold)
                            ) {
                                Text("Switch Source (${altSources.size})", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (isIptvChannel && channel != null) {
                            OutlinedButton(
                                onClick = { onDisableDeadIptvChannel(channel) },
                                modifier = Modifier.tvFocusRing(borderColor = OmniColors.DangerRed),
                                border = BorderStroke(1.5.dp, OmniColors.DangerRed)
                            ) {
                                Text("Disable Dead Channel", color = OmniColors.DangerRed, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Lightweight Zapping Info Banner (shown automatically on channel change — NEVER blocks D-pad!)
        AnimatedVisibility(
            visible = infoBannerVisible && !hudVisible && !quickChannelDrawerOpen && activeDrawer == PlayerDrawerPanel.NONE && !editNumberDialogOpen && channel != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
        ) {
            if (channel != null) {
                val currentProg = activeChannelWithEpg?.currentProgram
                val nextProg = activeChannelWithEpg?.nextProgram
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isLandscape) 24.dp else 12.dp, vertical = 14.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ChannelLogoBox(channel = channel, size = 46.dp)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    ChannelNumberPill(number = channel.channelNumber, highlighted = true, compact = true)
                                    Text(
                                        text = channel.name,
                                        color = OmniColors.TextPrimary,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = scaledSp(17f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    playbackState.videoInfo.resolutionBadge?.let { QualityBadgePill(it) }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = currentClockText,
                                    color = OmniColors.PrimaryGold,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(14f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            if (currentProg != null) {
                                EpgProgramSummary(current = currentProg, next = nextProg, compact = false)
                            } else {
                                Text(
                                    text = "${channel.language.displayName} • ${channel.category.label}" +
                                        if (preferences.channelSourceType == com.omnijtv.app.core.model.ChannelSourceType.JIOTV_GO) {
                                            " • Fetching program info..."
                                        } else "",
                                    color = OmniColors.TextSecondary,
                                    fontSize = scaledSp(13f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // HUD Overlay (hidden while any drawer/dialog/quick-drawer is open so background Guide button never steals D-pad focus!)
        AnimatedVisibility(
            visible = hudVisible && !quickChannelDrawerOpen && activeDrawer == PlayerDrawerPanel.NONE && !editNumberDialogOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (isLandscape) {
                    // Ultra-compact Landscape HUD: keeps 85%+ of live video unobstructed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onBackToHome,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.Surface.copy(alpha = 0.85f),
                                contentColor = OmniColors.TextPrimary
                            ),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(40.dp)
                                .tvFocusRing(onFocusedChanged = { if (it) onKeepHudAlive() })
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Guide", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Guide", fontWeight = FontWeight.Bold, fontSize = scaledSp(13f), maxLines = 1, softWrap = false)
                        }

                        if (channel != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = OmniColors.Surface.copy(alpha = 0.82f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                                modifier = Modifier
                                    .padding(horizontal = 10.dp)
                                    .weight(1f, fill = false)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "#${channel.channelNumber}",
                                        color = OmniColors.PrimaryGold,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = scaledSp(13f),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = channel.name,
                                        color = OmniColors.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = scaledSp(13.5f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    playbackState.videoInfo.resolutionBadge?.let { QualityBadgePill(it) }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (previousChannel != null) {
                                var lastFocused by remember { mutableStateOf(false) }
                                Button(
                                    onClick = {
                                        onKeepHudAlive()
                                        onRecallLastChannel()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OmniColors.PrimaryGold,
                                        contentColor = OmniColors.OnPrimaryGold
                                    ),
                                    shape = RoundedCornerShape(50),
                                    border = if (lastFocused) BorderStroke(3.dp, Color.White) else null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .onFocusChanged {
                                            lastFocused = it.isFocused
                                            if (it.isFocused) onKeepHudAlive()
                                        }
                                ) {
                                    Icon(Icons.Rounded.History, contentDescription = "Last Channel", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Last", fontWeight = FontWeight.ExtraBold, fontSize = scaledSp(13f), maxLines = 1, softWrap = false)
                                }
                            }
                            TvFocusCircleButton(
                                icon = Icons.Rounded.Dialpad,
                                contentDescription = "Dial #",
                                size = 42.dp,
                                iconSize = 20.dp,
                                isPrimary = false,
                                onFocused = onKeepHudAlive,
                                onClick = {
                                    onKeepHudAlive()
                                    onOpenDialpad()
                                }
                            )
                            TvFocusCircleButton(
                                icon = Icons.Rounded.Settings,
                                contentDescription = "Player Options",
                                size = 42.dp,
                                iconSize = 20.dp,
                                isPrimary = false,
                                onFocused = onKeepHudAlive,
                                onClick = {
                                    onKeepHudAlive()
                                    activeDrawer = PlayerDrawerPanel.OPTIONS_MENU
                                }
                            )
                        }
                    }

                    // Center Transport Cluster: [Prev] [-10s] [Play/Pause] [+10s] [Next]
                    // (-10s / +10s appear automatically on seekable/catchup streams)
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        TvFocusCircleButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous channel",
                            size = 54.dp,
                            iconSize = 28.dp,
                            isPrimary = false,
                            onFocused = onKeepHudAlive,
                            onClick = {
                                onKeepHudAlive()
                                onStepChannel(-1)
                            }
                        )

                        if (playbackState.isSeekable) {
                            TvFocusCircleButton(
                                icon = Icons.Rounded.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                size = 54.dp,
                                iconSize = 26.dp,
                                isPrimary = false,
                                onFocused = onKeepHudAlive,
                                onClick = {
                                    onKeepHudAlive()
                                    onSeekBy(-10_000L)
                                }
                            )
                        }

                        TvFocusCircleButton(
                            icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            size = 74.dp,
                            iconSize = 38.dp,
                            isPrimary = true,
                            modifier = Modifier.focusRequester(playPauseFocus),
                            onFocused = onKeepHudAlive,
                            onClick = {
                                onKeepHudAlive()
                                onTogglePlayPause()
                            }
                        )

                        if (playbackState.isSeekable) {
                            TvFocusCircleButton(
                                icon = Icons.Rounded.Forward10,
                                contentDescription = "Forward 10 seconds",
                                size = 54.dp,
                                iconSize = 26.dp,
                                isPrimary = false,
                                onFocused = onKeepHudAlive,
                                onClick = {
                                    onKeepHudAlive()
                                    onSeekBy(10_000L)
                                }
                            )
                        }

                        TvFocusCircleButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "Next channel",
                            size = 54.dp,
                            iconSize = 28.dp,
                            isPrimary = false,
                            onFocused = onKeepHudAlive,
                            onClick = {
                                onKeepHudAlive()
                                onStepChannel(1)
                            }
                        )
                    }

                    // Semi-transparent Bottom Info Banner: channel #, name, resolution & current program
                    if (channel != null) {
                        val currentProg = activeChannelWithEpg?.currentProgram
                        val nextProg = activeChannelWithEpg?.nextProgram
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 24.dp, vertical = 14.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = Color.Black.copy(alpha = 0.62f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                ChannelLogoBox(channel = channel, size = 48.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            ChannelNumberPill(number = channel.channelNumber, highlighted = true, compact = true)
                                            Text(
                                                text = channel.name,
                                                color = OmniColors.TextPrimary,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = scaledSp(17f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            playbackState.videoInfo.resolutionBadge?.let { QualityBadgePill(it) }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = currentClockText,
                                            color = OmniColors.PrimaryGold,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(14f),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    if (currentProg != null) {
                                        EpgProgramSummary(
                                            current = currentProg,
                                            next = nextProg,
                                            compact = false
                                        )
                                    } else {
                                        Text(
                                            text = "${channel.language.displayName} • ${channel.category.label}",
                                            color = OmniColors.TextSecondary,
                                            fontSize = scaledSp(12.5f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                // Modern Portrait Top Bar: Guide & Dial # strictly single-line pills; cross-language badge sits cleanly below
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onBackToHome,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.SurfaceElevated.copy(alpha = 0.92f),
                                contentColor = OmniColors.TextPrimary
                            ),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Guide",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Guide",
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(14f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (previousChannel != null) {
                                Button(
                                    onClick = {
                                        onKeepHudAlive()
                                        onRecallLastChannel()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OmniColors.PrimaryGold,
                                        contentColor = OmniColors.OnPrimaryGold
                                    ),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.height(44.dp)
                                ) {
                                    Icon(Icons.Rounded.History, contentDescription = "Last Channel", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Last", fontWeight = FontWeight.ExtraBold, fontSize = scaledSp(14f), maxLines = 1, softWrap = false)
                                }
                            }
                            Button(
                                onClick = {
                                    onKeepHudAlive()
                                    onOpenDialpad()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OmniColors.SurfaceElevated.copy(alpha = 0.92f),
                                    contentColor = OmniColors.TextPrimary
                                ),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                modifier = Modifier.height(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Dialpad,
                                    contentDescription = "Dial Channel Number",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Dial #",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(14f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    if (crossLanguageBadge != null && channel != null) {
                        CrossLanguageBadge(
                            channelLanguage = crossLanguageBadge,
                            channelNumber = channel.channelNumber
                        )
                    }
                }

                // Modern Frosted Glass Bottom Control Dock (symmetrical 2-row grid)
                if (channel != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = OmniColors.Surface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                        shadowElevation = 12.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Channel Identity Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelLogoBox(channel = channel, size = 54.dp)
                                Spacer(Modifier.width(12.dp))

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = channel.name,
                                            color = OmniColors.TextPrimary,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(19f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        playbackState.videoInfo.resolutionBadge?.let { QualityBadgePill(it) }
                                            ?: channel.qualityBadge?.let { QualityBadgePill(it) }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = OmniColors.PrimaryGold.copy(alpha = 0.18f),
                                            border = BorderStroke(1.dp, OmniColors.PrimaryGold.copy(alpha = 0.55f))
                                        ) {
                                            Text(
                                                text = "#${channel.channelNumber}",
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                                color = OmniColors.PrimaryGold,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = scaledSp(12f),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        Text(
                                            text = "${channel.language.displayName} • ${preferences.aspectRatioMode.label.substringBefore(" (")}",
                                            color = OmniColors.TextMuted,
                                            fontSize = scaledSp(12.5f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    shape = CircleShape,
                                    color = if (channel.isFavorite) {
                                        OmniColors.PrimaryGold.copy(alpha = 0.18f)
                                    } else {
                                        Color.White.copy(alpha = 0.06f)
                                    }
                                ) {
                                    IconButton(
                                        onClick = {
                                            onKeepHudAlive()
                                            onToggleFavorite(channel)
                                        },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                            contentDescription = "Favorite",
                                            tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextSecondary
                                        )
                                    }
                                }
                            }

                            if (preferences.showEpg &&
                                (activeChannelWithEpg.currentProgram != null || activeChannelWithEpg.nextProgram != null)
                            ) {
                                EpgProgramSummary(
                                    current = activeChannelWithEpg.currentProgram,
                                    next = activeChannelWithEpg.nextProgram
                                )
                            }

                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                            // Row 1: Symmetrical Transport Row (CH- | Play/Pause | CH+)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TransportPillButton(
                                    icon = Icons.Rounded.KeyboardArrowDown,
                                    label = "CH -",
                                    isPrimary = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onKeepHudAlive()
                                        onStepChannel(-1)
                                    }
                                )
                                TransportPillButton(
                                    icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    label = if (playbackState.isPlaying) "Pause" else "Play",
                                    isPrimary = true,
                                    modifier = Modifier.weight(1.15f),
                                    onClick = {
                                        onKeepHudAlive()
                                        onTogglePlayPause()
                                    }
                                )
                                TransportPillButton(
                                    icon = Icons.Rounded.KeyboardArrowUp,
                                    label = "CH +",
                                    isPrimary = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onKeepHudAlive()
                                        onStepChannel(1)
                                    }
                                )
                            }

                            // Row 2: Symmetrical Utility Tiles (Audio | Quality | Channels)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                UtilityTileButton(
                                    icon = Icons.Rounded.Audiotrack,
                                    label = "Audio",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onKeepHudAlive()
                                        activeDrawer = PlayerDrawerPanel.AUDIO_SUBTITLES
                                    }
                                )
                                UtilityTileButton(
                                    icon = Icons.Rounded.HighQuality,
                                    label = "Quality",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onKeepHudAlive()
                                        activeDrawer = PlayerDrawerPanel.QUALITY_ASPECT
                                    }
                                )
                                UtilityTileButton(
                                    icon = Icons.AutoMirrored.Rounded.List,
                                    label = "Channels",
                                    modifier = Modifier.weight(1f),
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
        }

        // Quick Channel Drawer (Floating rounded box — opened by D-pad Left, Red button, or Mode B Up/Down)
        // Includes compact category filter pills! Moving Up/Down only highlights; channel changes ONLY on OK press.
        if (quickChannelDrawerOpen) {
            BackHandler(enabled = !editNumberDialogOpen && activeDrawer == PlayerDrawerPanel.NONE) {
                onCloseQuickDrawer()
            }
        }
        AnimatedVisibility(
            visible = quickChannelDrawerOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .safeDrawingPadding()
                .padding(start = 14.dp, top = 22.dp, bottom = 22.dp)
        ) {
            val drawerFocus = remember { FocusRequester() }
            val drawerListState = androidx.compose.foundation.lazy.rememberLazyListState()
            var selectedDrawerCategory by remember { mutableStateOf(ChannelCategory.ALL) }

            val epgLookup = remember(allChannels) {
                allChannels.associateBy { it.channel.id }
            }
            val hiddenIds = remember(preferences.hiddenChannelIds, preferences.deadIptvChannelIds) {
                preferences.hiddenChannelIds + preferences.deadIptvChannelIds
            }
            val categoryCounts = remember(
                masterChannels,
                preferences.appLanguage,
                preferences.freeToAirOnly,
                preferences.groupLanguagesTogether,
                preferences.includeMultiAudioInFilter,
                hiddenIds,
                preferences.customCategoryChannelIds
            ) {
                if (masterChannels.isEmpty()) {
                    emptyMap()
                } else {
                    com.omnijtv.app.ui.viewmodel.ChannelIndexEngine.computeCategoryCounts(
                        allChannels = masterChannels,
                        languageFilter = preferences.appLanguage,
                        freeToAirOnly = preferences.freeToAirOnly,
                        groupLanguagesTogether = preferences.groupLanguagesTogether,
                        includeMultiAudio = preferences.includeMultiAudioInFilter,
                        hiddenChannelIds = hiddenIds,
                        customCategoryChannelIds = preferences.customCategoryChannelIds
                    )
                }
            }
            val drawerCategories = remember(categoryCounts) {
                if (categoryCounts.isEmpty()) {
                    listOf(ChannelCategory.ALL)
                } else {
                    ChannelCategory.entries.filter { cat ->
                        cat == ChannelCategory.ALL || (categoryCounts[cat] ?: 0) > 0
                    }
                }
            }
            val drawerChannels = remember(
                selectedDrawerCategory,
                allChannels,
                masterChannels,
                preferences.appLanguage,
                preferences.freeToAirOnly,
                preferences.groupLanguagesTogether,
                preferences.includeMultiAudioInFilter,
                hiddenIds,
                preferences.customChannelOrder,
                preferences.customCategoryChannelIds,
                preferences.preferredChannelSources
            ) {
                if (selectedDrawerCategory == ChannelCategory.ALL || masterChannels.isEmpty()) {
                    allChannels
                } else {
                    com.omnijtv.app.ui.viewmodel.ChannelIndexEngine.filterChannels(
                        allChannels = masterChannels,
                        epgByChannel = emptyMap(),
                        languageFilter = preferences.appLanguage,
                        categoryFilter = selectedDrawerCategory,
                        freeToAirOnly = preferences.freeToAirOnly,
                        groupLanguagesTogether = preferences.groupLanguagesTogether,
                        includeMultiAudio = preferences.includeMultiAudioInFilter,
                        hiddenChannelIds = hiddenIds,
                        customChannelOrder = preferences.customChannelOrder,
                        customCategoryChannelIds = preferences.customCategoryChannelIds,
                        preferredChannelSources = preferences.preferredChannelSources
                    ).map { item ->
                        epgLookup[item.channel.id]?.copy(
                            channel = item.channel,
                            alternateSources = item.alternateSources
                        ) ?: item
                    }
                }
            }

            val targetDrawerId = drawerChannels.firstOrNull { it.channel.id == channel?.id }?.channel?.id
                ?: drawerChannels.firstOrNull()?.channel?.id
            LaunchedEffect(Unit) {
                val activeIdx = drawerChannels.indexOfFirst { it.channel.id == targetDrawerId }
                if (activeIdx >= 0) {
                    drawerListState.scrollToItem(index = activeIdx, scrollOffset = -120)
                }
                withFrameNanos { }
                withFrameNanos { }
                runCatching { drawerFocus.requestFocus() }
            }
            LaunchedEffect(selectedDrawerCategory) {
                if (drawerChannels.isNotEmpty()) {
                    drawerListState.scrollToItem(0)
                }
            }

            val floatingShape = RoundedCornerShape(
                topStart = 18.dp,
                bottomStart = 18.dp,
                topEnd = 28.dp,
                bottomEnd = 28.dp
            )
            Surface(
                modifier = Modifier
                    .fillMaxHeight(0.88f)
                    .padding(end = 16.dp)
                    .widthIn(min = 340.dp, max = 520.dp),
                shape = floatingShape,
                color = OmniColors.Surface.copy(alpha = 0.94f),
                border = BorderStroke(1.5.dp, OmniColors.PrimaryGold.copy(alpha = 0.85f)),
                shadowElevation = if (com.omnijtv.app.ui.theme.LocalIsLowRamTv.current) 0.dp else 18.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Channels",
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(20f)
                            )
                            Text(
                                text = "Left: categories • OK: switch • Right/Back: close",
                                color = OmniColors.TextMuted,
                                fontSize = scaledSp(10.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onCloseQuickDrawer,
                            modifier = Modifier.tvFocusRing()
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = OmniColors.TextPrimary)
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (drawerCategories.size > 1) {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp),
                                modifier = Modifier
                                    .width(128.dp)
                                    .fillMaxHeight()
                                    .background(
                                        OmniColors.Background.copy(alpha = 0.55f),
                                        RoundedCornerShape(14.dp)
                                    )
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                                            runCatching { drawerFocus.requestFocus() }
                                            true
                                        } else {
                                            false
                                        }
                                    }
                            ) {
                                items(drawerCategories, key = { it.name }) { cat ->
                                    val isCatSelected = cat == selectedDrawerCategory
                                    var catFocused by remember { mutableStateOf(false) }
                                    val catCount = if (cat == ChannelCategory.ALL) {
                                        categoryCounts[ChannelCategory.ALL] ?: allChannels.size
                                    } else {
                                        categoryCounts[cat] ?: 0
                                    }
                                    Surface(
                                        onClick = { selectedDrawerCategory = cat },
                                        shape = RoundedCornerShape(10.dp),
                                        color = when {
                                            isCatSelected -> OmniColors.PrimaryGold
                                            catFocused -> OmniColors.SurfaceElevated
                                            else -> Color.Transparent
                                        },
                                        border = if (catFocused) {
                                            BorderStroke(2.dp, Color.White)
                                        } else {
                                            null
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { catFocused = it.isFocused }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = cat.label,
                                                color = if (isCatSelected) OmniColors.OnPrimaryGold else OmniColors.TextPrimary,
                                                fontWeight = if (isCatSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                                fontSize = scaledSp(12f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (catCount > 0) {
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = catCount.toString(),
                                                    color = if (isCatSelected) OmniColors.OnPrimaryGold.copy(alpha = 0.8f) else OmniColors.TextMuted,
                                                    fontSize = scaledSp(10.5f),
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            state = drawerListState,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                                        onCloseQuickDrawer()
                                        true
                                    } else {
                                        false
                                    }
                                }
                        ) {
                            items(drawerChannels, key = { it.channel.id }, contentType = { "quick_drawer_ch" }) { item ->
                                val ch = item.channel
                                FocusableCard(
                                    onClick = { onSelectChannel(ch) },
                                    isSelected = ch.id == channel?.id,
                                    cornerRadius = 14.dp,
                                    modifier = if (ch.id == targetDrawerId) Modifier.focusRequester(drawerFocus) else Modifier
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
        }

        // Compact Landscape Options / Settings Drawer
        if (activeDrawer == PlayerDrawerPanel.OPTIONS_MENU && channel != null) {
            val inMyList = channel.id in preferences.customCategoryChannelIds
            PlayerOverlayDrawer(
                title = "Player Settings",
                onDismiss = { activeDrawer = PlayerDrawerPanel.NONE }
            ) { firstFocus ->
                val altSources = activeChannelWithEpg?.alternateSources.orEmpty()
                if (altSources.size > 1) {
                    val currentLabel = com.omnijtv.app.ui.viewmodel.ChannelIndexEngine
                        .resolveSourceLabel(channel, preferences.additionalM3uUrls)
                    DrawerOptionRow(
                        label = "Switch Source (${altSources.size}) — Current: $currentLabel",
                        selected = true,
                        onClick = { activeDrawer = PlayerDrawerPanel.SOURCES }
                    )
                }
                DrawerOptionRow(
                    label = "Audio Language & Subtitles",
                    selected = false,
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = { activeDrawer = PlayerDrawerPanel.AUDIO_SUBTITLES }
                )
                DrawerOptionRow(
                    label = "Picture Quality & Aspect Ratio (${effectiveAspectRatio.label.substringBefore(" (")})",
                    selected = false,
                    onClick = { activeDrawer = PlayerDrawerPanel.QUALITY_ASPECT }
                )
                DrawerOptionRow(
                    label = "Change Channel Number (#${channel.channelNumber})",
                    selected = preferences.customChannelNumbers.containsKey(channel.id),
                    onClick = {
                        activeDrawer = PlayerDrawerPanel.NONE
                        editNumberDialogOpen = true
                    }
                )
                DrawerOptionRow(
                    label = if (channel.isFavorite) "Remove from Favorites" else "Add to Favorites",
                    selected = channel.isFavorite,
                    onClick = { onToggleFavorite(channel) }
                )
                DrawerOptionRow(
                    label = if (inMyList) "Remove from My List" else "Add to My List (Custom Category)",
                    selected = inMyList,
                    onClick = { onToggleMyList(channel) }
                )
                DrawerOptionRow(
                    label = "Dial Channel Number",
                    selected = false,
                    onClick = {
                        activeDrawer = PlayerDrawerPanel.NONE
                        onOpenDialpad()
                    }
                )
                DrawerOptionRow(
                    label = "Browse Channels",
                    selected = false,
                    onClick = {
                        activeDrawer = PlayerDrawerPanel.NONE
                        onOpenQuickDrawer()
                    }
                )
                DrawerOptionRow(
                    label = "Remove Channel from List",
                    selected = false,
                    onClick = {
                        activeDrawer = PlayerDrawerPanel.NONE
                        onHideChannel(channel)
                    }
                )
            }
        }

        // Audio & Subtitle Switcher Drawer
        if (activeDrawer == PlayerDrawerPanel.AUDIO_SUBTITLES) {
            PlayerOverlayDrawer(
                title = "Audio Language & Subtitles",
                onDismiss = { activeDrawer = PlayerDrawerPanel.OPTIONS_MENU }
            ) { firstFocus ->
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
                    playbackState.audioTracks.forEachIndexed { idx, track ->
                        DrawerOptionRow(
                            label = track.label,
                            selected = track.isSelected,
                            modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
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
                    modifier = if (playbackState.audioTracks.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                    onClick = { onSelectSubtitleTrack(null) }
                )
                playbackState.subtitleTracks.forEach { sub ->
                    DrawerOptionRow(
                        label = sub.label,
                        selected = sub.isSelected,
                        onClick = { onSelectSubtitleTrack(sub) }
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Sound Enhancement",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                DrawerOptionRow(
                    label = if (preferences.voiceEnhancementEnabled) "Voice Enhancement: ON (Dialogue Boost)" else "Voice Enhancement: OFF",
                    selected = preferences.voiceEnhancementEnabled,
                    onClick = { onToggleVoiceEnhancement(!preferences.voiceEnhancementEnabled) }
                )
                DrawerOptionRow(
                    label = if (preferences.volumeLevellingEnabled) "Volume Levelling: ON (Smooth Loudness)" else "Volume Levelling: OFF",
                    selected = preferences.volumeLevellingEnabled,
                    onClick = { onToggleVolumeLevelling(!preferences.volumeLevellingEnabled) }
                )
            }
        }

        // Video Quality (up to 4K) & Aspect Ratio Drawer
        if (activeDrawer == PlayerDrawerPanel.QUALITY_ASPECT) {
            val activeQuality = playbackState.activeQualityOverride ?: preferences.defaultQuality
            PlayerOverlayDrawer(
                title = "Picture Quality & Aspect Ratio",
                onDismiss = { activeDrawer = PlayerDrawerPanel.OPTIONS_MENU }
            ) { firstFocus ->
                Text(
                    text = "Session Picture Quality (Live: ${playbackState.videoInfo.resolutionBadge ?: "Detecting..."})",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                VideoQuality.entries.forEachIndexed { idx, q ->
                    DrawerOptionRow(
                        label = q.label,
                        selected = activeQuality == q,
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onClick = { onSelectQualityOverride(q) }
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (channel != null) {
                        "Aspect Ratio for ${channel.name}"
                    } else {
                        "Screen Fit / Aspect Ratio"
                    },
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(16f)
                )
                val diagEngine = if (useCompatTextureView) "TextureView (GPU Matrix)" else "SurfaceView (DRM/4K)"
                val diagDims = if (playbackState.videoInfo.width > 0 && playbackState.videoInfo.height > 0) {
                    "${playbackState.videoInfo.width}×${playbackState.videoInfo.height}"
                } else {
                    "detecting"
                }
                Text(
                    text = "Stream: $diagDims • Mode: ${effectiveAspectRatio.name} • Engine: $diagEngine",
                    color = OmniColors.TextMuted,
                    fontSize = scaledSp(12f)
                )
                if (channel != null) {
                    DrawerOptionRow(
                        label = "Use Global Default (${preferences.aspectRatioMode.label})",
                        selected = channelAspectOverride == null,
                        onClick = { onSelectChannelAspectRatio(channel.id, null) }
                    )
                }
                AspectRatioMode.entries.forEach { mode ->
                    val modeLabel = when (mode) {
                        AspectRatioMode.AUTO -> "Auto — Smart 16:9 / 4:3"
                        AspectRatioMode.FIT -> "Fit (Original 4:3 / 16:9)"
                        AspectRatioMode.FILL -> "Fill (Stretch to 16:9)"
                        AspectRatioMode.ZOOM -> "Zoom (Crop to 16:9)"
                    }
                    DrawerOptionRow(
                        label = modeLabel,
                        selected = if (channel != null) channelAspectOverride == mode else preferences.aspectRatioMode == mode,
                        onClick = {
                            if (channel != null) {
                                onSelectChannelAspectRatio(channel.id, mode)
                            } else {
                                onSelectAspectRatio(mode)
                            }
                        }
                    )
                }
                if (channel != null && channelAspectOverride != null) {
                    Spacer(Modifier.height(6.dp))
                    DrawerOptionRow(
                        label = "Apply ${channelAspectOverride.label} to All Channels",
                        selected = false,
                        onClick = {
                            onSelectAspectRatio(channelAspectOverride)
                            onSelectChannelAspectRatio(channel.id, null)
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                DrawerOptionRow(
                    label = "TV Compatibility Video Mode (fixes Aspect Ratio on older TVs)",
                    selected = preferences.useCompatibilityVideoView,
                    onClick = {
                        onToggleCompatibilityVideoView(!preferences.useCompatibilityVideoView)
                    }
                )
            }
        }

        // Multi-Source Stream Switcher Drawer (JioTV Go / IPTV-org / CNCVerse / Addons)
        if (activeDrawer == PlayerDrawerPanel.SOURCES && channel != null) {
            val sources = activeChannelWithEpg?.alternateSources.orEmpty().ifEmpty { listOf(channel) }
            PlayerOverlayDrawer(
                title = "Choose Source — ${channel.name}",
                onDismiss = { activeDrawer = PlayerDrawerPanel.NONE }
            ) { firstFocus ->
                Text(
                    text = "${sources.size} source(s) found for this channel. Your choice is remembered automatically.",
                    color = OmniColors.TextSecondary,
                    fontSize = scaledSp(13.5f)
                )
                sources.forEachIndexed { idx, variant ->
                    val label = com.omnijtv.app.ui.viewmodel.ChannelIndexEngine
                        .resolveSourceLabel(variant, preferences.additionalM3uUrls)
                    val streamKind = when {
                        variant.drmLicenseUrl.isNotBlank() || variant.streamUrl.contains("/live/mpd/", true) -> "DASH DRM"
                        variant.streamUrl.contains(".m3u8", true) -> "HLS"
                        else -> "Live"
                    }
                    val qual = variant.qualityBadge?.let { " • $it" }.orEmpty()
                    DrawerOptionRow(
                        label = "$label$qual ($streamKind) — ${variant.name}",
                        selected = variant.id == channel.id,
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onClick = {
                            activeDrawer = PlayerDrawerPanel.NONE
                            if (variant.id != channel.id) {
                                onSelectChannelSource(variant)
                            }
                        }
                    )
                }
            }
        }

        // In-Player Channel Number Editor (reuses the TV-safe Swap / Free # dialog live over playback!)
        if (editNumberDialogOpen && channel != null) {
            ChannelManageDialog(
                channel = channel,
                allChannels = masterChannels.ifEmpty { allChannels.map { it.channel } },
                isCustomNumber = preferences.customChannelNumbers.containsKey(channel.id),
                isInMyList = channel.id in preferences.customCategoryChannelIds,
                currentPosition = 1,
                totalCount = allChannels.size.coerceAtLeast(1),
                initialMode = ManageSheetMode.EDIT_NUMBER,
                showOrderControls = false,
                onSetChannelNumber = { newNum -> onSetChannelNumber(channel, newNum) },
                onSwapChannelNumbers = { other -> onSwapChannelNumbers(channel, other) },
                onResetChannelNumber = { onResetChannelNumber(channel.id) },
                onToggleMyList = { onToggleMyList(channel) },
                onInputFocusChange = onInputFocusChange,
                onDismiss = { editNumberDialogOpen = false }
            )
        }
    }
    }
}

@Composable
private fun TvFocusCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    isPrimary: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.12f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "hudCircleScale"
    )
    Surface(
        shape = CircleShape,
        color = when {
            focused && isPrimary -> OmniColors.PrimaryGold
            focused -> Color.Black.copy(alpha = 0.88f)
            isPrimary -> Color.Black.copy(alpha = 0.72f)
            else -> Color.Black.copy(alpha = 0.60f)
        },
        border = BorderStroke(
            width = if (focused) 3.dp else if (isPrimary) 2.dp else 1.dp,
            color = when {
                focused -> Color.White
                isPrimary -> OmniColors.PrimaryGold.copy(alpha = 0.9f)
                else -> Color.White.copy(alpha = 0.26f)
            }
        ),
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .focusable()
            .onPreviewKeyEvent { ev ->
                val isCenter = ev.key == Key.DirectionCenter ||
                    ev.key == Key.Enter ||
                    ev.key == Key.NumPadEnter
                // Swallow key repeats and let clickable handle single press-and-release cleanly
                isCenter && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount > 0
            }
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    focused && isPrimary -> OmniColors.OnPrimaryGold
                    focused -> OmniColors.PrimaryGold
                    isPrimary -> OmniColors.PrimaryGold
                    else -> OmniColors.TextPrimary
                },
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun TransportPillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isPrimary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isPrimary) OmniColors.PrimaryGold else OmniColors.SurfaceElevated,
            contentColor = if (isPrimary) OmniColors.OnPrimaryGold else OmniColors.TextPrimary
        ),
        border = if (isPrimary) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            fontWeight = FontWeight.ExtraBold,
            fontSize = scaledSp(14f),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun UtilityTileButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(58.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = OmniColors.SecondaryCyan,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                color = OmniColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = scaledSp(12f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun rememberCurrentClockText(): String {
    val formatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    var text by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            text = formatter.format(Date())
            delay(15_000L)
        }
    }
    return text
}

@Composable
private fun PlayerOverlayDrawer(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable (firstFocus: FocusRequester) -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(title) {
        withFrameNanos { }
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    // Separate Dialog window guarantees complete TV focus isolation and clean Back handling
    // so D-pad navigation or Back inside Audio / Quality NEVER leaks to the background HUD!
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler { onDismiss() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .pointerInput(Unit) {
                    detectTapGestures { onDismiss() }
                },
            contentAlignment = Alignment.CenterEnd
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(min = 320.dp, max = 440.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { /* absorb taps inside panel */ }
                    },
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
                                content(firstFocus)
                            }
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FocusableCard(
        onClick = onClick,
        isSelected = selected,
        cornerRadius = 12.dp,
        modifier = modifier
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

/**
 * Forces Media3 aspect ratio using:
 * 1. **TextureView**: GPU `Matrix.setScale` transform directly on the TextureView (bypasses Media3's
 *    `AspectRatioFrameLayout` & hw-composer bugs completely — guaranteed to work on older 32" Mi TVs!).
 * 2. **SurfaceView** (DRM / 4K): explicit pixel `FrameLayout.LayoutParams(widthPx, heightPx, Gravity.CENTER)`
 *    plus `exoPlayer.videoScalingMode` and `contentFrame.setResizeMode`.
 */
@OptIn(UnstableApi::class)
private fun applyPlayerAspectRatio(
    view: PlayerView,
    exoPlayer: ExoPlayer,
    mode: AspectRatioMode,
    resizeMode: Int,
    videoInfo: com.omnijtv.app.player.VideoStreamInfo,
    containerWidth: Int,
    containerHeight: Int,
    isTextureView: Boolean
) {
    val contentFrame = view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
    val surfaceView = view.videoSurfaceView
    val hasDims = videoInfo.width > 0 && videoInfo.height > 0
    val spec = PlayerTrackAndAspectHelper.computeVideoSurfaceScale(
        mode = mode,
        videoWidth = videoInfo.width,
        videoHeight = videoInfo.height,
        pixelWidthHeightRatio = videoInfo.pixelWidthHeightRatio,
        containerWidth = containerWidth,
        containerHeight = containerHeight
    )

    if (isTextureView && surfaceView is TextureView) {
        // Let Media3 stretch TextureView to fill container, then apply exact GPU Matrix transform!
        view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
        contentFrame?.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL)
        contentFrame?.setAspectRatio(0f)
        if (contentFrame != null && contentFrame.layoutParams?.width != FrameLayout.LayoutParams.MATCH_PARENT) {
            contentFrame.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        val applyMatrix = {
            val vw = surfaceView.width.takeIf { it > 0 } ?: containerWidth
            val vh = surfaceView.height.takeIf { it > 0 } ?: containerHeight
            if (vw > 0 && vh > 0) {
                val matrix = Matrix()
                matrix.setScale(spec.scaleX, spec.scaleY, vw / 2f, vh / 2f)
                surfaceView.setTransform(matrix)
                surfaceView.invalidate()
            }
        }
        applyMatrix()
        surfaceView.post { applyMatrix() }
        return
    }

    // SurfaceView path (DRM L1 & 4K UHD): keep contentFrame bounded to MATCH_PARENT so Amlogic/low-end
    // hw-composers never get off-screen overscan SurfaceView sizes or double-scaling blur on SD/low-quality streams.
    view.resizeMode = resizeMode
    val desiredScalingMode = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
        C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
    } else {
        C.VIDEO_SCALING_MODE_SCALE_TO_FIT
    }
    if (exoPlayer.videoScalingMode != desiredScalingMode) {
        runCatching { exoPlayer.videoScalingMode = desiredScalingMode }
    }
    if (contentFrame != null) {
        contentFrame.setResizeMode(resizeMode)
        if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) {
            contentFrame.setAspectRatio(0f)
        } else if (hasDims && videoInfo.effectiveAspectRatio > 0f) {
            contentFrame.setAspectRatio(videoInfo.effectiveAspectRatio)
        }
        val lp = contentFrame.layoutParams
        if (lp == null ||
            lp.width != FrameLayout.LayoutParams.MATCH_PARENT ||
            lp.height != FrameLayout.LayoutParams.MATCH_PARENT
        ) {
            contentFrame.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        contentFrame.requestLayout()
    }
    view.requestLayout()
}

