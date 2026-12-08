// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Day: a pastel azure sky with starlight gold. Night: a deep blue night sky with pale stars.
private val Light = lightColorScheme(
    primary = Color(0xFF2B6597), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE5FF), onPrimaryContainer = Color(0xFF001D33),
    secondary = Color(0xFF51606F), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E4F6), onSecondaryContainer = Color(0xFF0E1D2A),
    tertiary = Color(0xFF795A00), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE08F), onTertiaryContainer = Color(0xFF261A00),
    background = Color(0xFFEEF6FF), onBackground = Color(0xFF151C23),
    surface = Color(0xFFEEF6FF), onSurface = Color(0xFF151C23),
    surfaceVariant = Color(0xFFD9E3EE), onSurfaceVariant = Color(0xFF404850),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6FAFF),
    surfaceContainer = Color(0xFFEAF2FC), surfaceContainerHigh = Color(0xFFE2ECF8),
    surfaceContainerHighest = Color(0xFFDAE6F4),
    outline = Color(0xFF707881), outlineVariant = Color(0xFFC0C8D1),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA8CBF6), onPrimary = Color(0xFF00325A),
    primaryContainer = Color(0xFF1D3E66), onPrimaryContainer = Color(0xFFD2E4FF),
    secondary = Color(0xFFB8C8DA), onSecondary = Color(0xFF233240),
    secondaryContainer = Color(0xFF2B3850), onSecondaryContainer = Color(0xFFD5E4F6),
    tertiary = Color(0xFFFFE19A), onTertiary = Color(0xFF3F2E00),
    // Starlight on a dusky night blue
    tertiaryContainer = Color(0xFF2E3466), onTertiaryContainer = Color(0xFFFFE6A8),
    background = Color(0xFF080D21), onBackground = Color(0xFFE1E6F3),
    surface = Color(0xFF080D21), onSurface = Color(0xFFE1E6F3),
    surfaceVariant = Color(0xFF2A3253), onSurfaceVariant = Color(0xFFC2C8DA),
    surfaceContainerLowest = Color(0xFF050817), surfaceContainerLow = Color(0xFF101631),
    surfaceContainer = Color(0xFF151C39), surfaceContainerHigh = Color(0xFF1C2445),
    surfaceContainerHighest = Color(0xFF242D51),
    outline = Color(0xFF8C93AA), outlineVariant = Color(0xFF394264),
    error = Color(0xFFF2B8B5), errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
)

/** The sky behind the screens, and the colour of a star. */
@Immutable
data class SkyColors(
    val dark: Boolean,
    val skyTop: Color,
    val skyBottom: Color,
    val starDots: List<Color>,
    /** A filled star: given, or to give. */
    val star: Color,
)

private val LightSky = SkyColors(
    dark = false,
    skyTop = Color(0xFFC9E3FB), skyBottom = Color(0xFFF2F8FF),
    starDots = listOf(Color.White, Color(0xFFFFF4CC), Color(0xFFFFE7A3)),
    star = Color(0xFFE9A800),
)

private val DarkSky = SkyColors(
    dark = true,
    skyTop = Color(0xFF03061A), skyBottom = Color(0xFF16204A),
    starDots = listOf(Color.White, Color(0xFFFFF3CF), Color(0xFFCFE0FF)),
    star = Color(0xFFFFD45C),
)

val LocalSky = staticCompositionLocalOf { LightSky }

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun YourStarTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSky provides if (dark) DarkSky else LightSky) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = AppShapes, content = content)
    }
}
