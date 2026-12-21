package com.omnijtv.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelManageDialog(
    channel: Channel,
    allChannels: List<Channel> = emptyList(),
    isCustomNumber: Boolean = false,
    currentPosition: Int,
    totalCount: Int,
    onSetChannelNumber: (Int) -> Unit = {},
    onSwapChannelNumbers: (Channel) -> Unit = {},
    onResetChannelNumber: () -> Unit = {},
    onMoveDelta: (Int) -> Unit,
    onMoveToPosition: (Int) -> Unit,
    onHideChannel: () -> Unit,
    onInputFocusChange: (Boolean) -> Unit = {},
    onDismiss: () -> Unit
) {
    var positionInput by remember(channel.id, currentPosition) {
        mutableStateOf(currentPosition.toString())
    }
    var numberInput by remember(channel.id, channel.channelNumber) {
        mutableStateOf(channel.channelNumber.toString())
    }
    var conflictChannel by remember(channel.id) { mutableStateOf<Channel?>(null) }
    var suggestedFreeNumber by remember(channel.id) { mutableStateOf<Int?>(null) }
    var numberFeedback by remember(channel.id) { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { onInputFocusChange(false) }
    }

    val usedNumbers = remember(allChannels) {
        allChannels.map { it.channelNumber }.toSet()
    }

    fun findNearestFree(start: Int): Int {
        var candidate = start.coerceIn(1, 9999)
        while (candidate in usedNumbers && candidate < 9999) {
            candidate++
        }
        if (candidate in usedNumbers) {
            candidate = 1
            while (candidate in usedNumbers && candidate < 9999) {
                candidate++
            }
        }
        return candidate
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OmniColors.Surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ChannelLogoBox(channel = channel, size = 44.dp)
                Column {
                    Text(
                        text = channel.name,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(18f)
                    )
                    Text(
                        text = "#${channel.channelNumber} • Position $currentPosition of $totalCount",
                        color = OmniColors.TextMuted,
                        fontSize = scaledSp(12.5f)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Change Channel Number (with duplicate warning -> Swap or Free Number)
                Text(
                    text = "Change Channel Number",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(14f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = numberInput,
                        onValueChange = { raw ->
                            numberInput = raw.filter { ch -> ch.isDigit() }.take(4)
                            conflictChannel = null
                            suggestedFreeNumber = null
                            numberFeedback = null
                        },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { onInputFocusChange(it.isFocused) },
                        label = { Text("Channel # (1–9999)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OmniColors.PrimaryGold,
                            unfocusedBorderColor = OmniColors.BorderSubtle,
                            focusedTextColor = OmniColors.TextPrimary,
                            unfocusedTextColor = OmniColors.TextPrimary,
                            focusedLabelColor = OmniColors.PrimaryGold,
                            unfocusedLabelColor = OmniColors.TextSecondary
                        )
                    )
                    Button(
                        onClick = {
                            val target = numberInput.toIntOrNull()
                            if (target == null || target !in 1..9999) {
                                numberFeedback = "Enter a valid number from 1 to 9999."
                                return@Button
                            }
                            if (target == channel.channelNumber) {
                                numberFeedback = "Already set to #$target."
                                return@Button
                            }
                            val existing = allChannels.firstOrNull {
                                it.channelNumber == target && it.id != channel.id
                            }
                            if (existing != null) {
                                conflictChannel = existing
                                suggestedFreeNumber = findNearestFree(target + 1)
                                numberFeedback = null
                            } else {
                                onSetChannelNumber(target)
                                onDismiss()
                            }
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OmniColors.PrimaryGold,
                            contentColor = OmniColors.OnPrimaryGold
                        )
                    ) {
                        Text("Save #", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                    }
                }

                if (numberFeedback != null) {
                    Text(
                        text = numberFeedback.orEmpty(),
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(12.5f)
                    )
                }

                val existing = conflictChannel
                if (existing != null) {
                    val freeNum = suggestedFreeNumber ?: findNearestFree(existing.channelNumber + 1)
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
                                text = "Number #${existing.channelNumber} is already used by ${existing.name}.",
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(13f)
                            )
                            Text(
                                text = "Choose whether to swap numbers or use the next free number (#$freeNum):",
                                color = OmniColors.TextSecondary,
                                fontSize = scaledSp(12f)
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onSwapChannelNumbers(existing)
                                        onDismiss()
                                    },
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OmniColors.PrimaryGold,
                                        contentColor = OmniColors.OnPrimaryGold
                                    )
                                ) {
                                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Swap",
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        onSetChannelNumber(freeNum)
                                        onDismiss()
                                    },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.5.dp, OmniColors.PrimaryGold)
                                ) {
                                    Text(
                                        text = "Free # ($freeNum)",
                                        color = OmniColors.PrimaryGold,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                if (isCustomNumber) {
                    OutlinedButton(
                        onClick = {
                            onResetChannelNumber()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text(
                            text = "Reset to Default Number",
                            color = OmniColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = scaledSp(12.5f)
                        )
                    }
                }

                HorizontalDivider(color = OmniColors.BorderSubtle)

                // 2. Reorder Position
                Text(
                    text = "Move Channel Position",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledSp(14f)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onMoveDelta(-1) },
                        enabled = currentPosition > 1,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Up", color = OmniColors.TextPrimary, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { onMoveDelta(1) },
                        enabled = currentPosition < totalCount,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Down", color = OmniColors.TextPrimary, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { onMoveToPosition(1) },
                        enabled = currentPosition > 1,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Icon(Icons.Rounded.VerticalAlignTop, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Top", color = OmniColors.TextPrimary, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { onMoveToPosition(totalCount) },
                        enabled = currentPosition < totalCount,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Icon(Icons.Rounded.VerticalAlignBottom, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Bottom", color = OmniColors.TextPrimary, maxLines = 1, softWrap = false)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = positionInput,
                        onValueChange = { positionInput = it.filter { ch -> ch.isDigit() }.take(4) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { onInputFocusChange(it.isFocused) },
                        label = { Text("Jump to position (1–$totalCount)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OmniColors.PrimaryGold,
                            unfocusedBorderColor = OmniColors.BorderSubtle,
                            focusedTextColor = OmniColors.TextPrimary,
                            unfocusedTextColor = OmniColors.TextPrimary,
                            focusedLabelColor = OmniColors.PrimaryGold,
                            unfocusedLabelColor = OmniColors.TextSecondary
                        )
                    )
                    Button(
                        onClick = {
                            val target = positionInput.toIntOrNull() ?: return@Button
                            onMoveToPosition(target)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OmniColors.PrimaryGold,
                            contentColor = OmniColors.OnPrimaryGold
                        )
                    ) {
                        Text("Move", fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                    }
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        onHideChannel()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.DangerRed,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Remove from Channel List", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
                Text(
                    text = "You can restore removed channels or reset custom numbers anytime in Settings → Manage Channels.",
                    color = OmniColors.TextMuted,
                    fontSize = scaledSp(11.5f)
                )
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(50)
            ) {
                Text("Done", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
            }
        }
    )
}
