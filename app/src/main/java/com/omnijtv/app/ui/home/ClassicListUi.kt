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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.ChannelNumberPill
import com.omnijtv.app.ui.components.EpgProgramSummary
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.QualityBadgePill
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledDp
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Fenyx JTV-inspired lightweight vertical channel list with large logos,
 * big readable channel numbers, Current/Next EPG programs, and quick favorites toggle.
 */
@Composable
fun ClassicListUi(
    channels: List<ChannelWithEpg>,
    activeChannelId: String?,
    showEpg: Boolean,
    onChannelClick: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = if (isTv) 28.dp else 12.dp,
            end = if (isTv) 28.dp else 12.dp,
            top = 8.dp,
            bottom = 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(channels, key = { it.channel.id }) { item ->
            val channel = item.channel
            FocusableCard(
                onClick = { onChannelClick(channel) },
                isSelected = channel.id == activeChannelId,
                cornerRadius = 16.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChannelNumberPill(
                        number = channel.channelNumber,
                        highlighted = channel.id == activeChannelId
                    )
                    Spacer(Modifier.width(12.dp))
                    ChannelLogoBox(
                        channel = channel,
                        size = scaledDp(62f)
                    )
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
                                fontSize = scaledSp(18f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            channel.qualityBadge?.let { QualityBadgePill(it) }
                        }

                        Text(
                            text = "${channel.language.displayName} • ${channel.category.label}" +
                                if (channel.isFreeToAir) " • Free-to-Air" else "",
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(12f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (showEpg && (item.currentProgram != null || item.nextProgram != null)) {
                            Spacer(Modifier.height(6.dp))
                            EpgProgramSummary(
                                current = item.currentProgram,
                                next = item.nextProgram
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { onToggleFavorite(channel) }) {
                        Icon(
                            imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = if (channel.isFavorite) "Remove favorite" else "Add favorite",
                            tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted
                        )
                    }
                }
            }
        }
    }
}
