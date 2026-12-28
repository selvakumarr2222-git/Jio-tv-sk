package com.omnijtv.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelSourceType
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.core.model.EpgProgram
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.ChannelNumberPill
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.QualityBadgePill
import com.omnijtv.app.ui.components.tvFocusRing
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledDp
import com.omnijtv.app.ui.theme.scaledSp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Dedicated TV Program Guide (EPG) page showing:
 * - Now Playing + progress bar
 * - Horizontal upcoming lineup strip (next shows of the day at a glance)
 * - "Full Day" button opening a complete chronological Today / Tomorrow schedule dialog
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
    onRequestChannelEpg: (Channel, Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var fullScheduleChannelId by remember { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val selectedFullScheduleItem = remember(fullScheduleChannelId, channels) {
        fullScheduleChannelId?.let { id -> channels.firstOrNull { it.channel.id == id } }
    }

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
                    isEpgSyncing -> "Refreshing full-day program guide..."
                    preferences.channelSourceType != ChannelSourceType.JIOTV_GO ->
                        "Showing demo schedule • Sign in with Jio for live TV guide"
                    !epgStatusMessage.isNullOrBlank() -> epgStatusMessage
                    else -> "Tap a channel to watch, or Full Day for the whole schedule"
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
                modifier = Modifier.tvFocusRing(borderColor = Color.White),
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(channels, key = { it.channel.id }) { item ->
                    val channel = item.channel
                    val isActive = channel.id == activeChannelId
                    val upcomingList = remember(item.dayPrograms, nowMs) {
                        item.dayPrograms
                            .filter { it.startTimeMs > nowMs }
                            .take(6)
                    }

                    // Automatically fetch full-day live EPG for visible channels after scroll settles
                    LaunchedEffect(channel.id, item.dayPrograms.size) {
                        if (item.dayPrograms.size <= 1 &&
                            preferences.channelSourceType == ChannelSourceType.JIOTV_GO
                        ) {
                            delay(180)
                            onRequestChannelEpg(channel, 0)
                        }
                    }

                    FocusableCard(
                        onClick = { onSelectChannel(channel) },
                        isSelected = isActive,
                        cornerRadius = 18.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ChannelLogoBox(
                                        channel = channel,
                                        size = scaledDp(if (isTv) 58f else 50f)
                                    )
                                    ChannelNumberPill(
                                        number = channel.channelNumber,
                                        highlighted = isActive
                                    )
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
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
                                        Spacer(Modifier.width(6.dp))
                                        OutlinedButton(
                                            onClick = {
                                                fullScheduleChannelId = channel.id
                                                if (preferences.channelSourceType == ChannelSourceType.JIOTV_GO) {
                                                    onRequestChannelEpg(channel, 0)
                                                }
                                            },
                                            shape = RoundedCornerShape(50),
                                            border = BorderStroke(1.dp, OmniColors.PrimaryGold.copy(alpha = 0.7f)),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            modifier = Modifier
                                                .height(32.dp)
                                                .tvFocusRing()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Schedule,
                                                contentDescription = "Full day schedule",
                                                tint = OmniColors.PrimaryGold,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = if (item.dayPrograms.isNotEmpty()) {
                                                    "Full Day (${item.dayPrograms.size})"
                                                } else {
                                                    "Full Day"
                                                },
                                                color = OmniColors.PrimaryGold,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = scaledSp(11.5f),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    val current = item.currentProgram
                                    if (current != null) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = OmniColors.Background.copy(alpha = 0.75f),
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
                                                        text = "NOW PLAYING",
                                                        color = OmniColors.PrimaryGold,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = scaledSp(10f)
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
                                    } else {
                                        Text(
                                            text = if (preferences.channelSourceType == ChannelSourceType.JIOTV_GO) {
                                                "Full-day schedule loading from JioTV Go..."
                                            } else {
                                                "No schedule available for this channel"
                                            },
                                            color = OmniColors.TextMuted,
                                            fontSize = scaledSp(13f)
                                        )
                                    }
                                }
                            }

                            // Horizontal upcoming timeline strip showing next several shows of the day
                            if (upcomingList.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(start = 2.dp, end = 2.dp)
                                ) {
                                    items(upcomingList, key = { it.id }) { prog ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = OmniColors.Background.copy(alpha = 0.65f),
                                            border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .width(if (isTv) 185.dp else 150.dp)
                                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = "${timeFormatter.format(Date(prog.startTimeMs))} – ${timeFormatter.format(Date(prog.endTimeMs))}",
                                                    color = OmniColors.PrimaryGold,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = scaledSp(10.5f),
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = prog.title,
                                                    color = OmniColors.TextPrimary,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = scaledSp(12.5f),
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
    }

    if (selectedFullScheduleItem != null) {
        FullDayGuideDialog(
            item = selectedFullScheduleItem,
            isJioTvSource = preferences.channelSourceType == ChannelSourceType.JIOTV_GO,
            onRequestDay = { dayOffset ->
                onRequestChannelEpg(selectedFullScheduleItem.channel, dayOffset)
            },
            onWatchLive = {
                fullScheduleChannelId = null
                onSelectChannel(selectedFullScheduleItem.channel)
            },
            onDismiss = { fullScheduleChannelId = null }
        )
    }
}

@Composable
private fun FullDayGuideDialog(
    item: ChannelWithEpg,
    isJioTvSource: Boolean,
    onRequestDay: (Int) -> Unit,
    onWatchLive: () -> Unit,
    onDismiss: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()) }
    var selectedDayOffset by remember { mutableIntStateOf(0) } // 0 = Today, 1 = Tomorrow
    val nowMs = System.currentTimeMillis()

    val (dayStartMs, dayEndMs) = remember(selectedDayOffset) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, selectedDayOffset)
        }
        val start = cal.timeInMillis
        val end = start + 24 * 60 * 60 * 1000L
        start to end
    }

    val filteredPrograms: List<EpgProgram> = remember(item.dayPrograms, dayStartMs, dayEndMs) {
        val inDay = item.dayPrograms.filter { it.endTimeMs > dayStartMs && it.startTimeMs < dayEndMs }
        inDay.ifEmpty { if (selectedDayOffset == 0) item.dayPrograms else emptyList() }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(selectedDayOffset, filteredPrograms.size) {
        if (selectedDayOffset == 0 && filteredPrograms.isNotEmpty()) {
            val liveIdx = filteredPrograms.indexOfFirst { it.isAiringAt(nowMs) }
            if (liveIdx > 0) {
                listState.scrollToItem((liveIdx - 1).coerceAtLeast(0))
            }
        } else {
            listState.scrollToItem(0)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler { onDismiss() }
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .padding(vertical = 20.dp),
            shape = RoundedCornerShape(24.dp),
            color = OmniColors.Surface,
            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
            shadowElevation = 20.dp
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ChannelLogoBox(channel = item.channel, size = 46.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.channel.name,
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(18.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "#${item.channel.channelNumber} • ${item.channel.language.displayName} • Full-Day Schedule",
                                color = OmniColors.TextMuted,
                                fontSize = scaledSp(12f),
                                maxLines = 1
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.tvFocusRing()
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = OmniColors.TextPrimary)
                    }
                }

                // Today / Tomorrow Switcher + Watch Live
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Today", 1 to "Tomorrow").forEach { (offset, label) ->
                            val selected = selectedDayOffset == offset
                            Button(
                                onClick = {
                                    selectedDayOffset = offset
                                    if (isJioTvSource) onRequestDay(offset)
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) OmniColors.PrimaryGold else OmniColors.SurfaceElevated,
                                    contentColor = if (selected) OmniColors.OnPrimaryGold else OmniColors.TextPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .height(38.dp)
                                    .tvFocusRing(borderColor = if (selected) Color.White else OmniColors.PrimaryGold)
                            ) {
                                Text(label, fontWeight = FontWeight.Bold, fontSize = scaledSp(13f))
                            }
                        }
                    }
                    Button(
                        onClick = onWatchLive,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OmniColors.PrimaryGold,
                            contentColor = OmniColors.OnPrimaryGold
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .tvFocusRing(borderColor = Color.White)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Watch Live", fontWeight = FontWeight.ExtraBold, fontSize = scaledSp(13f))
                    }
                }

                if (filteredPrograms.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isJioTvSource) {
                                "Loading ${if (selectedDayOffset == 0) "today's" else "tomorrow's"} program list..."
                            } else {
                                "No full-day schedule available for this demo channel."
                            },
                            color = OmniColors.TextSecondary,
                            fontSize = scaledSp(14.5f)
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredPrograms, key = { it.id }) { prog ->
                            val isLive = prog.isAiringAt(nowMs)
                            val isPast = prog.endTimeMs <= nowMs
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isLive) {
                                    OmniColors.PrimaryGold.copy(alpha = 0.14f)
                                } else {
                                    OmniColors.Background.copy(alpha = if (isPast) 0.45f else 0.85f)
                                },
                                border = BorderStroke(
                                    if (isLive) 1.5.dp else 1.dp,
                                    if (isLive) OmniColors.PrimaryGold else OmniColors.BorderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusRing(shape = RoundedCornerShape(14.dp), focusedScale = 1.015f)
                                    .focusable()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${timeFormatter.format(Date(prog.startTimeMs))} – ${timeFormatter.format(Date(prog.endTimeMs))}",
                                            color = if (isLive) OmniColors.PrimaryGold else OmniColors.TextSecondary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = scaledSp(12f),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        if (isLive) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = OmniColors.PrimaryGold
                                            ) {
                                                Text(
                                                    text = "LIVE NOW",
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    color = OmniColors.OnPrimaryGold,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = scaledSp(10f)
                                                )
                                            }
                                        } else if (prog.category.isNotBlank()) {
                                            Text(
                                                text = prog.category,
                                                color = OmniColors.TextMuted,
                                                fontSize = scaledSp(11f),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Text(
                                        text = prog.title,
                                        color = if (isPast) OmniColors.TextMuted else OmniColors.TextPrimary,
                                        fontWeight = if (isLive) FontWeight.ExtraBold else FontWeight.Bold,
                                        fontSize = scaledSp(15f)
                                    )
                                    if (prog.description.isNotBlank()) {
                                        Text(
                                            text = prog.description,
                                            color = OmniColors.TextMuted,
                                            fontSize = scaledSp(12.5f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isLive) {
                                        LinearProgressIndicator(
                                            progress = { prog.progressFraction(nowMs) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp)),
                                            color = OmniColors.PrimaryGold,
                                            trackColor = OmniColors.BorderSubtle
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
