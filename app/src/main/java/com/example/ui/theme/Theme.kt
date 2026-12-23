package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val TacticalDarkColorScheme = darkColorScheme(
    primary = CrimsonCore,
    onPrimary = CockpitWhite,
    primaryContainer = CrimsonDarkEdge,
    onPrimaryContainer = CockpitWhite,
    secondary = SignalEmerald,
    onSecondary = ObsidianBackground,
    secondaryContainer = SignalEmeraldContainer,
    onSecondaryContainer = SignalEmerald,
    tertiary = WarningAmber,
    onTertiary = ObsidianBackground,
    tertiaryContainer = WarningAmberContainer,
    onTertiaryContainer = WarningAmber,
    background = ObsidianBackground,
    onBackground = CockpitWhite,
    surface = DeepSlateSurface,
    onSurface = CockpitWhite,
    surfaceVariant = ElevatedCarbonCard,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = RecessedDialBg,
    surfaceContainer = DeepSlateSurface,
    surfaceContainerHigh = ElevatedCarbonCard,
    surfaceContainerHighest = HairlineBorder,
    outline = HairlineBorderStrong,
    outlineVariant = HairlineBorder,
)

private val TacticalShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun AirplaneCyclerTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = TacticalDarkColorScheme,
        typography = AppTypography,
        shapes = TacticalShapes,
        content = content,
    )
}
