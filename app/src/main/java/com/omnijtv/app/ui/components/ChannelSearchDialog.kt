package com.omnijtv.app.ui.components

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
 * Clean modal search dialog opened from the `Search` dock item or TV remote mic.
 * - Does NOT auto-open the keyboard on TV; click/select the search bar to type.
 * - Voice search supports speaking a channel name ("Sun TV") or number ("channel 102").
 * - Back button closes this dialog cleanly without affecting the screen behind it.
 */
@Composable
fun ChannelSearchDialog(
    allChannels: List<Channel>,
    activeLanguageFilter: AppLanguage,
    myListChannelIds: Set<String> = emptySet(),
    autoStartVoice: Boolean = false,
    onConsumeAutoStartVoice: () -> Unit = {},
    onToggleMyList: (Channel) -> Unit = {},
    onInputFocusChange: (Boolean) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var query by remember { mutableStateOf("") }
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    var textEditingActive by remember { mutableStateOf(false) }
    val searchFieldFocus = remember { FocusRequester() }
    val micButtonFocus = remember { FocusRequester() }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                val parsedNumber = extractSpokenChannelNumber(spoken)
                val exactByNum = parsedNumber?.let { num ->
                    allChannels.firstOrNull { it.channelNumber == num }
                }
                if (exactByNum != null) {
                    voiceStatus = null
                    onDismiss()
                    onSelectChannel(exactByNum)
                } else {
                    val cleanedName = spoken
                        .replace(Regex("""\b(channel|open|play|tune to|watch|number)\b""", RegexOption.IGNORE_CASE), "")
                        .trim()
                        .ifEmpty { spoken }
                    query = parsedNumber?.toString() ?: cleanedName
                    voiceStatus = "Heard: \"$spoken\""
                }
            } else {
                voiceStatus = "Didn't catch that. Try again."
            }
        }
    }

    fun launchVoiceSearch() {
        keyboardController?.hide()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a channel name or number")
        }
        runCatching {
            speechLauncher.launch(intent)
        }.onFailure {
            voiceStatus = "Voice search isn't available on this device."
        }
    }

    // Keep global dialer paused only when user explicitly clicks into the text box
    DisposableEffect(textEditingActive) {
        onInputFocusChange(textEditingActive)
        onDispose { onInputFocusChange(false) }
    }

    // Focus Mic button on open (never auto-pops keyboard!)
    LaunchedEffect(Unit) {
        keyboardController?.hide()
        if (autoStartVoice) {
            onConsumeAutoStartVoice()
            launchVoiceSearch()
        } else {
            runCatching { micButtonFocus.requestFocus() }
        }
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
        onDismissRequest = {
            keyboardController?.hide()
            onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler {
            keyboardController?.hide()
            onDismiss()
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = OmniColors.Surface,
            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
            shadowElevation = if (com.omnijtv.app.ui.theme.LocalIsLowRamTv.current) 0.dp else 20.dp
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
                    IconButton(
                        onClick = {
                            keyboardController?.hide()
                            onDismiss()
                        },
                        modifier = Modifier.tvFocusRing()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close search",
                            tint = OmniColors.TextPrimary
                        )
                    }
                }

                // Search bar + Voice Mic button (keyboard stays closed until user clicks the search field)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (textEditingActive) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(searchFieldFocus)
                                .onFocusChanged {
                                    if (!it.isFocused) {
                                        onInputFocusChange(false)
                                    } else {
                                        onInputFocusChange(true)
                                    }
                                },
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
                                    keyboardController?.hide()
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
                        LaunchedEffect(Unit) {
                            runCatching { searchFieldFocus.requestFocus() }
                            keyboardController?.show()
                        }
                    } else {
                        FocusableCard(
                            onClick = { textEditingActive = true },
                            cornerRadius = 16.dp,
                            containerColor = OmniColors.Background,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Tap to type",
                                    tint = OmniColors.PrimaryGold,
                                    modifier = Modifier.size(21.dp)
                                )
                                Text(
                                    text = query.ifEmpty { "Tap here to type name or #..." },
                                    color = if (query.isEmpty()) OmniColors.TextMuted else OmniColors.TextPrimary,
                                    fontSize = scaledSp(14.5f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (query.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear",
                                        tint = OmniColors.TextMuted,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clickable { query = "" }
                                    )
                                }
                            }
                        }
                    }

                    FocusableCard(
                        onClick = { launchVoiceSearch() },
                        cornerRadius = 16.dp,
                        containerColor = OmniColors.PrimaryGold.copy(alpha = 0.16f),
                        modifier = Modifier.focusRequester(micButtonFocus)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Voice search",
                                tint = OmniColors.PrimaryGold,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "Mic",
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(13.5f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                if (voiceStatus != null) {
                    Text(
                        text = voiceStatus.orEmpty(),
                        color = OmniColors.PrimaryGold,
                        fontSize = scaledSp(12.5f),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = if (query.isBlank()) {
                        "Quick Jump • All Languages (or tap Mic to speak)"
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
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(results, key = { it.id }, contentType = { "search_item" }) { channel ->
                            val isOtherLang = activeLanguageFilter != AppLanguage.ALL &&
                                channel.language != activeLanguageFilter
                            val inMyList = channel.id in myListChannelIds
                            FocusableCard(
                                onClick = {
                                    keyboardController?.hide()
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
                                    IconButton(
                                        onClick = { onToggleMyList(channel) },
                                        modifier = Modifier
                                            .size(34.dp)
                                            .tvFocusRing()
                                    ) {
                                        Icon(
                                            imageVector = if (inMyList) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                                            contentDescription = if (inMyList) "Remove from My List" else "Add to My List",
                                            tint = if (inMyList) OmniColors.PrimaryGold else OmniColors.TextMuted,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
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
                        onClick = {
                            keyboardController?.hide()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.tvFocusRing(),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text("Close", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private val spokenDigitWords = mapOf(
    "zero" to "0", "oh" to "0", "one" to "1", "two" to "2", "three" to "3",
    "four" to "4", "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9"
)

private fun extractSpokenChannelNumber(raw: String): Int? {
    val digitsOnly = Regex("""\b(\d{1,4})\b""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
    if (digitsOnly != null) return digitsOnly
    val tokens = raw.lowercase().split(Regex("""\s+""")).mapNotNull { spokenDigitWords[it] }
    return if (tokens.isNotEmpty()) tokens.joinToString("").toIntOrNull() else null
}
