package com.shizhang.ledger.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.shizhang.ledger.domain.model.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF176B55),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBDF),
    onPrimaryContainer = Color(0xFF002119),
    secondary = Color(0xFF9A6B12),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE2AF),
    onSecondaryContainer = Color(0xFF2D1F00),
    tertiary = Color(0xFF396573),
    background = Color(0xFFF6F8F4),
    onBackground = Color(0xFF191C1A),
    surface = Color(0xFFF9FBF8),
    onSurface = Color(0xFF191C1A),
    surfaceVariant = Color(0xFFDFE5E0),
    onSurfaceVariant = Color(0xFF414945),
    error = Color(0xFFB3261E),
    outline = Color(0xFF707974),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8CD5BA),
    onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF00513F),
    onPrimaryContainer = Color(0xFFA8F2D5),
    secondary = Color(0xFFF3C26A),
    onSecondary = Color(0xFF4B3500),
    secondaryContainer = Color(0xFF6A4C06),
    onSecondaryContainer = Color(0xFFFFDFA6),
    tertiary = Color(0xFFA4CDDB),
    background = Color(0xFF101512),
    onBackground = Color(0xFFE0E4DF),
    surface = Color(0xFF131915),
    onSurface = Color(0xFFE0E4DF),
    surfaceVariant = Color(0xFF414945),
    onSurfaceVariant = Color(0xFFC0C9C3),
    error = Color(0xFFFFB4AB),
    outline = Color(0xFF8A938D),
)

@Composable
fun LedgerTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content,
    )
}
