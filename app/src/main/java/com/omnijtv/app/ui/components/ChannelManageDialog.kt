package com.omnijtv.app.ui.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.ui.theme.LocalIsLowRamTv
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp
import kotlinx.coroutines.delay

enum class ManageSheetMode {
    MAIN,
    EDIT_NUMBER,
    JUMP_POSITION
}

/**
 * Modern, TV-safe Channel Options sheet inspired by Apple tvOS grouped settings.
 * - Zero inline text fields (so D-pad navigation on TV NEVER opens the keyboard).
 * - Built-in numeric keypad sub-view for changing channel # or jumping to a list position.
 * - Duplicate channel numbers show a clear warning with Swap and Free # options.
 */
@Composable
fun ChannelManageDialog(
    channel: Channel,
    allChannels: List<Channel> = emptyList(),
    isCustomNumber: Boolean = false,
    isInMyList: Boolean = false,
    currentPosition: Int,
    totalCount: Int,
    initialMode: ManageSheetMode = ManageSheetMode.MAIN,
    showOrderControls: Boolean = true,
    onSetChannelNumber: (Int) -> Unit = {},
    onSwapChannelNumbers: (Channel) -> Unit = {},
    onResetChannelNumber: () -> Unit = {},
    onToggleMyList: () -> Unit = {},
    onMoveDelta: (Int) -> Unit = {},
    onMoveToPosition: (Int) -> Unit = {},
    onHideChannel: () -> Unit = {},
    alternateSources: List<Channel> = emptyList(),
    additionalM3uUrls: List<String> = emptyList(),
    onSelectSource: (Channel) -> Unit = {},
    onInputFocusChange: (Boolean) -> Unit = {},
    onDismiss: () -> Unit
) {
    val isTv = LocalIsTv.current
    val isLowRamTv = LocalIsLowRamTv.current
    var mode by remember(channel.id, initialMode) { mutableStateOf(initialMode) }
    var digits by remember(channel.id) { mutableStateOf("") }
    var conflictChannel by remember(channel.id) { mutableStateOf<Channel?>(null) }
    var suggestedFreeNumber by remember(channel.id) { mutableStateOf<Int?>(null) }
    var feedback by remember(channel.id) { mutableStateOf<String?>(null) }

    // Guard against the trailing KeyUp / repeated KeyDown from the long-press OK that opened this dialog.
    // On Android TV, the new Dialog window receives the KeyUp when the user releases OK, which previously
    // triggered the first focused button (Close) and dismissed the options sheet immediately!
    val openedAtMs = remember(channel.id) { SystemClock.elapsedRealtime() }
    var awaitingInitialRelease by remember(channel.id) { mutableStateOf(true) }
    LaunchedEffect(channel.id) {
        delay(800L)
        awaitingInitialRelease = false
    }
    val safeDismiss: () -> Unit = {
        if (SystemClock.elapsedRealtime() - openedAtMs >= 400L) {
            onDismiss()
        }
    }

    DisposableEffect(mode) {
        // Prevent TV remote global dialer from hijacking keys while using the keypad sub-view
        onInputFocusChange(mode != ManageSheetMode.MAIN)
        onDispose { onInputFocusChange(false) }
    }

    val usedNumbers = remember(allChannels) {
        allChannels.map { it.channelNumber }.toSet()
    }

    fun findNearestFree(start: Int): Int {
        var candidate = start.coerceIn(1, 9999)
        while (candidate in usedNumbers && candidate < 9999) candidate++
        if (candidate in usedNumbers) {
            candidate = 1
            while (candidate in usedNumbers && candidate < 9999) candidate++
        }
        return candidate
    }

    Dialog(
        onDismissRequest = {
            if (mode != ManageSheetMode.MAIN && initialMode == ManageSheetMode.MAIN) {
                mode = ManageSheetMode.MAIN
            } else {
                safeDismiss()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler {
            if (mode != ManageSheetMode.MAIN && initialMode == ManageSheetMode.MAIN) {
                mode = ManageSheetMode.MAIN
            } else {
                onDismiss()
            }
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .padding(vertical = 20.dp)
                .onPreviewKeyEvent { ev ->
                    val isCenter = ev.key == Key.DirectionCenter ||
                        ev.key == Key.Enter ||
                        ev.key == Key.NumPadEnter
                    if (awaitingInitialRelease && isCenter) {
                        val elapsed = SystemClock.elapsedRealtime() - openedAtMs
                        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount > 0) {
                            return@onPreviewKeyEvent true
                        }
                        if (ev.type == KeyEventType.KeyUp) {
                            awaitingInitialRelease = false
                            if (elapsed < 1500L) {
                                return@onPreviewKeyEvent true
                            }
                        }
                    } else if (awaitingInitialRelease && ev.type == KeyEventType.KeyDown &&
                        (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
                            ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight ||
                            ev.key == Key.Back)
                    ) {
                        awaitingInitialRelease = false
                    }
                    false
                },
            shape = RoundedCornerShape(28.dp),
            color = OmniColors.Surface,
            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
            shadowElevation = if (isLowRamTv) 0.dp else 24.dp
        ) {
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    if (isTv) {
                        fadeIn(tween(80)) togetherWith fadeOut(tween(60))
                    } else {
                        fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                    }
                },
                label = "manageSheetMode"
            ) { currentMode ->
                when (currentMode) {
                    ManageSheetMode.MAIN -> MainManageView(
                        channel = channel,
                        isCustomNumber = isCustomNumber,
                        isInMyList = isInMyList,
                        showOrderControls = showOrderControls,
                        currentPosition = currentPosition,
                        totalCount = totalCount,
                        onOpenEditNumber = {
                            if (awaitingInitialRelease && SystemClock.elapsedRealtime() - openedAtMs < 400L) return@MainManageView
                            digits = ""
                            conflictChannel = null
                            suggestedFreeNumber = null
                            feedback = null
                            mode = ManageSheetMode.EDIT_NUMBER
                        },
                        onResetChannelNumber = {
                            onResetChannelNumber()
                            onDismiss()
                        },
                        onToggleMyList = onToggleMyList,
                        onOpenJumpPosition = {
                            digits = ""
                            feedback = null
                            mode = ManageSheetMode.JUMP_POSITION
                        },
                        onMoveDelta = onMoveDelta,
                        onMoveToPosition = onMoveToPosition,
                        onHideChannel = {
                            onHideChannel()
                            onDismiss()
                        },
                        alternateSources = alternateSources,
                        additionalM3uUrls = additionalM3uUrls,
                        onSelectSource = { variant ->
                            onSelectSource(variant)
                            onDismiss()
                        },
                        onDismiss = safeDismiss
                    )

                    ManageSheetMode.EDIT_NUMBER -> BuiltInKeypadView(
                        title = "Set Channel Number",
                        subtitle = "Current: #${channel.channelNumber} • Enter 1–9999",
                        digits = digits,
                        maxDigits = 4,
                        feedback = feedback,
                        conflictChannel = conflictChannel,
                        suggestedFreeNumber = suggestedFreeNumber,
                        onDigit = { d ->
                            if (digits.length < 4) {
                                digits += d.toString()
                                conflictChannel = null
                                suggestedFreeNumber = null
                                feedback = null
                            }
                        },
                        onBackspace = {
                            if (digits.isNotEmpty()) {
                                digits = digits.dropLast(1)
                                conflictChannel = null
                                suggestedFreeNumber = null
                                feedback = null
                            }
                        },
                        onClear = {
                            digits = ""
                            conflictChannel = null
                            suggestedFreeNumber = null
                            feedback = null
                        },
                        onConfirm = {
                            val target = digits.toIntOrNull()
                            if (target == null || target !in 1..9999) {
                                feedback = "Enter a number between 1 and 9999."
                                return@BuiltInKeypadView
                            }
                            if (target == channel.channelNumber) {
                                feedback = "Already set to #$target."
                                return@BuiltInKeypadView
                            }
                            val existing = allChannels.firstOrNull {
                                it.channelNumber == target && it.id != channel.id
                            }
                            if (existing != null) {
                                conflictChannel = existing
                                suggestedFreeNumber = findNearestFree(target + 1)
                                feedback = null
                            } else {
                                onSetChannelNumber(target)
                                onDismiss()
                            }
                        },
                        onSwapWithConflict = { other ->
                            onSwapChannelNumbers(other)
                            onDismiss()
                        },
                        onUseFreeNumber = { freeNum ->
                            onSetChannelNumber(freeNum)
                            onDismiss()
                        },
                        onBack = {
                            if (initialMode == ManageSheetMode.EDIT_NUMBER) onDismiss()
                            else mode = ManageSheetMode.MAIN
                        }
                    )

                    ManageSheetMode.JUMP_POSITION -> BuiltInKeypadView(
                        title = "Move to Position",
                        subtitle = "Current: $currentPosition of $totalCount • Enter 1–$totalCount",
                        digits = digits,
                        maxDigits = 4,
                        feedback = feedback,
                        conflictChannel = null,
                        suggestedFreeNumber = null,
                        onDigit = { d ->
                            if (digits.length < 4) {
                                digits += d.toString()
                                feedback = null
                            }
                        },
                        onBackspace = {
                            if (digits.isNotEmpty()) {
                                digits = digits.dropLast(1)
                                feedback = null
                            }
                        },
                        onClear = {
                            digits = ""
                            feedback = null
                        },
                        onConfirm = {
                            val target = digits.toIntOrNull()
                            if (target == null || target !in 1..totalCount) {
                                feedback = "Enter a position from 1 to $totalCount."
                                return@BuiltInKeypadView
                            }
                            onMoveToPosition(target)
                            onDismiss()
                        },
                        onSwapWithConflict = {},
                        onUseFreeNumber = {},
                        onBack = { mode = ManageSheetMode.MAIN }
                    )
                }
            }
        }
    }
}

