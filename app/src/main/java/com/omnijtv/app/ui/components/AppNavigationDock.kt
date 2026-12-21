package com.omnijtv.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarViewDay
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

enum class DockTab {
    LIVE_TV,
    GUIDE,
    SEARCH,
    SETTINGS
}

/**
 * Clean 4-item navigation dock (`Live TV`, `Guide`, `Search`, `Settings`)
 * using ONE unified accent color and Apple-like spring focus animation.
 * - Phones: rendered at the bottom of the screen (`compact = true`).
 * - Tablets & Android TV: rendered horizontally at the top of the screen (`compact = false`).
 */
@Composable
fun AppNavigationDock(
    activeTab: DockTab,
    isBottomDock: Boolean,
    onSelectLiveTv: () -> Unit,
    onSelectGuide: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerModifier = if (isBottomDock) {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    } else {
        modifier
    }

    Surface(
        modifier = containerModifier,
        shape = RoundedCornerShape(if (isBottomDock) 26.dp else 50.dp),
        color = OmniColors.Surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, OmniColors.BorderSubtle),
        shadowElevation = if (isBottomDock) 12.dp else 2.dp
    ) {
        Row(
            modifier = Modifier
                .then(if (isBottomDock) Modifier.fillMaxWidth() else Modifier)
                .padding(horizontal = if (isBottomDock) 6.dp else 8.dp, vertical = 6.dp),
            horizontalArrangement = if (isBottomDock) Arrangement.SpaceEvenly else Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DockItem(
                label = "Live TV",
                icon = Icons.Rounded.LiveTv,
                selected = activeTab == DockTab.LIVE_TV,
                verticalLayout = isBottomDock,
                onClick = onSelectLiveTv,
                modifier = if (isBottomDock) Modifier.weight(1f) else Modifier
            )
            DockItem(
                label = "Guide",
                icon = Icons.Rounded.CalendarViewDay,
                selected = activeTab == DockTab.GUIDE,
                verticalLayout = isBottomDock,
                onClick = onSelectGuide,
                modifier = if (isBottomDock) Modifier.weight(1f) else Modifier
            )
            DockItem(
                label = "Search",
                icon = Icons.Rounded.Search,
                selected = activeTab == DockTab.SEARCH,
                verticalLayout = isBottomDock,
                onClick = onOpenSearch,
                modifier = if (isBottomDock) Modifier.weight(1f) else Modifier
            )
            DockItem(
                label = "Settings",
                icon = Icons.Rounded.Settings,
                selected = activeTab == DockTab.SETTINGS,
                verticalLayout = isBottomDock,
                onClick = onOpenSettings,
                modifier = if (isBottomDock) Modifier.weight(1f) else Modifier
            )
        }
    }
}

/**
 * Sleek left-side vertical navigation rail for Android TV & Tablets.
 * Keeps widescreen vertical space free for channels while giving effortless D-pad & thumb reach.
 */
@Composable
fun AppNavigationRail(
    activeTab: DockTab,
    onSelectLiveTv: () -> Unit,
    onSelectGuide: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier.fillMaxHeight()) {
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .width(104.dp),
            color = OmniColors.Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Omni\nJTV",
                    color = OmniColors.PrimaryGold,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = scaledSp(16.5f),
                    lineHeight = scaledSp(18.5f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.weight(1f))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    DockItem(
                        label = "Live TV",
                        icon = Icons.Rounded.LiveTv,
                        selected = activeTab == DockTab.LIVE_TV,
                        verticalLayout = true,
                        onClick = onSelectLiveTv,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DockItem(
                        label = "Guide",
                        icon = Icons.Rounded.CalendarViewDay,
                        selected = activeTab == DockTab.GUIDE,
                        verticalLayout = true,
                        onClick = onSelectGuide,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DockItem(
                        label = "Search",
                        icon = Icons.Rounded.Search,
                        selected = activeTab == DockTab.SEARCH,
                        verticalLayout = true,
                        onClick = onOpenSearch,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.weight(1f))
                DockItem(
                    label = "Settings",
                    icon = Icons.Rounded.Settings,
                    selected = activeTab == DockTab.SETTINGS,
                    verticalLayout = true,
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(OmniColors.BorderSubtle)
        )
    }
}

@Composable
private fun DockItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    verticalLayout: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "dockScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            selected -> OmniColors.PrimaryGold
            focused -> OmniColors.CardFocused
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 160),
        label = "dockBg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected -> OmniColors.OnPrimaryGold
            focused -> OmniColors.PrimaryGold
            else -> OmniColors.TextSecondary
        },
        animationSpec = tween(durationMillis = 150),
        label = "dockFg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            focused -> if (selected) Color.White else OmniColors.PrimaryGold
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 140),
        label = "dockBorder"
    )

    Surface(
        modifier = modifier
            .zIndex(if (focused) 2f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(if (verticalLayout) 18.dp else 50.dp),
        color = bgColor,
        border = if (focused) BorderStroke(2.5.dp, borderColor) else null
    ) {
        if (verticalLayout) {
            Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    color = contentColor,
                    fontWeight = if (selected || focused) FontWeight.ExtraBold else FontWeight.SemiBold,
                    fontSize = scaledSp(11f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = label,
                    color = contentColor,
                    fontWeight = if (selected || focused) FontWeight.ExtraBold else FontWeight.SemiBold,
                    fontSize = scaledSp(13.5f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
