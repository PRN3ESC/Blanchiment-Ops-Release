package ops.asn.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import ops.asn.app.LinkState
import ops.asn.app.ui.theme.CanalData
import ops.asn.app.ui.theme.CanalHorsLigne
import ops.asn.app.ui.theme.CanalLora
import ops.asn.transport.TransportType

fun LinkState.color(): Color = when (this) {
    LinkState.DATA -> CanalData
    LinkState.LORA -> CanalLora
    LinkState.HORS_LIGNE -> CanalHorsLigne
}

fun LinkState.icon(): ImageVector = when (this) {
    LinkState.DATA -> Icons.Default.Wifi
    LinkState.LORA -> Icons.Default.Podcasts
    LinkState.HORS_LIGNE -> Icons.Default.CloudOff
}

fun LinkState.label(): String = when (this) {
    LinkState.DATA -> "Data — messagerie complète"
    LinkState.LORA -> "LoRa — texte et position seulement"
    LinkState.HORS_LIGNE -> "Hors ligne — aucun canal"
}

/**
 * Bandeau d'état du lien. Toujours visible : sur cette application, savoir par
 * quel canal on parle n'est pas un détail — ça change ce qu'on peut envoyer.
 */
@Composable
fun ChannelBanner(linkState: LinkState, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(linkState.color())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = linkState.icon(),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "  ${linkState.label()}",
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** Petite pastille indiquant par quel canal un message est passé. */
@Composable
fun ChannelBadge(channel: TransportType?, modifier: Modifier = Modifier) {
    val (text, color) = when (channel) {
        TransportType.DATA -> "data" to CanalData
        TransportType.LORA -> "LoRa" to CanalLora
        null -> "non émis" to CanalHorsLigne
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
