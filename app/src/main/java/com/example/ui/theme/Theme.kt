package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val G102DarkColorScheme = darkColorScheme(
    primary = NeonBlue,
    onPrimary = VoidBlack,
    primaryContainer = SurfaceElevatedNavy,
    onPrimaryContainer = NeonBlueSoft,
    secondary = ElectricPurple,
    onSecondary = TextPrimary,
    secondaryContainer = Color(0xFF28174B),
    onSecondaryContainer = NeonViolet,
    tertiary = ConnectedGreen,
    error = DisconnectedRed,
    onError = TextPrimary,
    background = VoidBlack,
    onBackground = TextPrimary,
    surface = DeepNavy,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceNavy,
    onSurfaceVariant = TextSecondary,
    outline = BorderNavy,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun G102RgbTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = G102DarkColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
