package cl.ejemplo.mitv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF0F172A),
    background = Color(0xFF0B1120),
    surface = Color(0xFF162238),
    onSurface = Color(0xFFF8FAFC),
    onBackground = Color(0xFFF8FAFC),
)

@Composable
fun MiTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
