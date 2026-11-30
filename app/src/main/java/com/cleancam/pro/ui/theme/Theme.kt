package com.cleancam.pro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CleanBlack = Color(0xFF000000)
val CleanSurface = Color(0xFF141416)
val CleanSurfaceElevated = Color(0xFF1F2024)
val IosYellow = Color(0xFFFFD60A)       // Signature iOS Camera Yellow
val CleanAccent = IosYellow
val CleanWarmAmber = IosYellow
val CleanBadgeBg = Color(0x73000000)    // ~45% translucent dark badge
val CleanTextPrimary = Color(0xFFFFFFFF)
val CleanTextSecondary = Color(0xFF9E9EA7)

private val CleanDarkScheme = darkColorScheme(
    primary = IosYellow,
    onPrimary = Color.Black,
    secondary = IosYellow,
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
