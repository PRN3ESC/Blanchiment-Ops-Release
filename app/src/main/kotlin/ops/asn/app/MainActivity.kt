package ops.asn.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ops.asn.app.ui.ChannelSettingsSheet
import ops.asn.app.ui.ChatScreen
import ops.asn.app.ui.ConversationsScreen
import ops.asn.app.ui.theme.AsnTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AsnTheme {
                AsnApp()
            }
        }
    }
}

/**
 * Navigation volontairement minimale : deux écrans et une feuille de réglages,
 * pilotés par l'état. Pas de dépendance de navigation tant que l'arborescence
 * reste aussi simple.
 */
@Composable
fun AsnApp(viewModel: AsnViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var settingsOpen by remember { mutableStateOf(false) }

    val open = state.openConversation

    if (open == null) {
        ConversationsScreen(
            conversations = state.conversations,
            linkState = state.linkState,
            onOpenConversation = viewModel::openConversation,
            onOpenSettings = { settingsOpen = true },
        )
    } else {
        BackHandler { viewModel.closeConversation() }

        ChatScreen(
            conversation = open,
            linkState = state.linkState,
            onBack = viewModel::closeConversation,
            onSendText = viewModel::sendText,
            onSendMedia = viewModel::sendMediaPlaceholder,
        )
    }

    if (settingsOpen) {
        ChannelSettingsSheet(
            policy = state.policy,
            dataAvailable = state.dataAvailable,
            loraAvailable = state.loraAvailable,
            onPolicyChange = viewModel::setPolicy,
            onDataAvailableChange = viewModel::setDataAvailable,
            onLoraAvailableChange = viewModel::setLoraAvailable,
            onDismiss = { settingsOpen = false },
        )
    }
}
