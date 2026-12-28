package com.omnijtv.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp
import com.omnijtv.app.ui.viewmodel.DialerUiState

/**
 * Top-right numeric OSD shown when typing 0-9 on a TV remote (or hardware keyboard)
 * while browsing or watching fullscreen. Searches ALL languages globally.
 */
@Composable
fun TvNumberDialerOsd(
    state: DialerUiState,
    activeLanguageFilter: AppLanguage,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.isTvOsdVisible && (state.digits.isNotEmpty() || state.notFoundMessage != null),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .padding(24.dp)
                .widthIn(min = 280.dp, max = 380.dp),
            shape = RoundedCornerShape(20.dp),
            color = OmniColors.Background.copy(alpha = 0.95f),
            border = BorderStroke(3.dp, OmniColors.PrimaryGold),
            shadowElevation = 14.dp
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CH #",
                        color = OmniColors.SecondaryCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(15f)
                    )
                    Text(
                        text = state.digits.ifEmpty { "---" },
                        color = OmniColors.PrimaryGold,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(36f)
                    )
                }

                Spacer(Modifier.height(10.dp))

                val matched = state.matchedChannel
                if (matched != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ChannelLogoBox(channel = matched, size = 54.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = matched.name,
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(17f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = OmniColors.SurfaceElevated
                                ) {
                                    Text(
                                        text = matched.language.displayName,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        color = OmniColors.SecondaryCyan,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = scaledSp(12f)
                                    )
                                }
                                matched.qualityBadge?.let { QualityBadgePill(it) }
                            }
                        }
                    }
                    if (activeLanguageFilter != AppLanguage.ALL && matched.language != activeLanguageFilter) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Cross-language match (Filter: ${activeLanguageFilter.displayName})",
                            color = OmniColors.PrimaryGold,
                            fontSize = scaledSp(12f),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Press OK to tune now • Auto-tuning in 1.5s",
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(12f)
                    )
                } else if (state.notFoundMessage != null) {
                    Text(
                        text = state.notFoundMessage,
                        color = OmniColors.DangerRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = scaledSp(16f)
                    )
                } else {
                    Text(
                        text = "Searching all languages...",
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(14f)
                    )
                }
            }
        }
    }
}

/**
 * Elderly-friendly Phone/Tablet numeric dialpad modal for global cross-language dialing.
 */
@Composable
fun TouchNumberDialpadDialog(
    state: DialerUiState,
    activeLanguageFilter: AppLanguage,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onDismiss: () -> Unit
) {
    if (!state.isTouchDialpadOpen) return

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
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .padding(16.dp)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .clickable(enabled = false, onClick = {}),
                shape = RoundedCornerShape(28.dp),
                color = OmniColors.Surface.copy(alpha = 0.98f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                shadowElevation = 20.dp
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Dial Channel Number",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(20f),
                                color = OmniColors.TextPrimary
                            )
                            Text(
                                text = "Searches ALL languages (${activeLanguageFilter.displayName} filter ignored)",
                                fontSize = scaledSp(12f),
                                color = OmniColors.SecondaryCyan
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close dialpad",
                                tint = OmniColors.TextPrimary
                            )
                        }
                    }

                    // Digital number display + live exact match
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = OmniColors.Background,
                        border = BorderStroke(1.5.dp, OmniColors.BorderSubtle)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = state.digits.ifEmpty { "Enter Number" },
                                color = if (state.digits.isEmpty()) OmniColors.TextMuted else OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(if (state.digits.isEmpty()) 22f else 38f),
                                textAlign = TextAlign.Center
                            )
                            val matched = state.matchedChannel
                            if (matched != null) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectChannel(matched) }
                                ) {
                                    ChannelLogoBox(channel = matched, size = 48.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = matched.name,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = scaledSp(16f),
                                            color = OmniColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${matched.language.displayName} • ${matched.category.label}",
                                            fontSize = scaledSp(13f),
                                            color = OmniColors.SecondaryCyan
                                        )
                                    }
                                    matched.qualityBadge?.let { QualityBadgePill(it) }
                                }
                            } else if (state.notFoundMessage != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = state.notFoundMessage,
                                    color = OmniColors.DangerRed,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(14f)
                                )
                            }
                        }
                    }

                    // Prefix suggestions if user typed partial digits
                    if (state.matchedChannel == null && state.prefixMatches.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.prefixMatches, key = { it.id }) { suggestion ->
                                OutlinedButton(
                                    onClick = { onSelectChannel(suggestion) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(12.dp)),
                                    border = BorderStroke(1.dp, OmniColors.SecondaryCyan),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "${suggestion.channelNumber} • ${suggestion.name}",
                                        color = OmniColors.TextPrimary,
                                        fontSize = scaledSp(13f),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    // Large elderly-friendly numeric keypad
                    val rows = listOf(
                        listOf(1, 2, 3),
                        listOf(4, 5, 6),
                        listOf(7, 8, 9)
                    )
                    rows.forEach { rowDigits ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowDigits.forEach { digit ->
                                DialpadKeyButton(
                                    label = digit.toString(),
                                    onClick = { onDigit(digit) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onClear,
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .tvFocusRing(shape = RoundedCornerShape(14.dp)),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.5.dp, OmniColors.BorderSubtle)
                        ) {
                            Text(
                                text = "CLR",
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(16f),
                                color = OmniColors.TextSecondary
                            )
                        }
                        DialpadKeyButton(
                            label = "0",
                            onClick = { onDigit(0) },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onBackspace,
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .tvFocusRing(shape = RoundedCornerShape(14.dp)),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.5.dp, OmniColors.BorderSubtle)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                contentDescription = "Backspace",
                                tint = OmniColors.TextPrimary
                            )
                        }
                    }

                    Button(
                        onClick = onConfirm,
                        enabled = state.digits.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .tvFocusRing(borderColor = Color.White),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OmniColors.PrimaryGold,
                            contentColor = OmniColors.OnPrimaryGold
                        )
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.matchedChannel != null) {
                                "WATCH #${state.matchedChannel.channelNumber}"
                            } else {
                                "TUNE CHANNEL"
                            },
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = scaledSp(17f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DialpadKeyButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .height(60.dp)
            .tvFocusRing(shape = RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = OmniColors.SurfaceElevated,
            contentColor = OmniColors.TextPrimary
        )
    ) {
        Text(
            text = label,
            fontSize = scaledSp(24f),
            fontWeight = FontWeight.ExtraBold
        )
    }
}
