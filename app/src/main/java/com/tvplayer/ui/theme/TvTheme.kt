package com.tvplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

private val TvDarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF06131F),
    primaryContainer = Color(0xFF0F2942),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF818CF8),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF141923),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E2634),
    onSurfaceVariant = Color(0xFF94A3B8),
    error = Color(0xFFF87171),
    onError = Color(0xFF2D0606)
)

@Composable
fun TvNativePlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = TvDarkColorScheme, content = content)
}
