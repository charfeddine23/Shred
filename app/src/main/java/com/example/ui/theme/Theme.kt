package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ShredDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianDeep,
    primaryContainer = ObsidianElevated,
    onPrimaryContainer = ElectricCyan,
    secondary = VioletGlow,
    onSecondary = ObsidianDeep,
    secondaryContainer = NeonViolet,
    onSecondaryContainer = InkPrimary,
    tertiary = WarningAmber,
    onTertiary = ObsidianDeep,
    background = ObsidianDeep,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = InkSecondary,
    outline = InkMuted,
    error = CrimsonAlert,
    onError = InkPrimary
)

@Composable
fun ShredTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ShredDarkColorScheme,
        typography = ShredTypography,
        content = content
    )
}
