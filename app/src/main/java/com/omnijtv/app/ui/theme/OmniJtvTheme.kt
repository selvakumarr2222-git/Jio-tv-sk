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
 * Single-accent design system (no Material You dynamic rainbow colours).
 * Uses clean neutral surfaces + ONE unified accent color across the entire app,
 * keeping red strictly for error/destructive states.
 */
data class OmniPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val cardFocused: Color,
    val primaryGold: Color,      // Unified single accent colour
    val onPrimaryGold: Color,
    val secondaryCyan: Color,    // Mapped to neutral/accent family for cohesive single-accent look
    val accentGreen: Color,      // Mapped to unified accent (no competing neon green)
    val dangerRed: Color,        // Semantic error/delete only
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderSubtle: Color,
    val logoPlate: Color,
    val badge4kBg: Color,
    val badgeHdBg: Color,
    val crossLangBg: Color
)

private val DarkAccent = Color(0xFFFFB800)
private val LightAccent = Color(0xFFC97A00)

val DarkOmniPalette = OmniPalette(
    isDark = true,
    background = Color(0xFF090B10),
    surface = Color(0xFF121620),
    surfaceElevated = Color(0xFF1B2130),
    cardFocused = Color(0xFF252D40),
    primaryGold = DarkAccent,
    onPrimaryGold = Color(0xFF0B0D12),
    secondaryCyan = Color(0xFFFFD166),     // Soft tint of the same single accent
    accentGreen = DarkAccent,
    dangerRed = Color(0xFFEF4444),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFFD5DCE6),
    textMuted = Color(0xFF8E9AAF),
    borderSubtle = Color(0x1EFFFFFF),
    logoPlate = Color(0xFFCBD5E1),
    badge4kBg = DarkAccent,
    badgeHdBg = Color(0xFF2B3548),
    crossLangBg = Color(0xFF2B3548)
)

val LightOmniPalette = OmniPalette(
    isDark = false,
    background = Color(0xFFF4F5F7),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFE9ECF1),
    cardFocused = Color(0xFFFFF4DB),
    primaryGold = LightAccent,
    onPrimaryGold = Color(0xFFFFFFFF),
    secondaryCyan = LightAccent,
    accentGreen = LightAccent,
    dangerRed = Color(0xFFB91C1C),
    textPrimary = Color(0xFF111318),
    textSecondary = Color(0xFF2D3340),
    textMuted = Color(0xFF5C6678),
    borderSubtle = Color(0xFFD6DCE5),
    logoPlate = Color(0xFFE2E6EC),
    badge4kBg = LightAccent,
    badgeHdBg = Color(0xFF2D3340),
    crossLangBg = Color(0xFF2D3340)
)

val LocalOmniPalette = staticCompositionLocalOf { DarkOmniPalette }
val LocalIsTv = staticCompositionLocalOf { false }
val LocalIsLowRamTv = staticCompositionLocalOf { false }
val LocalIsTablet = staticCompositionLocalOf { false }
val LocalAccessibilityScale = staticCompositionLocalOf { AccessibilityScale.LARGE }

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
    // Leave TextStyle.color unspecified so Material 3 Buttons, Chips, and Surfaces apply
    // their own high-contrast LocalContentColor (fixes unreadable white-on-gold buttons!).
    return Typography(
        headlineLarge = TextStyle(
            fontSize = (30f * m).sp,
            fontWeight = FontWeight.ExtraBold
        ),
        headlineMedium = TextStyle(
            fontSize = (24f * m).sp,
            fontWeight = FontWeight.Bold
        ),
        titleLarge = TextStyle(
            fontSize = (20f * m).sp,
            fontWeight = FontWeight.Bold
        ),
        titleMedium = TextStyle(
            fontSize = (17f * m).sp,
            fontWeight = FontWeight.SemiBold
        ),
        bodyLarge = TextStyle(
            fontSize = (16f * m).sp,
            fontWeight = FontWeight.Normal
        ),
        bodyMedium = TextStyle(
            fontSize = (14f * m).sp,
            fontWeight = FontWeight.Normal
        ),
        labelLarge = TextStyle(
            fontSize = (15f * m).sp,
            fontWeight = FontWeight.Bold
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
    isLowRamTv: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = resolveUseDarkTheme(themeMode)
    val palette = if (useDark) DarkOmniPalette else LightOmniPalette
    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.primaryGold,
            onPrimary = palette.onPrimaryGold,
            secondary = palette.primaryGold,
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
            secondary = palette.primaryGold,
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
    }

    CompositionLocalProvider(
        LocalOmniPalette provides palette,
        LocalIsTv provides isTv,
        LocalIsLowRamTv provides isLowRamTv,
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
