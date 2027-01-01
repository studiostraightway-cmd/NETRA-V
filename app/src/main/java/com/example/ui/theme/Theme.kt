package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

data class NetraThemeChoice(
    val key: String,
    val labelFa: String,
    val labelEn: String,
    val swatch: Color
)

val NetraThemeChoices = listOf(
    NetraThemeChoice("DARK", "نیمه‌شب", "Midnight", NetraThemeMidnightSwatch),
    NetraThemeChoice("OCEAN", "اقیانوس", "Ocean", NetraThemeOceanSwatch),
    NetraThemeChoice("FOREST", "جنگل", "Forest", NetraThemeForestSwatch),
    NetraThemeChoice("GRAPHITE", "ذغالی", "Graphite", NetraThemeGraphiteSwatch),
    NetraThemeChoice("LIGHT", "روشن", "Light", NetraThemeLightSwatch),
    NetraThemeChoice("SYSTEM", "سیستم", "System", NetraThemeSystemSwatch)
)

private val MidnightDarkScheme = darkColorScheme(
    primary = Color(0xFFA78BFA),
    onPrimary = Color(0xFF170D2E),
    primaryContainer = Color(0xFF39256B),
    onPrimaryContainer = Color(0xFFF0EAFE),
    secondary = Color(0xFF67E8F9),
    onSecondary = Color(0xFF06232C),
    secondaryContainer = Color(0xFF123F4B),
    onSecondaryContainer = Color(0xFFD8FAFF),
    tertiary = Color(0xFF6EE7B7),
    onTertiary = Color(0xFF06291F),
    tertiaryContainer = Color(0xFF124B39),
    onTertiaryContainer = Color(0xFFD5FBEA),
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFF7FAFF),
    surface = Color(0xFF121D31),
    onSurface = Color(0xFFF4F7FC),
    surfaceVariant = Color(0xFF22324B),
    onSurfaceVariant = Color(0xFFD1DBEA),
    surfaceContainerLowest = Color(0xFF0B1220),
    surfaceContainerLow = Color(0xFF121D31),
    surfaceContainer = Color(0xFF1A2940),
    surfaceContainerHigh = Color(0xFF243650),
    surfaceContainerHighest = Color(0xFF2D405C),
    outline = Color(0xFF91A2BB),
    outlineVariant = Color(0xFF596F8E),
    error = Color(0xFFFF8B9C),
    onError = Color(0xFF3B0712),
    errorContainer = Color(0xFF5A1725),
    onErrorContainer = Color(0xFFFFDCE2)
)

private val OceanDarkScheme = darkColorScheme(
    primary = Color(0xFF7CCBFF),
    onPrimary = Color(0xFF05243B),
    primaryContainer = Color(0xFF12466A),
    onPrimaryContainer = Color(0xFFE0F3FF),
    secondary = Color(0xFF5EEAD4),
    onSecondary = Color(0xFF062A28),
    secondaryContainer = Color(0xFF104B48),
    onSecondaryContainer = Color(0xFFD2FFF6),
    tertiary = Color(0xFFA5B4FC),
    onTertiary = Color(0xFF1E2458),
    tertiaryContainer = Color(0xFF323D78),
    onTertiaryContainer = Color(0xFFE8EAFE),
    background = Color(0xFF061522),
    onBackground = Color(0xFFF2F8FD),
    surface = Color(0xFF0D2030),
    onSurface = Color(0xFFF0F7FC),
    surfaceVariant = Color(0xFF18364A),
    onSurfaceVariant = Color(0xFFC5D8E6),
    surfaceContainerLowest = Color(0xFF061522),
    surfaceContainerLow = Color(0xFF0D2030),
    surfaceContainer = Color(0xFF143047),
    surfaceContainerHigh = Color(0xFF1C3B54),
    surfaceContainerHighest = Color(0xFF294B64),
    outline = Color(0xFF7796AD),
    outlineVariant = Color(0xFF45647C),
    error = Color(0xFFFF9A9A),
    onError = Color(0xFF3E0909),
    errorContainer = Color(0xFF5B2020),
    onErrorContainer = Color(0xFFFFDEDE)
)

