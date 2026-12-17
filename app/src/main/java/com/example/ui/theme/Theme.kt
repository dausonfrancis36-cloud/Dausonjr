package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class StudioExtendedColors(
    val photoAccent: Color,
    val photoContainer: Color,
    val videoAccent: Color,
    val videoContainer: Color,
    val audioAccent: Color,
    val audioContainer: Color,
    val unifiedAccent: Color,
    val unifiedContainer: Color,
    val warningAccent: Color,
    val warningContainer: Color,
    val mutedText: Color,
)

private val DarkExtendedColors = StudioExtendedColors(
    photoAccent = ElectricCyan,
    photoContainer = ElectricCyanContainer,
    videoAccent = StudioIndigo,
    videoContainer = StudioIndigoContainer,
    audioAccent = WarmAmber,
    audioContainer = WarmAmberContainer,
    unifiedAccent = EmeraldStudio,
    unifiedContainer = EmeraldStudioContainer,
    warningAccent = WarmAmber,
    warningContainer = WarmAmberContainer,
    mutedText = TextMutedDark,
)

private val LightExtendedColors = StudioExtendedColors(
    photoAccent = CyanLightPrimary,
    photoContainer = CyanLightContainer,
    videoAccent = IndigoLightSecondary,
    videoContainer = IndigoLightContainer,
    audioAccent = AmberLightTertiary,
    audioContainer = AmberLightContainer,
    unifiedAccent = Color(0xFF059669),
    unifiedContainer = Color(0xFFD1FAE5),
    warningAccent = AmberLightTertiary,
    warningContainer = AmberLightContainer,
    mutedText = TextSecondaryLight,
)

val LocalStudioColors = staticCompositionLocalOf { DarkExtendedColors }

private val DausonDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianBg,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = TextPrimaryDark,
    secondary = StudioIndigo,
    onSecondary = ObsidianBg,
    secondaryContainer = StudioIndigoContainer,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = WarmAmber,
    onTertiary = ObsidianBg,
    tertiaryContainer = WarmAmberContainer,
    onTertiaryContainer = TextPrimaryDark,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = StudioSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = StudioSurfaceContainer,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurfaceContainer,
    surfaceContainerHigh = StudioSurfaceHigh,
    surfaceContainerHighest = StudioSurfaceHighest,
    outline = StudioOutline,
    outlineVariant = StudioOutlineVariant,
    error = CoralError,
    onError = ObsidianBg,
    errorContainer = CoralErrorContainer,
    onErrorContainer = TextPrimaryDark,
)

private val DausonLightColorScheme = lightColorScheme(
    primary = CyanLightPrimary,
    onPrimary = Color.White,
    primaryContainer = CyanLightContainer,
    onPrimaryContainer = TextPrimaryLight,
    secondary = IndigoLightSecondary,
    onSecondary = Color.White,
    secondaryContainer = IndigoLightContainer,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = AmberLightTertiary,
    onTertiary = Color.White,
    tertiaryContainer = AmberLightContainer,
    onTertiaryContainer = TextPrimaryLight,
    background = LightStudioBg,
    onBackground = TextPrimaryLight,
    surface = LightStudioSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightStudioContainer,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = LightStudioBg,
    surfaceContainerLow = LightStudioSurface,
    surfaceContainer = LightStudioContainer,
    surfaceContainerHigh = LightStudioHigh,
    surfaceContainerHighest = LightStudioHigh,
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

val DausonShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun DausonStudioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DausonDarkColorScheme else DausonLightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalStudioColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DausonTypography,
            shapes = DausonShapes,
            content = content,
        )
    }
}
