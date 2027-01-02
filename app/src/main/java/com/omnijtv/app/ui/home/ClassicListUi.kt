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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelWithEpg
import com.omnijtv.app.ui.components.ChannelLogoBox
import com.omnijtv.app.ui.components.EpgProgramSummary
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.QualityBadgePill
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledDp
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Modern Fenyx JTV-inspired vertical channel list.
 * Stacks logo + channel number in a compact left column so channel and EPG program titles
 * get maximum readable width with zero cramped truncation.
 */
@Composable
fun ClassicListUi(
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
    onRequestChannelEpg: (Channel) -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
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
                kotlinx.coroutines.delay(90L)
            }
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
            if (!visible) {
                listState.scrollToItem(index = targetIdx, scrollOffset = -80)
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

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = if (isTv) 28.dp else 12.dp,
            end = if (isTv) 28.dp else 12.dp,
            top = 8.dp,
            bottom = 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(
            items = channels,
            key = { it.channel.id },
            contentType = { "classic_channel_row" }
        ) { item ->
            val channel = item.channel
            val isActive = channel.id == activeChannelId
            val isTarget = channel.id == focusTargetId
            LaunchedEffect(channel.id, showEpg, item.currentProgram == null) {
                if (showEpg && item.currentProgram == null) {
                    delay(180)
                    onRequestChannelEpg(channel)
                }
            }
            FocusableCard(
                onClick = { onChannelClick(channel) },
                onLongClick = { onManageChannel(channel) },
                onFocused = { onFocusedChannel(channel) },
                isSelected = isActive,
                cornerRadius = 18.dp,
                modifier = if (isTarget) Modifier.focusRequester(targetFocusRequester) else Modifier
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    // Left unified Logo + Channel Number column (saves ~70dp of width for titles!)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ChannelLogoBox(
                            channel = channel,
                            size = scaledDp(56f)
                        )
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = if (isActive) OmniColors.PrimaryGold else OmniColors.Background,
                            border = BorderStroke(
                                1.dp,
                                if (isActive) OmniColors.PrimaryGold else Color.White.copy(alpha = 0.16f)
                            )
                        ) {
                            Text(
                                text = channel.channelNumber.toString(),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                color = if (isActive) OmniColors.OnPrimaryGold else OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(12f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    // Spacious Title + Metadata + Full-Width EPG Column
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = channel.name,
                                    color = OmniColors.TextPrimary,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(17f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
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
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            color = OmniColors.SecondaryCyan,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(10f),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { onToggleFavorite(channel) },
                                modifier = Modifier
                                    .size(34.dp)
                                    .focusProperties { canFocus = !isTv }
                            ) {
                                Icon(
                                    imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = if (channel.isFavorite) "Remove favorite" else "Add favorite",
                                    tint = if (channel.isFavorite) OmniColors.PrimaryGold else OmniColors.TextMuted,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            if (!isTv) {
                                IconButton(
                                    onClick = { onManageChannel(channel) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Reorder or remove channel",
                                        tint = OmniColors.TextMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        val metaText = if (channel.availableAudioLanguages.size > 1) {
                            "${channel.category.label} • Multi-Audio"
                        } else {
                            "${channel.language.displayName} • ${channel.category.label}"
                        }
                        Text(
                            text = metaText,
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
                }
            }
        }
    }
}
