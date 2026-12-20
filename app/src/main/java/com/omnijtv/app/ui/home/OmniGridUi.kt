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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    val isTablet = LocalIsTablet.current
    val columns = when {
        isTv -> 4
        isTablet -> 4
        else -> 2
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = if (isTv) 28.dp else 12.dp,
            end = if (isTv) 28.dp else 12.dp,
            top = 8.dp,
            bottom = 96.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        .padding(14.dp),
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
                            channel.qualityBadge?.let { QualityBadgePill(it) }
                            IconButton(
                                onClick = { onToggleFavorite(channel) }
                            ) {
                                Icon(
                                    imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = "Favorite",
                                    tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    ChannelLogoBox(
                        channel = channel,
                        size = scaledDp(if (isTv) 84f else 74f)
                    )
                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = channel.name,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(17f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )

                    if (showEpg && item.currentProgram != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.currentProgram.title,
                            color = OmniColors.SecondaryCyan,
                            fontSize = scaledSp(13f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${channel.language.displayName} • ${channel.category.label}",
                            color = OmniColors.TextMuted,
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
