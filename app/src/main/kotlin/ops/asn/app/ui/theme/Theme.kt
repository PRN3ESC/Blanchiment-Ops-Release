package ops.asn.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Vert « data » et ambre « LoRa » : le canal se lit d'un coup d'œil. */
val CanalData = Color(0xFF2E7D5B)
val CanalLora = Color(0xFFB26B00)
val CanalHorsLigne = Color(0xFF8A8A8A)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FD1AE),
    onPrimary = Color(0xFF003823),
    surfaceVariant = Color(0xFF2A2F2D),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E7D5B),
    onPrimary = Color.White,
    surfaceVariant = Color(0xFFE3EAE6),
)

@Composable
fun AsnTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
