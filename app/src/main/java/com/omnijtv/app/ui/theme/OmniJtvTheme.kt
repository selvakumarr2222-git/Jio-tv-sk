package com.omnijtv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnijtv.app.core.model.AccessibilityScale

object OmniColors {
    val Background = Color(0xFF070B14)
    val Surface = Color(0xFF101726)
    val SurfaceElevated = Color(0xFF182236)
    val CardFocused = Color(0xFF21304E)
    val PrimaryGold = Color(0xFFFFB703)
    val OnPrimaryGold = Color(0xFF090D16)
    val SecondaryCyan = Color(0xFF38BDF8)
    val AccentGreen = Color(0xFF22C55E)
    val DangerRed = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFD1D9E6)
    val TextMuted = Color(0xFF94A3B8)
    val BorderSubtle = Color(0x1FFFFFFF)
    val LogoPlate = Color(0xFFCBD5E1)
    val Badge4kBg = Color(0xFFFFB703)
    val BadgeHdBg = Color(0xFF0284C7)
    val CrossLangBg = Color(0xFF6D28D9)
}

private val OmniDarkColorScheme = darkColorScheme(
    primary = OmniColors.PrimaryGold,
    onPrimary = OmniColors.OnPrimaryGold,
    secondary = OmniColors.SecondaryCyan,
    onSecondary = OmniColors.OnPrimaryGold,
    background = OmniColors.Background,
    onBackground = OmniColors.TextPrimary,
    surface = OmniColors.Surface,
    onSurface = OmniColors.TextPrimary,
    surfaceVariant = OmniColors.SurfaceElevated,
    onSurfaceVariant = OmniColors.TextSecondary,
    error = OmniColors.DangerRed,
    onError = Color.White
)

val LocalIsTv = staticCompositionLocalOf { false }
val LocalIsTablet = staticCompositionLocalOf { false }
val LocalAccessibilityScale = staticCompositionLocalOf { AccessibilityScale.LARGE }

@Composable
fun scaledSp(baseSp: Float): TextUnit {
    val scale = LocalAccessibilityScale.current.fontMultiplier
    return (baseSp * scale).sp
}

@Composable
fun scaledDp(baseDp: Float): Dp {
    val scale = LocalAccessibilityScale.current.tileMultiplier
    return (baseDp * scale).dp
}

private fun buildScaledTypography(scale: AccessibilityScale): Typography {
    val m = scale.fontMultiplier
    return Typography(
        headlineLarge = TextStyle(
            fontSize = (30f * m).sp,
            fontWeight = FontWeight.ExtraBold,
            color = OmniColors.TextPrimary
        ),
        headlineMedium = TextStyle(
            fontSize = (24f * m).sp,
            fontWeight = FontWeight.Bold,
            color = OmniColors.TextPrimary
        ),
        titleLarge = TextStyle(
            fontSize = (20f * m).sp,
            fontWeight = FontWeight.Bold,
            color = OmniColors.TextPrimary
        ),
        titleMedium = TextStyle(
            fontSize = (17f * m).sp,
            fontWeight = FontWeight.SemiBold,
            color = OmniColors.TextPrimary
        ),
        bodyLarge = TextStyle(
            fontSize = (16f * m).sp,
            fontWeight = FontWeight.Normal,
            color = OmniColors.TextPrimary
        ),
        bodyMedium = TextStyle(
            fontSize = (14f * m).sp,
            fontWeight = FontWeight.Normal,
            color = OmniColors.TextSecondary
        ),
        labelLarge = TextStyle(
            fontSize = (15f * m).sp,
            fontWeight = FontWeight.Bold,
            color = OmniColors.TextPrimary
        )
    )
}

@Composable
fun OmniJtvTheme(
    isTv: Boolean,
    isTablet: Boolean,
    accessibilityScale: AccessibilityScale,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalIsTv provides isTv,
        LocalIsTablet provides isTablet,
        LocalAccessibilityScale provides accessibilityScale
    ) {
        MaterialTheme(
            colorScheme = OmniDarkColorScheme,
            typography = buildScaledTypography(accessibilityScale),
            content = content
        )
    }
}
