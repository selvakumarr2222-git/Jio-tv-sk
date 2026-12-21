package com.omnijtv.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Clean modal search dialog opened from the `Search` dock item.
 * Searches channel names OR exact JioTV+ channel numbers across ALL languages instantly.
 */
@Composable
fun ChannelSearchDialog(
    allChannels: List<Channel>,
    activeLanguageFilter: AppLanguage,
    onInputFocusChange: (Boolean) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val inputFocus = remember { FocusRequester() }

    DisposableEffect(Unit) {
        onInputFocusChange(true)
        onDispose { onInputFocusChange(false) }
    }

    LaunchedEffect(Unit) {
        runCatching { inputFocus.requestFocus() }
    }

    val results = remember(allChannels, query) {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) {
            allChannels.take(25)
        } else {
            val numeric = trimmed.toIntOrNull()
            allChannels.filter { ch ->
                if (numeric != null) {
                    ch.channelNumber.toString().contains(trimmed)
                } else {
                    ch.name.lowercase().contains(trimmed) ||
                        ch.channelNumber.toString().contains(trimmed) ||
                        ch.language.displayName.lowercase().contains(trimmed)
                }
            }.sortedWith(
                compareByDescending<Channel> { ch ->
                    numeric != null && ch.channelNumber == numeric
                }.thenBy { it.channelNumber }
            ).take(40)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = OmniColors.Surface,
            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
            shadowElevation = 20.dp
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Search Channels",
                        color = OmniColors.PrimaryGold,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(20f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close search",
                            tint = OmniColors.TextPrimary
                        )
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(inputFocus)
                        .onFocusChanged { onInputFocusChange(it.isFocused) },
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = OmniColors.PrimaryGold)
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = OmniColors.TextMuted)
                            }
                        }
                    },
                    placeholder = {
                        Text(
                            text = "Channel name or number...",
                            color = OmniColors.TextMuted,
                            fontSize = scaledSp(14f),
                            maxLines = 1
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            results.firstOrNull()?.let { ch ->
                                onDismiss()
                                onSelectChannel(ch)
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OmniColors.PrimaryGold,
                        unfocusedBorderColor = OmniColors.BorderSubtle,
                        focusedTextColor = OmniColors.TextPrimary,
                        unfocusedTextColor = OmniColors.TextPrimary,
                        cursorColor = OmniColors.PrimaryGold,
                        focusedContainerColor = OmniColors.Background,
                        unfocusedContainerColor = OmniColors.Background
                    )
                )

                Text(
                    text = if (query.isBlank()) {
                        "Quick Jump • All Languages"
                    } else {
                        "${results.size} match${if (results.size == 1) "" else "es"} across all languages"
                    },
                    color = OmniColors.TextMuted,
                    fontSize = scaledSp(12f),
                    fontWeight = FontWeight.SemiBold
                )

                if (results.isEmpty()) {
                    Text(
                        text = "No channel matches \"$query\".",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(15f),
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(results, key = { it.id }) { channel ->
                            val isOtherLang = activeLanguageFilter != AppLanguage.ALL &&
                                channel.language != activeLanguageFilter
                            FocusableCard(
                                onClick = {
                                    onDismiss()
                                    onSelectChannel(channel)
                                },
                                cornerRadius = 16.dp
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ChannelLogoBox(channel = channel, size = 44.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = channel.name,
                                            color = OmniColors.TextPrimary,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(15.5f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append(channel.language.displayName)
                                                append(" • ")
                                                append(channel.category.label)
                                                if (isOtherLang) append(" • Outside filter")
                                            },
                                            color = OmniColors.TextMuted,
                                            fontSize = scaledSp(12f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    ChannelNumberPill(number = channel.channelNumber)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text("Close", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
