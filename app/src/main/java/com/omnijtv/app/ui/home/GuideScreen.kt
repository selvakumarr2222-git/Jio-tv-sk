package com.omnijtv.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelSourceType
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.ChannelNumberPill
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.QualityBadgePill
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledDp
import com.omnijtv.app.ui.theme.scaledSp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dedicated TV Program Guide (EPG) page showing live "Now Playing" + progress bar
 * and "Up Next" for every channel. Automatically fetches per-channel JSON EPG on scroll
 * if the bulk XMLTV guide is still building.
 */
@Composable
fun GuideScreen(
    channels: List<ChannelWithEpg>,
    activeChannelId: String?,
    preferences: UserPreferences,
    isEpgSyncing: Boolean,
    epgStatusMessage: String?,
    onSelectChannel: (Channel) -> Unit,
    onRefreshEpg: () -> Unit,
    onRequestChannelEpg: (Channel) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OmniColors.Background)
    ) {
        // Guide header strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isTv) 28.dp else 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "TV Guide • ${preferences.appLanguage.displayName}",
                    color = OmniColors.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = scaledSp(19f)
                )
                val subtitle = when {
                    isEpgSyncing -> "Refreshing live program guide..."
                    preferences.channelSourceType != ChannelSourceType.JIOTV_GO ->
                        "Showing demo schedule • Sign in with Jio for live TV guide"
                    !epgStatusMessage.isNullOrBlank() -> epgStatusMessage
                    else -> "Now Playing & Up Next • Tap any channel to watch"
                }
                Text(
                    text = subtitle,
                    color = OmniColors.TextMuted,
                    fontSize = scaledSp(12f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = onRefreshEpg,
                enabled = !isEpgSyncing,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OmniColors.PrimaryGold,
                    contentColor = OmniColors.OnPrimaryGold
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                if (isEpgSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = OmniColors.OnPrimaryGold,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Guide",
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Refresh",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = scaledSp(13f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (channels.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No channels in the current language filter.",
                    color = OmniColors.TextSecondary,
                    fontSize = scaledSp(16f),
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = if (isTv) 28.dp else 12.dp,
                    end = if (isTv) 28.dp else 12.dp,
                    top = 4.dp,
                    bottom = 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(channels, key = { it.channel.id }) { item ->
                    val channel = item.channel
                    val isActive = channel.id == activeChannelId
                    val nowMs = System.currentTimeMillis()

                    // Automatically fetch live EPG for visible channels missing schedule
                    LaunchedEffect(channel.id, item.currentProgram == null) {
                        if (item.currentProgram == null &&
                            preferences.channelSourceType == ChannelSourceType.JIOTV_GO
                        ) {
                            onRequestChannelEpg(channel)
                        }
                    }

                    FocusableCard(
                        onClick = { onSelectChannel(channel) },
                        isSelected = isActive,
                        cornerRadius = 18.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ChannelLogoBox(
                                    channel = channel,
                                    size = scaledDp(if (isTv) 60f else 52f)
                                )
                                ChannelNumberPill(
                                    number = channel.channelNumber,
                                    highlighted = isActive
                                )
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = channel.name,
                                        color = OmniColors.TextPrimary,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = scaledSp(16.5f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    channel.qualityBadge?.let { QualityBadgePill(it) }
                                }

                                val current = item.currentProgram
                                val next = item.nextProgram
                                if (current != null) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = OmniColors.Background.copy(alpha = 0.7f),
                                        border = BorderStroke(1.dp, OmniColors.BorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "NOW",
                                                    color = OmniColors.PrimaryGold,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = scaledSp(10.5f)
                                                )
                                                Text(
                                                    text = "${timeFormatter.format(Date(current.startTimeMs))} – ${timeFormatter.format(Date(current.endTimeMs))}",
                                                    color = OmniColors.TextMuted,
                                                    fontSize = scaledSp(11.5f),
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                            Text(
                                                text = current.title,
                                                color = OmniColors.TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = scaledSp(14.5f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isTv && current.description.isNotBlank()) {
                                                Text(
                                                    text = current.description,
                                                    color = OmniColors.TextMuted,
                                                    fontSize = scaledSp(12f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            LinearProgressIndicator(
                                                progress = { current.progressFraction(nowMs) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp)),
                                                color = OmniColors.PrimaryGold,
                                                trackColor = OmniColors.BorderSubtle
                                            )
                                        }
                                    }
                                    if (next != null) {
                                        Text(
                                            text = "Up Next • ${timeFormatter.format(Date(next.startTimeMs))}  ${next.title}",
                                            color = OmniColors.TextSecondary,
                                            fontSize = scaledSp(12.5f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Text(
                                        text = if (preferences.channelSourceType == ChannelSourceType.JIOTV_GO) {
                                            "Schedule loading from JioTV Go..."
                                        } else {
                                            "No schedule available for this channel"
                                        },
                                        color = OmniColors.TextMuted,
                                        fontSize = scaledSp(13f)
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
