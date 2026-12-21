package com.omnijtv.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.omnijtv.app.ui.components.AppNavigationDock
import com.omnijtv.app.ui.components.ChannelManageDialog
import com.omnijtv.app.ui.components.DockTab
import com.omnijtv.app.ui.theme.LocalIsTablet
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp
import com.omnijtv.app.ui.viewmodel.HomeUiState

@Composable
fun HomeScreen(
    homeState: HomeUiState,
    activeTab: DockTab,
    preferences: UserPreferences,
    activeChannel: Channel?,
    embeddedServerState: EmbeddedServerState = EmbeddedServerState.Stopped,
    isEpgSyncing: Boolean = false,
    epgStatusMessage: String? = null,
    onSelectLiveTv: () -> Unit,
    onSelectGuide: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenJioLogin: () -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onSelectCategory: (ChannelCategory) -> Unit,
    onChangeLanguage: (AppLanguage) -> Unit,
    onToggleUiMode: () -> Unit,
    onOpenDialpad: () -> Unit,
    onRefreshEpg: () -> Unit = {},
    onRequestChannelEpg: (Channel, Int) -> Unit = { _, _ -> },
    onMoveChannelDelta: (Channel, Int) -> Unit = { _, _ -> },
    onMoveChannelToPosition: (Channel, Int) -> Unit = { _, _ -> },
    onSetChannelNumber: (Channel, Int) -> Unit = { _, _ -> },
    onSwapChannelNumbers: (Channel, Channel) -> Unit = { _, _ -> },
    onResetChannelNumber: (String) -> Unit = {},
    onInputFocusChange: (Boolean) -> Unit = {},
    onHideChannel: (Channel) -> Unit = {},
    classicListState: LazyListState = rememberLazyListState(),
    omniGridState: LazyGridState = rememberLazyGridState(),
    guideListState: LazyListState = rememberLazyListState()
) {
    val isTv = LocalIsTv.current
    val isTablet = LocalIsTablet.current
    val isCompactPhone = !isTv && !isTablet
    var languageMenuExpanded by remember { mutableStateOf(false) }
    var managingChannel by remember { mutableStateOf<Channel?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OmniColors.Background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Adaptive Top Header Bar (with TOP dock on Tablets & Android TV)
            Surface(
                color = OmniColors.Surface,
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isTv) 28.dp else 14.dp,
                            vertical = 10.dp
                        )
                ) {
                    if (isCompactPhone) {
                        // Phone: Brand + Language + Dial # + View Mode (dock lives cleanly at bottom)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Omni JTV",
                                color = OmniColors.PrimaryGold,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = scaledSp(21f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Button(
                                    onClick = onOpenDialpad,
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OmniColors.PrimaryGold,
                                        contentColor = OmniColors.OnPrimaryGold
                                    ),
                                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                                    modifier = Modifier.height(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Dialpad,
                                        contentDescription = "Dial channel number"
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "Dial #",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = scaledSp(13f),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (activeTab == DockTab.LIVE_TV) {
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
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LanguageDropdownPill(
                                selectedLanguage = preferences.appLanguage,
                                expanded = languageMenuExpanded,
                                onExpandChange = { languageMenuExpanded = it },
                                onSelectLanguage = onChangeLanguage
                            )
                            if (activeTab == DockTab.LIVE_TV) {
                                // Category pills live inline right next to the language chip on phones
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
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
                                                        fontSize = scaledSp(12.5f),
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
                    } else {
                        // Tablet & Android TV: Brand + Centered 4-item TOP Dock + Language + Dial # + View Mode
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Omni JTV",
                                    color = OmniColors.PrimaryGold,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(22f)
                                )
                                LanguageDropdownPill(
                                    selectedLanguage = preferences.appLanguage,
                                    expanded = languageMenuExpanded,
                                    onExpandChange = { languageMenuExpanded = it },
                                    onSelectLanguage = onChangeLanguage
                                )
                            }

                            AppNavigationDock(
                                activeTab = activeTab,
                                isBottomDock = false,
                                onSelectLiveTv = onSelectLiveTv,
                                onSelectGuide = onSelectGuide,
                                onOpenSearch = onOpenSearch,
                                onOpenSettings = onOpenSettings
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = onOpenDialpad,
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OmniColors.PrimaryGold,
                                        contentColor = OmniColors.OnPrimaryGold
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Rounded.Dialpad, contentDescription = "Dial channel number")
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Dial #",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = scaledSp(13.5f),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (activeTab == DockTab.LIVE_TV) {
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
                                }
                            }
                        }

                        if (activeTab == DockTab.LIVE_TV) {
                            Spacer(Modifier.height(8.dp))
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
                                                    fontSize = scaledSp(13f),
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

                    // Subtle banner only when running demo streams
                    if (preferences.channelSourceType == ChannelSourceType.DEMO) {
                        val (bannerText, actionLabel, accentColor) = when (embeddedServerState) {
                            is EmbeddedServerState.Running -> Triple(
                                "Built-in JioTV Go ready • Tap to sign in with your Jio number",
                                "SIGN IN",
                                OmniColors.PrimaryGold
                            )
                            is EmbeddedServerState.Starting -> Triple(
                                "Starting built-in JioTV Go server...",
                                "STATUS",
                                OmniColors.PrimaryGold
                            )
                            is EmbeddedServerState.Error -> Triple(
                                "Built-in server needs attention • Tap to check",
                                "CHECK",
                                OmniColors.DangerRed
                            )
                            EmbeddedServerState.Stopped -> Triple(
                                "Demo streams active • Tap to sign in with Jio",
                                "LOGIN",
                                OmniColors.PrimaryGold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    onClick = if (embeddedServerState is EmbeddedServerState.Error) {
                                        onOpenSettings
                                    } else {
                                        onOpenJioLogin
                                    }
                                ),
                            shape = RoundedCornerShape(12.dp),
                            color = accentColor.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, accentColor)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = bannerText,
                                    color = OmniColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = scaledSp(12f),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = actionLabel,
                                    color = accentColor,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = scaledSp(12f)
                                )
                            }
                        }
                    }
                }
            }

            // Main Content Area (Live TV <-> Guide smooth cross-fade)
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                },
                modifier = Modifier.weight(1f),
                label = "homeTabTransition"
            ) { tab ->
                when (tab) {
                    DockTab.GUIDE -> {
                        GuideScreen(
                            channels = homeState.displayedChannels,
                            activeChannelId = activeChannel?.id,
                            preferences = preferences,
                            isEpgSyncing = isEpgSyncing,
                            epgStatusMessage = epgStatusMessage,
                            onSelectChannel = onSelectChannel,
                            onRefreshEpg = onRefreshEpg,
                            onRequestChannelEpg = onRequestChannelEpg,
                            listState = guideListState
                        )
                    }
                    else -> {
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
                                        fontSize = scaledSp(19f)
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "Tap Search to find any channel across all languages, or switch to All Languages.",
                                        color = OmniColors.TextSecondary,
                                        fontSize = scaledSp(14.5f)
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Button(
                                        onClick = { onChangeLanguage(AppLanguage.ALL) },
                                        shape = RoundedCornerShape(50),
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
                                    onManageChannel = { managingChannel = it },
                                    gridState = omniGridState
                                )
                                UiMode.CLASSIC -> ClassicListUi(
                                    channels = homeState.displayedChannels,
                                    activeChannelId = activeChannel?.id,
                                    showEpg = preferences.showEpg,
                                    onChannelClick = onSelectChannel,
                                    onToggleFavorite = onToggleFavorite,
                                    onManageChannel = { managingChannel = it },
                                    onRequestChannelEpg = { ch -> onRequestChannelEpg(ch, 0) },
                                    listState = classicListState
                                )
                            }
                        }
                    }
                }
            }

            // Phone-only BOTTOM floating dock
            if (isCompactPhone) {
                AppNavigationDock(
                    activeTab = activeTab,
                    isBottomDock = true,
                    onSelectLiveTv = onSelectLiveTv,
                    onSelectGuide = onSelectGuide,
                    onOpenSearch = onOpenSearch,
                    onOpenSettings = onOpenSettings
                )
            }
        }

        val target = managingChannel
        if (target != null) {
            val posIdx = homeState.displayedChannels.indexOfFirst { it.channel.id == target.id }
            ChannelManageDialog(
                channel = target,
                allChannels = homeState.allChannels,
                isCustomNumber = preferences.customChannelNumbers.containsKey(target.id),
                currentPosition = (posIdx + 1).coerceAtLeast(1),
                totalCount = homeState.displayedChannels.size.coerceAtLeast(1),
                onSetChannelNumber = { newNum -> onSetChannelNumber(target, newNum) },
                onSwapChannelNumbers = { other -> onSwapChannelNumbers(target, other) },
                onResetChannelNumber = { onResetChannelNumber(target.id) },
                onMoveDelta = { delta -> onMoveChannelDelta(target, delta) },
                onMoveToPosition = { pos -> onMoveChannelToPosition(target, pos) },
                onHideChannel = { onHideChannel(target) },
                onInputFocusChange = onInputFocusChange,
                onDismiss = { managingChannel = null }
            )
        }
    }
}

@Composable
private fun LanguageDropdownPill(
    selectedLanguage: AppLanguage,
    expanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit
) {
    Box {
        OutlinedButton(
            onClick = { onExpandChange(true) },
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, OmniColors.PrimaryGold.copy(alpha = 0.65f)),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier.height(38.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Language,
                contentDescription = "Language",
                tint = OmniColors.PrimaryGold
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = selectedLanguage.displayName,
                color = OmniColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = scaledSp(13.5f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandChange(false) }
        ) {
            AppLanguage.selectableBrowsingLanguages.forEach { lang ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "${lang.displayName} (${lang.nativeName})",
                            fontWeight = if (lang == selectedLanguage) FontWeight.ExtraBold else FontWeight.Normal,
                            fontSize = scaledSp(15.5f)
                        )
                    },
                    onClick = {
                        onExpandChange(false)
                        onSelectLanguage(lang)
                    }
                )
            }
        }
    }
}