@Composable
private fun MainManageView(
    channel: Channel,
    isCustomNumber: Boolean,
    isInMyList: Boolean,
    showOrderControls: Boolean,
    currentPosition: Int,
    totalCount: Int,
    onOpenEditNumber: () -> Unit,
    onResetChannelNumber: () -> Unit,
    onToggleMyList: () -> Unit,
    onOpenJumpPosition: () -> Unit,
    onMoveDelta: (Int) -> Unit,
    onMoveToPosition: (Int) -> Unit,
    onHideChannel: () -> Unit,
    alternateSources: List<Channel> = emptyList(),
    additionalM3uUrls: List<String> = emptyList(),
    onSelectSource: (Channel) -> Unit = {},
    onDismiss: () -> Unit
) {
    val isTv = LocalIsTv.current
    val primaryActionFocus = remember { FocusRequester() }
    LaunchedEffect(channel.id, isTv) {
        if (isTv) {
            withFrameNanos { }
            withFrameNanos { }
            runCatching { primaryActionFocus.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Refined Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ChannelLogoBox(channel = channel, size = 50.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channel.name,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(18.5f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ChannelNumberPill(number = channel.channelNumber, highlighted = true, compact = true)
                        Text(
                            text = "Pos $currentPosition / $totalCount",
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(12.5f),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(OmniColors.SurfaceElevated)
                    .tvFocusRing()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close",
                    tint = OmniColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Section 1: Channel Number (grouped card, zero inline text box)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "CHANNEL NUMBER",
                color = OmniColors.TextMuted,
                fontWeight = FontWeight.Bold,
                fontSize = scaledSp(11f),
                modifier = Modifier.padding(start = 4.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = OmniColors.Background,
                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "#${channel.channelNumber}",
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(24f)
                            )
                            Text(
                                text = if (isCustomNumber) "Custom number" else "Default JioTV+ number",
                                color = OmniColors.TextMuted,
                                fontSize = scaledSp(12f)
                            )
                        }
                        Button(
                            onClick = onOpenEditNumber,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .focusRequester(primaryActionFocus)
                                .tvFocusRing(borderColor = Color.White),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dialpad,
                                contentDescription = null,
                                tint = OmniColors.OnPrimaryGold,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Change #",
                                color = OmniColors.OnPrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(13.5f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    if (isCustomNumber) {
                        OutlinedButton(
                            onClick = onResetChannelNumber,
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusRing(shape = RoundedCornerShape(12.dp)),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                tint = OmniColors.TextSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Reset to Default Number",
                                color = OmniColors.TextSecondary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = scaledSp(13f)
                            )
                        }
                    }
                }
            }
        }

        // Section: Multi-Source Switcher (only shown when channel exists in 2+ sources like JioTV Go / IPTV / CNCVerse)
        if (alternateSources.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "SOURCES (${alternateSources.size} AVAILABLE)",
                    color = OmniColors.SecondaryCyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(11f),
                    modifier = Modifier.padding(start = 4.dp)
                )
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OmniColors.Background,
                    border = BorderStroke(1.dp, OmniColors.SecondaryCyan.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        alternateSources.forEach { variant ->
                            val isCurrent = variant.id == channel.id
                            val sourceLabel = com.omnijtv.app.ui.viewmodel.ChannelIndexEngine
                                .resolveSourceLabel(variant, additionalM3uUrls)
                            val streamHint = when {
                                variant.drmLicenseUrl.isNotBlank() || variant.streamUrl.contains("/live/mpd/", true) -> "DASH DRM"
                                variant.streamUrl.contains(".m3u8", true) -> "HLS"
                                else -> "Live"
                            }
                            OutlinedButton(
                                onClick = { onSelectSource(variant) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusRing(shape = RoundedCornerShape(12.dp)),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    if (isCurrent) 1.5.dp else 1.dp,
                                    if (isCurrent) OmniColors.PrimaryGold else OmniColors.BorderSubtle
                                )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isCurrent) "✓ $sourceLabel • ${variant.name}" else "$sourceLabel • ${variant.name}",
                                        color = if (isCurrent) OmniColors.PrimaryGold else OmniColors.TextPrimary,
                                        fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        fontSize = scaledSp(12.5f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${variant.qualityBadge ?: streamHint}",
                                        color = OmniColors.TextMuted,
                                        fontSize = scaledSp(11f),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section: My List custom cross-language category
        OutlinedButton(
            onClick = onToggleMyList,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .tvFocusRing(shape = RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                1.5.dp,
                if (isInMyList) OmniColors.PrimaryGold else OmniColors.BorderSubtle
            )
        ) {
            Icon(
                imageVector = if (isInMyList) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                contentDescription = null,
                tint = if (isInMyList) OmniColors.PrimaryGold else OmniColors.TextPrimary,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isInMyList) "Saved in My List" else "Add to My List",
                color = if (isInMyList) OmniColors.PrimaryGold else OmniColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = scaledSp(13.5f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Section 2: List Position (balanced symmetrical buttons + keypad jump)
        if (showOrderControls) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "LIST ORDER",
                color = OmniColors.TextMuted,
                fontWeight = FontWeight.Bold,
                fontSize = scaledSp(11f),
                modifier = Modifier.padding(start = 4.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = OmniColors.Background,
                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactMoveButton(
                            label = "Up",
                            icon = Icons.Rounded.ArrowUpward,
                            enabled = currentPosition > 1,
                            onClick = { onMoveDelta(-1) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactMoveButton(
                            label = "Down",
                            icon = Icons.Rounded.ArrowDownward,
                            enabled = currentPosition < totalCount,
                            onClick = { onMoveDelta(1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactMoveButton(
                            label = "Top",
                            icon = Icons.Rounded.VerticalAlignTop,
                            enabled = currentPosition > 1,
                            onClick = { onMoveToPosition(1) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactMoveButton(
                            label = "Bottom",
                            icon = Icons.Rounded.VerticalAlignBottom,
                            enabled = currentPosition < totalCount,
                            onClick = { onMoveToPosition(totalCount) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenJumpPosition,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .tvFocusRing(shape = RoundedCornerShape(12.dp)),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, OmniColors.PrimaryGold.copy(alpha = 0.55f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dialpad,
                            contentDescription = null,
                            tint = OmniColors.PrimaryGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "Jump to Position #",
                            color = OmniColors.PrimaryGold,
                            fontWeight = FontWeight.Bold,
                            fontSize = scaledSp(13.5f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
        }

        // Section 3: Refined Destructive Action (tinted, not harsh neon slab)
        if (showOrderControls) {
        Surface(
            onClick = onHideChannel,
            shape = RoundedCornerShape(16.dp),
            color = OmniColors.DangerRed.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, OmniColors.DangerRed.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .tvFocusRing(shape = RoundedCornerShape(16.dp), borderColor = OmniColors.DangerRed)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = OmniColors.DangerRed,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Remove from Channel List",
                    color = OmniColors.DangerRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(14.5f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        }

        Text(
            text = "Saved permanently across updates. Restore removed channels or reset numbers in Settings → Manage Channels.",
            color = OmniColors.TextMuted,
            fontSize = scaledSp(11.5f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CompactMoveButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fg = if (enabled) OmniColors.TextPrimary else OmniColors.TextMuted.copy(alpha = 0.5f)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(44.dp)
            .tvFocusRing(shape = RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (enabled) OmniColors.BorderSubtle else OmniColors.BorderSubtle.copy(alpha = 0.35f)
        )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) OmniColors.PrimaryGold else fg,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = fg,
            fontWeight = FontWeight.Bold,
            fontSize = scaledSp(13.5f),
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * TV-safe built-in numeric keypad so Android TV users NEVER get trapped in the system keyboard.
 * Supports D-pad navigation, touch, duplicate warnings, Swap, and Free # selection.
 */
@Composable
private fun BuiltInKeypadView(
    title: String,
    subtitle: String,
    digits: String,
    maxDigits: Int,
    feedback: String?,
    conflictChannel: Channel?,
    suggestedFreeNumber: Int?,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit,
    onSwapWithConflict: (Channel) -> Unit,
    onUseFreeNumber: (Int) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(OmniColors.SurfaceElevated)
                    .tvFocusRing()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = OmniColors.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = OmniColors.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = scaledSp(18f)
                )
                Text(
                    text = subtitle,
                    color = OmniColors.TextMuted,
                    fontSize = scaledSp(12f)
                )
            }
        }

        // Large crisp digit readout
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = OmniColors.Background,
            border = BorderStroke(
                1.5.dp,
                if (conflictChannel != null) OmniColors.DangerRed else OmniColors.PrimaryGold.copy(alpha = 0.7f)
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (digits.isEmpty()) "—" else digits,
                    color = if (digits.isEmpty()) OmniColors.TextMuted else OmniColors.PrimaryGold,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = scaledSp(32f),
                    letterSpacing = scaledSp(4f)
                )
            }
        }

        if (feedback != null) {
            Text(
                text = feedback,
                color = OmniColors.DangerRed,
                fontWeight = FontWeight.SemiBold,
                fontSize = scaledSp(12.5f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Duplicate warning with Swap / Free # options
        if (conflictChannel != null && suggestedFreeNumber != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = OmniColors.PrimaryGold.copy(alpha = 0.14f),
                border = BorderStroke(1.5.dp, OmniColors.PrimaryGold)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "#${conflictChannel.channelNumber} is already used by ${conflictChannel.name}.",
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(13f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSwapWithConflict(conflictChannel) },
                            modifier = Modifier
                                .weight(1f)
                                .tvFocusRing(borderColor = Color.White),
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                tint = OmniColors.OnPrimaryGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Swap",
                                color = OmniColors.OnPrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        OutlinedButton(
                            onClick = { onUseFreeNumber(suggestedFreeNumber) },
                            modifier = Modifier
                                .weight(1f)
                                .tvFocusRing(),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.5.dp, OmniColors.PrimaryGold)
                        ) {
                            Text(
                                text = "Free #$suggestedFreeNumber",
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Symmetrical 3x4 built-in keypad (D-pad & touch friendly)
        val rows = listOf(
            listOf(1, 2, 3),
            listOf(4, 5, 6),
            listOf(7, 8, 9)
        )
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { digit ->
                    KeypadKey(
                        label = digit.toString(),
                        enabled = digits.length < maxDigits,
                        onClick = { onDigit(digit) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onClear,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .tvFocusRing(shape = RoundedCornerShape(14.dp)),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
            ) {
                Text(
                    text = "Clear",
                    color = OmniColors.TextSecondary,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(13.5f),
                    maxLines = 1,
                    softWrap = false
                )
            }
            KeypadKey(
                label = "0",
                enabled = digits.length < maxDigits,
                onClick = { onDigit(0) },
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onBackspace,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .tvFocusRing(shape = RoundedCornerShape(14.dp)),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = "Backspace",
                    tint = OmniColors.TextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(Modifier.height(2.dp))
        Button(
            onClick = onConfirm,
            enabled = digits.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .tvFocusRing(borderColor = Color.White),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = OmniColors.PrimaryGold,
                contentColor = OmniColors.OnPrimaryGold,
                disabledContainerColor = OmniColors.SurfaceElevated,
                disabledContentColor = OmniColors.TextMuted
            )
        ) {
            Text(
                text = "Confirm",
                color = if (digits.isNotEmpty()) OmniColors.OnPrimaryGold else OmniColors.TextMuted,
                fontWeight = FontWeight.ExtraBold,
                fontSize = scaledSp(15.5f)
            )
        }
    }
}

@Composable
private fun KeypadKey(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FocusableCard(
        onClick = { if (enabled) onClick() },
        cornerRadius = 14.dp,
        containerColor = OmniColors.SurfaceElevated,
        modifier = modifier.height(50.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (enabled) OmniColors.TextPrimary else OmniColors.TextMuted,
                fontWeight = FontWeight.ExtraBold,
                fontSize = scaledSp(20f)
            )
        }
    }
}
