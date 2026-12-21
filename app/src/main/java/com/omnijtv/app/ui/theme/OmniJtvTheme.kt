package com.omnijtv.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnijtv.app.core.model.AccessibilityScale
import com.omnijtv.app.core.model.AppThemeMode

/**
 * High-contrast color palettes tuned for distance readability on TVs and phones.
 * Notice: selected/focused items use strong border + fill contrast in BOTH Dark and Light modes.
 */
data class OmniPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val cardFocused: Color,
    val primaryGold: Color,
    val onPrimaryGold: Color,
    val secondaryCyan: Color,
    val accentGreen: Color,
    val dangerRed: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderSubtle: Color,
    val logoPlate: Color,
    val badge4kBg: Color,
    val badgeHdBg: Color,
    val crossLangBg: Color
)

val DarkOmniPalette = OmniPalette(
    isDark = true,
    background = Color(0xFF070B14),
    surface = Color(0xFF101726),
    surfaceElevated = Color(0xFF19243A),
    cardFocused = Color(0xFF233457),
    primaryGold = Color(0xFFFFC300),
    onPrimaryGold = Color(0xFF0A0D14),
    secondaryCyan = Color(0xFF38BDF8),
    accentGreen = Color(0xFF22C55E),
    dangerRed = Color(0xFFEF4444),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFDCE4F0),
    textMuted = Color(0xFFA3B1C6),
    borderSubtle = Color(0x28FFFFFF),
    logoPlate = Color(0xFFCBD5E1),
    badge4kBg = Color(0xFFFFC300),
    badgeHdBg = Color(0xFF0284C7),
    crossLangBg = Color(0xFF6D28D9)
)

val LightOmniPalette = OmniPalette(
    isDark = false,
    background = Color(0xFFF1F5F9),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFE2E8F0),
    cardFocused = Color(0xFFFEF3C7),
    primaryGold = Color(0xFFD97706),
    onPrimaryGold = Color(0xFFFFFFFF),
    secondaryCyan = Color(0xFF0369A1),
    accentGreen = Color(0xFF15803D),
    dangerRed = Color(0xFFB91C1C),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF1E293B),
    textMuted = Color(0xFF475569),
    borderSubtle = Color(0xFFCBD5E1),
    logoPlate = Color(0xFFE2E8F0),
    badge4kBg = Color(0xFFB45309),
    badgeHdBg = Color(0xFF0369A1),
    crossLangBg = Color(0xFF5B21B6)
)

val LocalOmniPalette = staticCompositionLocalOf { DarkOmniPalette }
val LocalIsTv = staticCompositionLocalOf { false }
val LocalIsTablet = staticCompositionLocalOf { false }
val LocalAccessibilityScale = staticCompositionLocalOf { AccessibilityScale.LARGE }

/**
 * Dynamic theme-aware accessor so every screen updates immediately when switching
 * between Light, Dark, and System Default themes.
 */
object OmniColors {
    val Background: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.surface
    val SurfaceElevated: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.surfaceElevated
    val CardFocused: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.cardFocused
    val PrimaryGold: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.primaryGold
    val OnPrimaryGold: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.onPrimaryGold
    val SecondaryCyan: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.secondaryCyan
    val AccentGreen: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.accentGreen
    val DangerRed: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.dangerRed
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.textMuted
    val BorderSubtle: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.borderSubtle
    val LogoPlate: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.logoPlate
    val Badge4kBg: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.badge4kBg
    val BadgeHdBg: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.badgeHdBg
    val CrossLangBg: Color @Composable @ReadOnlyComposable get() = LocalOmniPalette.current.crossLangBg
}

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

private fun buildScaledTypography(scale: AccessibilityScale, palette: OmniPalette): Typography {
    val m = scale.fontMultiplier
    return Typography(
        headlineLarge = TextStyle(
            fontSize = (30f * m).sp,
            fontWeight = FontWeight.ExtraBold,
            color = palette.textPrimary
        ),
        headlineMedium = TextStyle(
            fontSize = (24f * m).sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        ),
        titleLarge = TextStyle(
            fontSize = (20f * m).sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        ),
        titleMedium = TextStyle(
            fontSize = (17f * m).sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary
        ),
        bodyLarge = TextStyle(
            fontSize = (16f * m).sp,
            fontWeight = FontWeight.Normal,
            color = palette.textPrimary
        ),
        bodyMedium = TextStyle(
            fontSize = (14f * m).sp,
            fontWeight = FontWeight.Normal,
            color = palette.textSecondary
        ),
        labelLarge = TextStyle(
            fontSize = (15f * m).sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
    )
}

@Composable
fun resolveUseDarkTheme(themeMode: AppThemeMode): Boolean = when (themeMode) {
    AppThemeMode.DARK -> true
    AppThemeMode.LIGHT -> false
    AppThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun OmniJtvTheme(
    isTv: Boolean,
    isTablet: Boolean,
    accessibilityScale: AccessibilityScale,
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = resolveUseDarkTheme(themeMode)
    val palette = if (useDark) DarkOmniPalette else LightOmniPalette
    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.primaryGold,
            onPrimary = palette.onPrimaryGold,
            secondary = palette.secondaryCyan,
            onSecondary = palette.onPrimaryGold,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            error = palette.dangerRed,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = palette.primaryGold,
            onPrimary = palette.onPrimaryGold,
            secondary = palette.secondaryCyan,
            onSecondary = Color.White,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            error = palette.dangerRed,
            onError = Color.White
        )
    }

    CompositionLocalProvider(
        LocalOmniPalette provides palette,
        LocalIsTv provides isTv,
        LocalIsTablet provides isTablet,
        LocalAccessibilityScale provides accessibilityScale
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildScaledTypography(accessibilityScale, palette),
            content = content
        )
    }
}
