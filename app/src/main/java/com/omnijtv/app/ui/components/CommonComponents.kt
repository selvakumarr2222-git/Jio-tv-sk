package com.omnijtv.app.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.EpgProgram
import com.omnijtv.app.ui.theme.LocalIsLowRamTv
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Adds a high-contrast TV remote focus border + subtle scale to standard Material buttons,
 * chips, and icon buttons without interfering with click/key handling.
 * Disables spring scaling on low-RAM TVs so D-pad navigation stays instantaneous.
 */
@Composable
fun Modifier.tvFocusRing(
    shape: Shape = RoundedCornerShape(50),
    borderColor: Color = OmniColors.PrimaryGold,
    borderWidth: Dp = 2.5.dp,
    focusedScale: Float = 1.04f,
    onFocusedChanged: ((Boolean) -> Unit)? = null
): Modifier {
    val isTv = LocalIsTv.current
    val isLowRamTv = LocalIsLowRamTv.current
    var focused by remember { mutableStateOf(false) }

    val scaleModifier = if (isLowRamTv) {
        Modifier
    } else {
        val target = if (focused) {
            if (isTv) 1.02f.coerceAtMost(focusedScale) else focusedScale
        } else {
            1f
        }
        val scale by animateFloatAsState(
            targetValue = target,
            animationSpec = if (isTv) tween(durationMillis = 75) else spring(
                dampingRatio = 0.9f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "tvFocusRingScale"
        )
        Modifier
            .zIndex(if (focused) 2f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    }

    return this
        .then(scaleModifier)
        .onFocusChanged {
            focused = it.isFocused
            onFocusedChanged?.invoke(it.isFocused)
        }
        .then(
            if (focused) Modifier.border(borderWidth, borderColor, shape) else Modifier
        )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    isSelected: Boolean = false,
    containerColor: Color = OmniColors.SurfaceElevated,
    focusedColor: Color = OmniColors.CardFocused,
    cornerRadius: Dp = 16.dp,
    content: @Composable (isFocused: Boolean) -> Unit
) {
    val isTv = LocalIsTv.current
    val isLowRamTv = LocalIsLowRamTv.current
    val scope = rememberCoroutineScope()
    var isFocused by remember { mutableStateOf(false) }
    var longPressConsumed by remember { mutableStateOf(false) }
    var isCenterDown by remember { mutableStateOf(false) }
    var lastLongClickMs by remember { mutableLongStateOf(0L) }
    var longPressJob by remember { mutableStateOf<Job?>(null) }
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    DisposableEffect(Unit) {
        onDispose {
            longPressJob?.cancel()
            longPressJob = null
        }
    }

    fun triggerLongClickOnce() {
        val callback = onLongClick ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastLongClickMs < 500L) return
        longPressJob?.cancel()
        longPressJob = null
        lastLongClickMs = now
        longPressConsumed = true
        callback()
    }

    val baseBg = if (isSelected) focusedColor else containerColor
    val baseBorder = if (isSelected) OmniColors.PrimaryGold.copy(alpha = 0.65f) else OmniColors.BorderSubtle
    val borderWidth = when {
        isFocused -> 3.dp
        isSelected -> 2.dp
        else -> 1.dp
    }

    // Zero animation frames on low-RAM TVs; fast crisp highlight on standard TVs; smooth spring on phones/tablets
    val bgColor: Color
    val borderColor: Color
    val motionModifier: Modifier
    if (isTv) {
        bgColor = if (isFocused) focusedColor else baseBg
        borderColor = if (isFocused) OmniColors.PrimaryGold else baseBorder
        motionModifier = if (isLowRamTv) {
            Modifier
        } else {
            val scale by animateFloatAsState(
                targetValue = if (isFocused) 1.025f else 1f,
                animationSpec = tween(durationMillis = 70),
                label = "tvCardScale"
            )
            Modifier
                .zIndex(if (isFocused) 2f else 0f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        }
    } else {
        val focusProgress by animateFloatAsState(
            targetValue = if (isFocused) 1f else 0f,
            animationSpec = spring(
                dampingRatio = 0.9f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "cardFocus"
        )
        val scale = 1f + (0.045f * focusProgress)
        bgColor = lerp(baseBg, focusedColor, focusProgress)
        borderColor = lerp(baseBorder, OmniColors.PrimaryGold, focusProgress)
        motionModifier = Modifier
            .zIndex(if (isFocused) 2f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    }

    Surface(
        modifier = modifier
            .then(motionModifier)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) {
                    onFocused?.invoke()
                } else {
                    longPressJob?.cancel()
                    longPressJob = null
                    isCenterDown = false
                    longPressConsumed = false
                }
            }
            .onPreviewKeyEvent { ev ->
                val isCenter = ev.key == Key.DirectionCenter ||
                    ev.key == Key.Enter ||
                    ev.key == Key.NumPadEnter
                val nativeEv = ev.nativeKeyEvent
                val repeat = nativeEv.repeatCount
                when {
                    ev.type == KeyEventType.KeyDown && ev.key == Key.Menu && onLongClick != null -> {
                        if (repeat == 0) triggerLongClickOnce()
                        true
                    }
                    // Deterministic single-owner state machine for OK hold on ALL Android TV remotes
                    // (works even on Mi TV remotes that don't emit repeatCount >= 2!).
                    isCenter && onLongClick != null -> {
                        when (ev.type) {
                            KeyEventType.KeyDown -> {
                                if (repeat == 0 && !isCenterDown) {
                                    isCenterDown = true
                                    longPressConsumed = false
                                    longPressJob?.cancel()
                                    longPressJob = scope.launch {
                                        delay(500L)
                                        if (isCenterDown && !longPressConsumed) {
                                            triggerLongClickOnce()
                                        }
                                    }
                                } else if (!longPressConsumed && (nativeEv.isLongPress || repeat >= 2)) {
                                    triggerLongClickOnce()
                                }
                                true
                            }
                            KeyEventType.KeyUp -> {
                                longPressJob?.cancel()
                                longPressJob = null
                                val wasLong = longPressConsumed
                                val wasDown = isCenterDown
                                isCenterDown = false
                                longPressConsumed = false
                                if (!wasLong && wasDown) {
                                    onClick()
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    // When onLongClick == null, swallow repeated KeyDown events and let
                    // combinedClickable handle the single clean press-and-release click.
                    isCenter && ev.type == KeyEventType.KeyDown && repeat > 0 -> true
                    else -> false
                }
            }
            .combinedClickable(
                onClick = {
                    val now = SystemClock.elapsedRealtime()
                    if (!longPressConsumed && now - lastLongClickMs >= 500L) {
                        onClick()
                    }
                },
                onLongClick = if (onLongClick != null) ({ triggerLongClickOnce() }) else null
            ),
        shape = shape,
        color = bgColor,
        border = BorderStroke(borderWidth, borderColor)
    ) {
        content(isFocused)
    }
}

@Composable
fun ChannelLogoBox(
    channel: Channel,
    size: Dp = 64.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isLowRamTv = LocalIsLowRamTv.current
    val decodePx = remember(size, density.density, isLowRamTv) {
        val raw = with(density) { size.roundToPx() }
        if (isLowRamTv) raw.coerceIn(72, 160) else raw.coerceIn(96, 320)
    }
    val initials = remember(channel.name) {
        channel.name
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "TV" }
    }
    val plateShape = remember { RoundedCornerShape(14.dp) }
    var logoLoaded by remember(channel.logoUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(size)
            .clip(plateShape)
            .background(OmniColors.LogoPlate)
            .border(1.dp, Color.White.copy(alpha = 0.22f), plateShape)
            .padding(6.dp),
        contentAlignment = Alignment.Center
    ) {
        if (!logoLoaded) {
            Text(
                text = initials,
                color = OmniColors.Background.copy(alpha = 0.85f),
                fontWeight = FontWeight.ExtraBold,
                fontSize = scaledSp(15.5f),
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
        if (channel.logoUrl.isNotBlank()) {
            val request = remember(channel.logoUrl, decodePx) {
                ImageRequest.Builder(context)
                    .data(channel.logoUrl)
                    .size(decodePx)
                    .allowRgb565(true)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = channel.name,
                contentScale = ContentScale.Fit,
                onSuccess = { logoLoaded = true },
                onError = { logoLoaded = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun ChannelNumberPill(
    number: Int,
    highlighted: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (highlighted) OmniColors.PrimaryGold else OmniColors.Background,
        border = BorderStroke(
            1.dp,
            if (highlighted) OmniColors.PrimaryGold else OmniColors.PrimaryGold.copy(alpha = 0.45f)
        )
    ) {
        Text(
            text = number.toString(),
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 10.dp,
                vertical = if (compact) 1.5.dp else 3.dp
            ),
            color = if (highlighted) OmniColors.OnPrimaryGold else OmniColors.PrimaryGold,
            fontWeight = FontWeight.ExtraBold,
            fontSize = scaledSp(if (compact) 11f else 14f),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun QualityBadgePill(
    badge: String,
    modifier: Modifier = Modifier
) {
    val is4k = badge.contains("4K", ignoreCase = true)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (is4k) OmniColors.Badge4kBg else OmniColors.BadgeHdBg
    ) {
        Text(
            text = badge,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            color = if (is4k) OmniColors.OnPrimaryGold else Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = scaledSp(10.5f),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun CrossLanguageBadge(
    channelLanguage: AppLanguage,
    channelNumber: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = OmniColors.CrossLangBg.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
    ) {
        Text(
            text = "Dialed #$channelNumber • ${channelLanguage.displayName}",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = scaledSp(12.5f),
            maxLines = 1,
            softWrap = false
        )
    }
}

private val sharedEpgTimeFormatter = ThreadLocal.withInitial {
    SimpleDateFormat("HH:mm", Locale.getDefault())
}

@Composable
fun EpgProgramSummary(
    current: EpgProgram?,
    next: EpgProgram?,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (current == null && next == null) return
    val nowMs = System.currentTimeMillis()
    val timeFormatter = sharedEpgTimeFormatter.get()!!

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (current != null) {
            Text(
                text = current.title,
                color = OmniColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = scaledSp(if (compact) 13f else 14f),
                lineHeight = scaledSp(if (compact) 16f else 18f),
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LinearProgressIndicator(
                    progress = { current.progressFraction(nowMs) },
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = OmniColors.PrimaryGold,
                    trackColor = OmniColors.BorderSubtle
                )
                Text(
                    text = "${timeFormatter.format(Date(current.startTimeMs))}–${timeFormatter.format(Date(current.endTimeMs))}",
                    color = OmniColors.SecondaryCyan,
                    fontSize = scaledSp(11f),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        if (next != null && !compact) {
            Text(
                text = "Next: ${next.title} • ${timeFormatter.format(Date(next.startTimeMs))}",
                color = OmniColors.TextMuted,
                fontSize = scaledSp(12f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
