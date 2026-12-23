package com.viddrop.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("White"),
    DARK("Dark")
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF4D4D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF7A1C1C),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFFFF8A65),
    onSecondary = Color(0xFF3E1505),
    background = Color(0xFF0E1015),
    onBackground = Color(0xFFECEEF4),
    surface = Color(0xFF171A21),
    onSurface = Color(0xFFECEEF4),
    surfaceVariant = Color(0xFF222631),
    onSurfaceVariant = Color(0xFFA7AEBC),
    outline = Color(0xFF343A48)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFE53935),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5E5),
    onPrimaryContainer = Color(0xFF5F0A0A),
    secondary = Color(0xFFFF7043),
    onSecondary = Color.White,
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF14171F),
    surface = Color(0xFFF7F8FA),
    onSurface = Color(0xFF14171F),
    surfaceVariant = Color(0xFFECEFF5),
    onSurfaceVariant = Color(0xFF5B6374),
    outline = Color(0xFFD7DCE6)
)

@Composable
fun VidDropTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDark) DarkColorScheme else LightColorScheme,
        content = content
    )
}
