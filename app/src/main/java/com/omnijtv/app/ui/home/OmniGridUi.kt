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
    val columns = when {
        isTv -> 4
        isTablet -> 4
        else -> 2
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
            start = if (isTv) 28.dp else 12.dp,
            end = if (isTv) 28.dp else 12.dp,
            top = 8.dp,
            bottom = 24.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(channels, key = { it.channel.id }) { item ->
            val channel = item.channel
            FocusableCard(
                onClick = { onChannelClick(channel) },
                isSelected = channel.id == activeChannelId,
                cornerRadius = 20.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelNumberPill(
                            number = channel.channelNumber,
                            highlighted = channel.id == activeChannelId
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onToggleFavorite(channel) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = "Favorite",
                                    tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = { onManageChannel(channel) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Reorder or remove channel",
                                    tint = OmniColors.TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    ChannelLogoBox(
                        channel = channel,
                        size = scaledDp(if (isTv) 80f else 68f)
                    )
                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = channel.name,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(15.5f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(3.dp))
                    channel.qualityBadge?.let {
                        QualityBadgePill(it)
                        Spacer(Modifier.height(4.dp))
                    }

                    if (showEpg && item.currentProgram != null) {
                        Text(
                            text = item.currentProgram.title,
                            color = OmniColors.SecondaryCyan,
                            fontSize = scaledSp(12f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        val meta = if (channel.availableAudioLanguages.size > 1) {
                            "${channel.category.label} • Multi-Audio"
                        } else {
                            "${channel.language.displayName} • ${channel.category.label}"
                        }
                        Text(
                            text = meta,
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(11.5f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
