package com.omnijtv.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.ChannelNumberPill
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.QualityBadgePill
import com.omnijtv.app.ui.theme.LocalIsTablet
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledDp
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Simplified, large-tile grid layout inspired by JioTV Go's Omni UI.
 * Tuned for fluent Apple TV-like scrolling, clear TV focus restoration, and full program titles.
 */
@Composable
fun OmniGridUi(
    channels: List<ChannelWithEpg>,
    activeChannelId: String?,
    showEpg: Boolean,
    focusRestoreTrigger: Int = 0,
    focusTargetOverrideId: String? = null,
    onFocusRestoreConsumed: () -> Unit = {},
    onChannelClick: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onManageChannel: (Channel) -> Unit = {},
    onFocusedChannel: (Channel) -> Unit = {},
    gridState: LazyGridState = rememberLazyGridState(),
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    val isTablet = LocalIsTablet.current
    val isCompactPhone = !isTv && !isTablet
    val columns = when {
        isTv -> 4
        isTablet -> 4
        else -> 3
    }

    val focusTargetId = remember(focusTargetOverrideId, activeChannelId, channels) {
        when {
            focusTargetOverrideId != null && channels.any { it.channel.id == focusTargetOverrideId } ->
                focusTargetOverrideId
            activeChannelId != null && channels.any { it.channel.id == activeChannelId } ->
                activeChannelId
            else -> channels.firstOrNull()?.channel?.id
        }
    }
    val targetFocusRequester = remember { FocusRequester() }

    // Scroll to active/last-played (or post-delete neighbor) channel and hand TV D-pad focus straight to it
    LaunchedEffect(focusRestoreTrigger, focusTargetOverrideId, isTv, channels.isNotEmpty()) {
        if (focusTargetId == null) return@LaunchedEffect
        val targetIdx = channels.indexOfFirst { it.channel.id == focusTargetId }
        if (targetIdx >= 0) {
            if (focusTargetOverrideId != null) {
                // Give Compose & the closing management dialog a moment to release focus before targeting the neighbor
                kotlinx.coroutines.delay(90L)
            }
            val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
            if (!visible) {
                gridState.scrollToItem(index = targetIdx, scrollOffset = -80)
            }
            if (isTv) {
                withFrameNanos { }
                withFrameNanos { }
                runCatching { targetFocusRequester.requestFocus() }
            }
            if (focusTargetOverrideId != null) {
                onFocusRestoreConsumed()
            }
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = if (isTv) 28.dp else 10.dp,
            end = if (isTv) 28.dp else 10.dp,
            top = 10.dp,
            bottom = 28.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(if (isCompactPhone) 8.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCompactPhone) 8.dp else 14.dp)
    ) {
        items(
            items = channels,
            key = { it.channel.id },
            contentType = { "omni_channel_tile" }
        ) { item ->
            val channel = item.channel
            val isTarget = channel.id == focusTargetId
            val cardModifier = if (isTarget) {
                Modifier.focusRequester(targetFocusRequester)
            } else {
                Modifier
            }
            FocusableCard(
                onClick = { onChannelClick(channel) },
                onLongClick = { onManageChannel(channel) },
                onFocused = { onFocusedChannel(channel) },
                isSelected = channel.id == activeChannelId,
                cornerRadius = if (isCompactPhone) 16.dp else 20.dp,
                modifier = cardModifier
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(
                            scaledDp(
                                when {
                                    isTv -> 198f
                                    isTablet -> 188f
                                    else -> 136f
                                }
                            )
                        )
                        .padding(if (isCompactPhone) 8.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (isCompactPhone) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                horizontalAlignment = Alignment.Start,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                ChannelNumberPill(
                                    number = channel.channelNumber,
                                    highlighted = channel.id == activeChannelId,
                                    compact = true
                                )
                                channel.qualityBadge?.let { QualityBadgePill(it) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onToggleFavorite(channel) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "Favorite",
                                        tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onManageChannel(channel) },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Channel options",
                                        tint = OmniColors.TextMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        // On TV & Tablet put # and HD/4K inline horizontally to free generous vertical space for program name
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ChannelNumberPill(
                                    number = channel.channelNumber,
                                    highlighted = channel.id == activeChannelId,
                                    compact = true
                                )
                                channel.qualityBadge?.let { QualityBadgePill(it) }
                                if (item.alternateSources.size > 1) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = OmniColors.SecondaryCyan.copy(alpha = 0.18f),
                                        border = BorderStroke(1.dp, OmniColors.SecondaryCyan.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = "${item.alternateSources.size} src",
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            color = OmniColors.SecondaryCyan,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(9.5f),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // On TV, Green button toggles Favorite & Long-press OK opens options, so skip extra D-pad stops inside each tile!
                                IconButton(
                                    onClick = { onToggleFavorite(channel) },
                                    modifier = Modifier
                                        .size(28.dp)
                                        .focusProperties { canFocus = !isTv }
                                ) {
                                    Icon(
                                        imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "Favorite",
                                        tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (!isTv) {
                                    IconButton(
                                        onClick = { onManageChannel(channel) },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "Channel options",
                                            tint = OmniColors.TextMuted,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(if (isCompactPhone) 4.dp else 6.dp))
                    ChannelLogoBox(
                        channel = channel,
                        size = scaledDp(
                            when {
                                isTv -> 62f
                                isTablet -> 60f
                                else -> 46f
                            }
                        )
                    )
                    Spacer(Modifier.height(if (isCompactPhone) 6.dp else 8.dp))

                    Text(
                        text = channel.name,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(if (isCompactPhone) 12f else 15f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(if (isCompactPhone) 3.dp else 4.dp))

                    if (showEpg && item.currentProgram != null) {
                        Text(
                            text = item.currentProgram.title,
                            color = OmniColors.SecondaryCyan,
                            fontSize = scaledSp(if (isCompactPhone) 10f else 12f),
                            lineHeight = scaledSp(if (isCompactPhone) 12f else 15f),
                            maxLines = if (isCompactPhone) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        val meta = if (channel.availableAudioLanguages.size > 1) {
                            if (isCompactPhone) "Multi-Audio" else "${channel.category.label} • Multi-Audio"
                        } else {
                            if (isCompactPhone) channel.category.label else "${channel.language.displayName} • ${channel.category.label}"
                        }
                        Text(
                            text = meta,
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(if (isCompactPhone) 9.5f else 11.5f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
