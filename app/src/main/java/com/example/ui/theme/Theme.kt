package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val VolnaNetDarkColorScheme = darkColorScheme(
    primary = EmeraldBlue,
    onPrimary = DeepSapphire,
    primaryContainer = EmeraldGlassContainer,
    onPrimaryContainer = CyanWave,
    secondary = MutedGrey,
    onSecondary = TextPrimary,
    secondaryContainer = OceanicAzure,
    onSecondaryContainer = MutedGreyLight,
    tertiary = CyanWave,
    onTertiary = DeepSapphire,
    background = DeepSapphire,
    onBackground = TextPrimary,
    surface = GlassSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassSurfaceElevated,
    onSurfaceVariant = MutedGreyLight,
    outline = GlassOutline,
    outlineVariant = GlassOutlineSubtle,
    error = ErrorSoftRed,
    onError = DeepSapphire,
    errorContainer = ErrorContainer,
    onErrorContainer = ErrorSoftRed,
)

@Composable
fun VolnaNetTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = VolnaNetDarkColorScheme,
        typography = VolnaNetTypography,
        content = content,
    )
}
