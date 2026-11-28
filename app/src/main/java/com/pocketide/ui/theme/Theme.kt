package com.pocketide.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val PocketGreen = Color(0xFF2F855A)
private val PocketGreenLight = Color(0xFF4ADE80)
private val Ink = Color(0xFF0F172A)

private val LightColors = lightColorScheme(
    primary = PocketGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7F5E3),
    onPrimaryContainer = Color(0xFF06281A),
    secondary = Color(0xFF3F5F7F),
    onSecondary = Color.White,
    background = Color(0xFFFBFCFE),
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFEDF1F6),
    onSurfaceVariant = Color(0xFF44505F),
    error = Color(0xFFB3261E),
    outline = Color(0xFFC4CCD6),
)

private val DarkColors = darkColorScheme(
    primary = PocketGreenLight,
    onPrimary = Color(0xFF04281A),
    primaryContainer = Color(0xFF14532D),
    onPrimaryContainer = Color(0xFFD7F5E3),
    secondary = Color(0xFF9DC0E0),
    onSecondary = Color(0xFF0B1F2E),
    background = Color(0xFF0F1419),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF161C23),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF222A33),
    onSurfaceVariant = Color(0xFFB6C2CF),
    error = Color(0xFFF2B8B5),
    outline = Color(0xFF3A4552),
)

/** Material 3 theme with edge-to-edge system bars matching the Compose surface colour. */
@Composable
fun PocketIdeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        val context = LocalContext.current
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
