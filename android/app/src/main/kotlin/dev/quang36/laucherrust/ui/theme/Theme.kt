package dev.quang36.laucherrust.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkPalette = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = ObsidianBg,
    secondary = CyanAccent,
    onSecondary = ObsidianBg,
    tertiary = SnapdragonAmber,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = CardBorder,
    error = DangerRed
)

@Composable
fun Quang36LauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
