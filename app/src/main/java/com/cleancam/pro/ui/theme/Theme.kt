package com.cleancam.pro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CleanBlack = Color(0xFF0A0A0C)
val CleanSurface = Color(0xFF15161A)
val CleanSurfaceElevated = Color(0xFF1F2128)
val CleanAccent = Color(0xFF38BDF8)      // Crisp neutral sky-cyan
val CleanWarmAmber = Color(0xFFF59E0B)   // AE/WB Lock active indicator
val CleanTextPrimary = Color(0xFFF8FAFC)
val CleanTextSecondary = Color(0xFF94A3B8)

private val CleanDarkScheme = darkColorScheme(
    primary = CleanAccent,
    onPrimary = Color.Black,
    secondary = CleanWarmAmber,
    background = CleanBlack,
    onBackground = CleanTextPrimary,
    surface = CleanSurface,
    onSurface = CleanTextPrimary,
    surfaceVariant = CleanSurfaceElevated,
    onSurfaceVariant = CleanTextSecondary
)

@Composable
fun CleanCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CleanDarkScheme,
        content = content
    )
}
