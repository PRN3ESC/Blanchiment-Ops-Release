package ops.asn.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ops.asn.transport.ChannelPolicy

/**
 * Réglages du canal.
 *
 * Les deux interrupteurs simulent la disponibilité des transports tant que les
 * vraies implémentations n'existent pas : c'est ce qui permet de vérifier la
 * bascule data → LoRa dans l'application, sans réseau ni matériel radio.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelSettingsSheet(
    policy: ChannelPolicy,
    dataAvailable: Boolean,
    loraAvailable: Boolean,
    onPolicyChange: (ChannelPolicy) -> Unit,
    onDataAvailableChange: (Boolean) -> Unit,
    onLoraAvailableChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("Canal d'émission", style = MaterialTheme.typography.titleMedium)

            ChannelPolicy.entries.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = entry == policy, onClick = { onPolicyChange(entry) })
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = entry == policy, onClick = { onPolicyChange(entry) })
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(entry.label(), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = entry.description(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Text("Simulation (développement)", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Les transports réels n'étant pas encore branchés, ces " +
                    "interrupteurs permettent de tester la bascule entre canaux.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            ToggleRow("Réseau data disponible", dataAvailable, onDataAvailableChange)
            ToggleRow("Module LoRa lié", loraAvailable, onLoraAvailableChange)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun ChannelPolicy.label(): String = when (this) {
    ChannelPolicy.AUTO -> "Automatique"
    ChannelPolicy.DATA_ONLY -> "Data uniquement"
    ChannelPolicy.LORA_ONLY -> "LoRa uniquement"
    ChannelPolicy.REDUNDANT -> "Redondant"
}

private fun ChannelPolicy.description(): String = when (this) {
    ChannelPolicy.AUTO -> "Data si disponible, sinon repli LoRa."
    ChannelPolicy.DATA_ONLY -> "Ne jamais émettre par radio."
    ChannelPolicy.LORA_ONLY -> "Hors-réseau, même si la data est disponible."
    ChannelPolicy.REDUNDANT -> "Les deux canaux ; le destinataire déduplique."
}
