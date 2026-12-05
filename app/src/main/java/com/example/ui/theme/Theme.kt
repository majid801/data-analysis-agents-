package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Obsidian950,
    primaryContainer = Color(0xFF0A364F),
    onPrimaryContainer = Color(0xFFBAEFFF),
    secondary = EmeraldSignal,
    onSecondary = Obsidian950,
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = AmberPulse,
    onTertiary = Obsidian950,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = Color(0xFFFDE68A),
    error = RoseAlert,
    onError = Color.White,
    errorContainer = RoseContainerDark,
    onErrorContainer = Color(0xFFFECACA),
    background = Obsidian900,
    onBackground = TextPrimaryDark,
    surface = Obsidian800,
    onSurface = TextPrimaryDark,
    surfaceVariant = Obsidian700,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = Obsidian950,
    surfaceContainerLow = Obsidian800,
    surfaceContainer = Obsidian700,
    surfaceContainerHigh = Obsidian600,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1F2A3C)
)

private val LightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltPrimaryContainer,
    onPrimaryContainer = Color(0xFF002B5C),
    secondary = EmeraldLight,
    onSecondary = Color.White,
    secondaryContainer = EmeraldContainerLight,
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = AmberPulse,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    error = RoseAlert,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = PorcelainBg,
    onBackground = TextPrimaryLight,
    surface = PorcelainSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = PorcelainSurfaceAlt,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = PorcelainSurface,
    surfaceContainerLow = PorcelainBg,
    surfaceContainer = PorcelainSurfaceAlt,
    surfaceContainerHigh = Color(0xFFE2E8F0),
    outline = PorcelainBorder,
    outlineVariant = Color(0xFFE2E8F0)
)

val DataMindShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun DataMindTheme(
    themePreference: String = "DARK",
    content: @Composable () -> Unit
) {
    val useDark = when (themePreference) {
        "LIGHT" -> false
        "DARK" -> true
        else -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DataMindTypography,
        shapes = DataMindShapes,
        content = content
    )
}