private val ForestDarkScheme = darkColorScheme(
    primary = Color(0xFF9AE6B4),
    onPrimary = Color(0xFF0A2A19),
    primaryContainer = Color(0xFF205238),
    onPrimaryContainer = Color(0xFFE1FBE9),
    secondary = Color(0xFFFDE68A),
    onSecondary = Color(0xFF352907),
    secondaryContainer = Color(0xFF554414),
    onSecondaryContainer = Color(0xFFFFF5CC),
    tertiary = Color(0xFF93C5FD),
    onTertiary = Color(0xFF0B2B4C),
    tertiaryContainer = Color(0xFF1D4B75),
    onTertiaryContainer = Color(0xFFE0F0FF),
    background = Color(0xFF091710),
    onBackground = Color(0xFFF3FAF4),
    surface = Color(0xFF122219),
    onSurface = Color(0xFFF1F8F2),
    surfaceVariant = Color(0xFF243A2D),
    onSurfaceVariant = Color(0xFFC9D8CC),
    surfaceContainerLowest = Color(0xFF091710),
    surfaceContainerLow = Color(0xFF122219),
    surfaceContainer = Color(0xFF1A2E21),
    surfaceContainerHigh = Color(0xFF263D2D),
    surfaceContainerHighest = Color(0xFF334B39),
    outline = Color(0xFF829B88),
    outlineVariant = Color(0xFF516B58),
    error = Color(0xFFFFA0A0),
    onError = Color(0xFF3B0909),
    errorContainer = Color(0xFF5B2020),
    onErrorContainer = Color(0xFFFFDEDE)
)

private val GraphiteDarkScheme = darkColorScheme(
    primary = Color(0xFFE2E8F0),
    onPrimary = Color(0xFF20242B),
    primaryContainer = Color(0xFF414B5A),
    onPrimaryContainer = Color(0xFFF1F5F9),
    secondary = Color(0xFF93C5FD),
    onSecondary = Color(0xFF102A46),
    secondaryContainer = Color(0xFF24476B),
    onSecondaryContainer = Color(0xFFE0F0FF),
    tertiary = Color(0xFFC4B5FD),
    onTertiary = Color(0xFF2C2052),
    tertiaryContainer = Color(0xFF493A70),
    onTertiaryContainer = Color(0xFFEDE7FF),
    background = Color(0xFF101216),
    onBackground = Color(0xFFF6F7F9),
    surface = Color(0xFF191D23),
    onSurface = Color(0xFFF1F3F6),
    surfaceVariant = Color(0xFF292F38),
    onSurfaceVariant = Color(0xFFD0D6DF),
    surfaceContainerLowest = Color(0xFF101216),
    surfaceContainerLow = Color(0xFF191D23),
    surfaceContainer = Color(0xFF222832),
    surfaceContainerHigh = Color(0xFF2B333F),
    surfaceContainerHighest = Color(0xFF37414E),
    outline = Color(0xFF8793A2),
    outlineVariant = Color(0xFF566171),
    error = Color(0xFFFFA0A6),
    onError = Color(0xFF410D12),
    errorContainer = Color(0xFF65242A),
    onErrorContainer = Color(0xFFFFE0E2)
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF4338CA),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF20205D),
    secondary = Color(0xFF0369A1),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF0C3C58),
    tertiary = Color(0xFF047857),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF064E3B),
    background = Color(0xFFF5F7FC),
    onBackground = Color(0xFF101827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE7ECF5),
    onSurfaceVariant = Color(0xFF3F4C61),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F7FC),
    surfaceContainer = Color(0xFFEDF1F8),
    surfaceContainerHigh = Color(0xFFE6EBF4),
    surfaceContainerHighest = Color(0xFFDCE3EF),
    outline = Color(0xFF69788E),
    outlineVariant = Color(0xFFB7C2D3),
    error = Color(0xFFB4233B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE4E8),
    onErrorContainer = Color(0xFF7F1528)
)

private val SystemLightScheme = LightScheme

private fun darkSchemeFor(mode: String) = when (mode.uppercase()) {
    "OCEAN" -> OceanDarkScheme
    "FOREST" -> ForestDarkScheme
    "GRAPHITE" -> GraphiteDarkScheme
    else -> MidnightDarkScheme
}

val YaldaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun YaldaVpnTheme(
    themeMode: String = "DARK",
    isRtl: Boolean = true,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val normalized = themeMode.uppercase()
    val isSystem = normalized == "SYSTEM"
    val useDark = when (normalized) {
        "LIGHT" -> false
        "SYSTEM" -> systemDark
        else -> true
    }
    val scheme = when {
        !useDark -> LightScheme
        isSystem -> if (systemDark) MidnightDarkScheme else SystemLightScheme
        else -> darkSchemeFor(normalized)
    }
    val direction = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalLayoutDirection provides direction,
        LocalContentColor provides scheme.onBackground
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = YaldaTypography,
            shapes = YaldaShapes,
            content = content
        )
    }
}
