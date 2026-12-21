package com.omnijtv.app.ui.home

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
 * Designed for effortless visual recognition by elderly viewers with bold focus borders.
 */
@Composable
fun OmniGridUi(
    channels: List<ChannelWithEpg>,
    activeChannelId: String?,
    showEpg: Boolean,
    onChannelClick: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onManageChannel: (Channel) -> Unit = {},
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

    // Keep the last played channel scrolled into view when returning from the player
    LaunchedEffect(activeChannelId, channels.size) {
        if (activeChannelId != null) {
            val targetIdx = channels.indexOfFirst { it.channel.id == activeChannelId }
            if (targetIdx >= 0) {
                val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
                if (!visible) {
                    gridState.scrollToItem(index = targetIdx, scrollOffset = -80)
                }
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
            top = 8.dp,
            bottom = 24.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(if (isCompactPhone) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCompactPhone) 8.dp else 12.dp)
    ) {
        items(channels, key = { it.channel.id }) { item ->
            val channel = item.channel
            FocusableCard(
                onClick = { onChannelClick(channel) },
                isSelected = channel.id == activeChannelId,
                cornerRadius = if (isCompactPhone) 16.dp else 20.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(scaledDp(if (isCompactPhone) 128f else 176f))
                        .padding(if (isCompactPhone) 8.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.height(if (isCompactPhone) 38.dp else 44.dp)
                        ) {
                            ChannelNumberPill(
                                number = channel.channelNumber,
                                highlighted = channel.id == activeChannelId,
                                compact = isCompactPhone
                            )
                            channel.qualityBadge?.let {
                                QualityBadgePill(it)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onToggleFavorite(channel) },
                                modifier = Modifier.size(if (isCompactPhone) 24.dp else 30.dp)
                            ) {
                                Icon(
                                    imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = "Favorite",
                                    tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted,
                                    modifier = Modifier.size(if (isCompactPhone) 15.dp else 19.dp)
                                )
                            }
                            IconButton(
                                onClick = { onManageChannel(channel) },
                                modifier = Modifier.size(if (isCompactPhone) 22.dp else 28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Reorder or remove channel",
                                    tint = OmniColors.TextMuted,
                                    modifier = Modifier.size(if (isCompactPhone) 15.dp else 18.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(if (isCompactPhone) 4.dp else 6.dp))
                    ChannelLogoBox(
                        channel = channel,
                        size = scaledDp(
                            when {
                                isTv -> 78f
                                isTablet -> 68f
                                else -> 48f
                            }
                        )
                    )
                    Spacer(Modifier.height(if (isCompactPhone) 6.dp else 10.dp))

                    Text(
                        text = channel.name,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(if (isCompactPhone) 12f else 15.5f),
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
