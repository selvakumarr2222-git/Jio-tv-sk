package com.omnijtv.app.ui.home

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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.ChannelCategory
import com.omnijtv.app.core.model.ChannelSourceType
import com.omnijtv.app.core.model.UiMode
import com.omnijtv.app.core.model.UserPreferences
import com.omnijtv.app.server.EmbeddedServerState
import com.omnijtv.app.ui.theme.LocalIsTablet
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp
import com.omnijtv.app.ui.viewmodel.HomeUiState

@Composable
fun HomeScreen(
    homeState: HomeUiState,
    preferences: UserPreferences,
    activeChannel: Channel?,
    embeddedServerState: EmbeddedServerState = EmbeddedServerState.Stopped,
    onSelectChannel: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onSelectCategory: (ChannelCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit = {},
    onChangeLanguage: (AppLanguage) -> Unit,
    onToggleUiMode: () -> Unit,
    onOpenDialpad: () -> Unit,
    onResumePlayer: () -> Unit,
    onOpenSettings: () -> Unit,
    classicListState: LazyListState = rememberLazyListState(),
    omniGridState: LazyGridState = rememberLazyGridState()
) {
    val isTv = LocalIsTv.current
    val isTablet = LocalIsTablet.current
    val isCompactPhone = !isTv && !isTablet
    var languageMenuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OmniColors.Background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Elderly-Friendly Header Bar
            Surface(
                color = OmniColors.Surface,
                tonalElevation = 4.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isTv) 28.dp else 14.dp,
                            vertical = 12.dp
                        )
                ) {
                    if (isCompactPhone) {
                        // Two spacious rows on phones so large accessibility text never clips
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Omni JTV",
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(22f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onToggleUiMode) {
                                    Icon(
                                        imageVector = if (preferences.uiMode == UiMode.OMNI) {
                                            Icons.Rounded.ViewList
                                        } else {
                                            Icons.Rounded.GridView
                                        },
                                        contentDescription = "Switch Omni or Classic UI",
                                        tint = OmniColors.TextPrimary
                                    )
                                }
                                IconButton(onClick = onOpenSettings) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "Settings",
                                        tint = OmniColors.TextPrimary
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedButton(
                                    onClick = { languageMenuExpanded = true },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, OmniColors.SecondaryCyan.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.height(42.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Language,
                                        contentDescription = "Language",
                                        tint = OmniColors.SecondaryCyan
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = preferences.appLanguage.displayName,
                                        color = OmniColors.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = scaledSp(14f),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                DropdownMenu(
                                    expanded = languageMenuExpanded,
                                    onDismissRequest = { languageMenuExpanded = false }
                                ) {
                                    AppLanguage.selectableBrowsingLanguages.forEach { lang ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "${lang.displayName} (${lang.nativeName})",
                                                    fontWeight = if (lang == preferences.appLanguage) FontWeight.ExtraBold else FontWeight.Normal,
                                                    fontSize = scaledSp(16f)
                                                )
                                            },
                                            onClick = {
                                                languageMenuExpanded = false
                                                onChangeLanguage(lang)
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onOpenDialpad,
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OmniColors.PrimaryGold,
                                    contentColor = OmniColors.OnPrimaryGold
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(Icons.Rounded.Dialpad, contentDescription = "Dial channel number")
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Dial #",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(14f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Omni JTV",
                                    color = OmniColors.PrimaryGold,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(22f)
                                )
                                Spacer(Modifier.width(12.dp))

                                // Quick Language Switcher Pill
                                Box {
                                    OutlinedButton(
                                        onClick = { languageMenuExpanded = true },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.5.dp, OmniColors.SecondaryCyan),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Language,
                                            contentDescription = "Language",
                                            tint = OmniColors.SecondaryCyan
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = preferences.appLanguage.displayName,
                                            color = OmniColors.TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = scaledSp(14f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = languageMenuExpanded,
                                        onDismissRequest = { languageMenuExpanded = false }
                                    ) {
                                        AppLanguage.selectableBrowsingLanguages.forEach { lang ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "${lang.displayName} (${lang.nativeName})",
                                                        fontWeight = if (lang == preferences.appLanguage) FontWeight.ExtraBold else FontWeight.Normal,
                                                        fontSize = scaledSp(16f)
                                                    )
                                                },
                                                onClick = {
                                                    languageMenuExpanded = false
                                                    onChangeLanguage(lang)
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = onOpenDialpad,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OmniColors.PrimaryGold,
                                        contentColor = OmniColors.OnPrimaryGold
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Rounded.Dialpad, contentDescription = "Dial channel number")
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Dial #",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = scaledSp(14f)
                                    )
                                }

                                IconButton(onClick = onToggleUiMode) {
                                    Icon(
                                        imageVector = if (preferences.uiMode == UiMode.OMNI) {
                                            Icons.Rounded.ViewList
                                        } else {
                                            Icons.Rounded.GridView
                                        },
                                        contentDescription = "Switch Omni or Classic UI",
                                        tint = OmniColors.TextPrimary
                                    )
                                }

                                IconButton(onClick = onOpenSettings) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "Settings",
                                        tint = OmniColors.TextPrimary
                                    )
                                }
                            }
                        }
                    }

                    // Clear notice when running on sample demo test streams
                    if (preferences.channelSourceType == ChannelSourceType.DEMO) {
                        val (bannerText, actionLabel, accentColor) = when (embeddedServerState) {
                            is EmbeddedServerState.Running -> Triple(
                                "Built-in JioTV Go ready • Tap to sign in with your Jio number",
                                "LOGIN",
                                OmniColors.AccentGreen
                            )
                            is EmbeddedServerState.Starting -> Triple(
                                "Starting built-in JioTV Go server on this device...",
                                "STATUS",
                                OmniColors.PrimaryGold
                            )
                            is EmbeddedServerState.Error -> Triple(
                                "Built-in server needs attention • Tap to view details or retry",
                                "CHECK",
                                OmniColors.DangerRed
                            )
                            EmbeddedServerState.Stopped -> Triple(
                                "Demo test streams active • Tap to start built-in server & sign in",
                                "SETUP",
                                OmniColors.PrimaryGold
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenSettings),
                            shape = RoundedCornerShape(12.dp),
                            color = accentColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accentColor)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = bannerText,
                                    color = OmniColors.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(12.5f),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = actionLabel,
                                    color = accentColor,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(12.5f)
                                )
                            }
                        }
                    }

                    // Active channel resume banner if user returned from player
                    if (activeChannel != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onResumePlayer),
                            shape = RoundedCornerShape(12.dp),
                            color = OmniColors.SurfaceElevated,
                            border = BorderStroke(1.5.dp, OmniColors.SecondaryCyan)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LiveTv,
                                        contentDescription = null,
                                        tint = OmniColors.AccentGreen
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Return to #${activeChannel.channelNumber} ${activeChannel.name}",
                                        color = OmniColors.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = scaledSp(15f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "WATCH",
                                    color = OmniColors.PrimaryGold,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(14f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Search Bar (supports name or cross-language channel number)
                    OutlinedTextField(
                        value = homeState.searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onSearchFocusChange(it.isFocused) },
                        shape = RoundedCornerShape(14.dp),
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = OmniColors.TextMuted)
                        },
                        placeholder = {
                            Text(
                                text = "Search channel or # number...",
                                color = OmniColors.TextMuted,
                                fontSize = scaledSp(14f),
                                maxLines = 1
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OmniColors.PrimaryGold,
                            unfocusedBorderColor = OmniColors.BorderSubtle,
                            focusedTextColor = OmniColors.TextPrimary,
                            unfocusedTextColor = OmniColors.TextPrimary,
                            focusedContainerColor = OmniColors.Background,
                            unfocusedContainerColor = OmniColors.Background
                        )
                    )

                    Spacer(Modifier.height(10.dp))

                    // Category filter chips with live accurate counts
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(ChannelCategory.entries, key = { it.name }) { category ->
                            val count = homeState.categoryCounts[category] ?: 0
                            if (count > 0 || category == ChannelCategory.ALL || category == ChannelCategory.FAVORITES) {
                                val selected = homeState.selectedCategory == category
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectCategory(category) },
                                    shape = RoundedCornerShape(50),
                                    label = {
                                        Text(
                                            text = "${category.label} ($count)",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = scaledSp(13.5f),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = OmniColors.PrimaryGold,
                                        selectedLabelColor = OmniColors.OnPrimaryGold,
                                        containerColor = OmniColors.SurfaceElevated,
                                        labelColor = OmniColors.TextPrimary
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Dual UI Content Area
            if (homeState.displayedChannels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No channels match the current filter.",
                            color = OmniColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = scaledSp(20f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Use 'Dial #' to jump to any channel number across all languages, or switch language to All Languages.",
                            color = OmniColors.TextSecondary,
                            fontSize = scaledSp(15f)
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { onChangeLanguage(AppLanguage.ALL) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold
                            )
                        ) {
                            Text("Show All Languages", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                when (preferences.uiMode) {
                    UiMode.OMNI -> OmniGridUi(
                        channels = homeState.displayedChannels,
                        activeChannelId = activeChannel?.id,
                        showEpg = preferences.showEpg,
                        onChannelClick = onSelectChannel,
                        onToggleFavorite = onToggleFavorite,
                        gridState = omniGridState
                    )
                    UiMode.CLASSIC -> ClassicListUi(
                        channels = homeState.displayedChannels,
                        activeChannelId = activeChannel?.id,
                        showEpg = preferences.showEpg,
                        onChannelClick = onSelectChannel,
                        onToggleFavorite = onToggleFavorite,
                        listState = classicListState
                    )
                }
            }
        }
    }
}
