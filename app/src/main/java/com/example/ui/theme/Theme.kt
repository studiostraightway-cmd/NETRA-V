package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val YaldaDarkScheme = darkColorScheme(
    primary = YaldaRubyPrimary,
    onPrimary = YaldaTextPrimaryDark,
    primaryContainer = YaldaGarnetContainer,
    onPrimaryContainer = YaldaGarnetOnContainer,
    secondary = YaldaMoonCyan,
    onSecondary = YaldaMidnightBg,
    secondaryContainer = YaldaMoonContainer,
    onSecondaryContainer = YaldaMoonOnContainer,
    tertiary = YaldaEmerald,
    onTertiary = YaldaMidnightBg,
    tertiaryContainer = YaldaEmeraldContainer,
    onTertiaryContainer = YaldaEmeraldOnContainer,
    background = YaldaMidnightBg,
    onBackground = YaldaTextPrimaryDark,
    surface = YaldaMidnightSurface,
    onSurface = YaldaTextPrimaryDark,
    surfaceVariant = YaldaMidnightSurfaceHigh,
    onSurfaceVariant = YaldaTextSecondaryDark,
    surfaceContainerLowest = YaldaMidnightBg,
    surfaceContainerLow = YaldaMidnightSurface,
    surfaceContainer = YaldaMidnightSurfaceHigh,
    surfaceContainerHigh = YaldaMidnightSurfaceHighest,
    outline = YaldaMidnightOutline,
    outlineVariant = YaldaMidnightOutlineSubtle,
    error = YaldaRubyBright,
    onError = YaldaMidnightBg,
    errorContainer = YaldaGarnetContainer,
    onErrorContainer = YaldaGarnetOnContainer
)

private val YaldaLightScheme = lightColorScheme(
    primary = YaldaCrimsonLight,
    onPrimary = YaldaDawnSurface,
    primaryContainer = YaldaRoseContainerLight,
    onPrimaryContainer = YaldaRoseOnContainerLight,
    secondary = YaldaSapphireLight,
    onSecondary = YaldaDawnSurface,
    secondaryContainer = YaldaSapphireContainerLight,
    onSecondaryContainer = YaldaSapphireOnContainerLight,
    tertiary = YaldaEmeraldLight,
    onTertiary = YaldaDawnSurface,
    tertiaryContainer = YaldaEmeraldContainerLight,
    onTertiaryContainer = YaldaEmeraldOnContainerLight,
    background = YaldaDawnBg,
    onBackground = YaldaTextPrimaryLight,
    surface = YaldaDawnSurface,
    onSurface = YaldaTextPrimaryLight,
    surfaceVariant = YaldaDawnSurfaceHigh,
    onSurfaceVariant = YaldaTextSecondaryLight,
    surfaceContainerLowest = YaldaDawnSurface,
    surfaceContainerLow = YaldaDawnBg,
    surfaceContainer = YaldaDawnSurfaceHigh,
    outline = YaldaDawnOutline,
    outlineVariant = YaldaDawnOutline,
    error = YaldaCrimsonLight,
    onError = YaldaDawnSurface,
    errorContainer = YaldaRoseContainerLight,
    onErrorContainer = YaldaRoseOnContainerLight
)

val YaldaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun YaldaVpnTheme(
    themeMode: String = "DARK", // "DARK", "LIGHT", "SYSTEM"
    isRtl: Boolean = true,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode.uppercase()) {
        "LIGHT" -> false
        "DARK" -> true
        else -> isSystemInDarkTheme()
    }
    val direction = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        MaterialTheme(
            colorScheme = if (useDark) YaldaDarkScheme else YaldaLightScheme,
            typography = YaldaTypography,
            shapes = YaldaShapes,
            content = content
        )
    }
}
