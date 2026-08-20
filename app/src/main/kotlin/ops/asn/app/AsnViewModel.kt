package ops.asn.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ops.asn.model.AsnEnvelope
import ops.asn.model.EnvelopeType
import ops.asn.transport.ChannelPolicy
import ops.asn.transport.CipherPacket
import ops.asn.transport.MessageRouter
import ops.asn.transport.RoutingDecision
import ops.asn.transport.SendResult
import ops.asn.transport.Transport
import ops.asn.transport.TransportType
import java.nio.ByteBuffer
import java.util.UUID

/**
 * État de l'écran ASN.
 *
 * Version d'amorçage : les conversations sont en mémoire et le chiffrement
 * n'est pas encore branché (`core-crypto` arrive à l'étape 2). En revanche le
 * choix du canal passe par le **vrai** [MessageRouter] — l'UI montre donc le
 * comportement réel de bascule data → LoRa, pas une simulation d'affichage.
 */
data class AsnUiState(
    val conversations: List<UiConversation> = emptyList(),
    val openConversationId: String? = null,
    val linkState: LinkState = LinkState.DATA,
    val policy: ChannelPolicy = ChannelPolicy.AUTO,
    val dataAvailable: Boolean = true,
    val loraAvailable: Boolean = true,
) {
    val openConversation: UiConversation?
        get() = conversations.firstOrNull { it.contact.id == openConversationId }
}

/**
 * Transport factice : la chaîne réelle (chiffrement, radio, relais) viendra
 * s'y substituer sans changer l'UI, puisque tout passe par [Transport].
 */
private class StubTransport(
    override val type: TransportType,
    var available: Boolean,
) : Transport {
    override val maxPayloadBytes = if (type == TransportType.LORA) 207 else 64 * 1024
    override fun isAvailable() = available
    override suspend fun send(packet: CipherPacket): SendResult = SendResult.Sent
    override val inbound: Flow<CipherPacket> = emptyFlow()
}

class AsnViewModel : ViewModel() {

    private val data = StubTransport(TransportType.DATA, available = true)
    private val lora = StubTransport(TransportType.LORA, available = true)
    private val router = MessageRouter(data = data, lora = lora)

    private val _state = MutableStateFlow(AsnUiState(conversations = demoConversations()))
    val state: StateFlow<AsnUiState> = _state.asStateFlow()

    fun openConversation(contactId: String) {
        _state.update { it.copy(openConversationId = contactId) }
    }

    fun closeConversation() {
        _state.update { it.copy(openConversationId = null) }
    }

    fun setPolicy(policy: ChannelPolicy) {
        _state.update { it.copy(policy = policy) }
    }

    /** Simule la perte du réseau data, pour voir la bascule LoRa à l'œuvre. */
    fun setDataAvailable(available: Boolean) {
        data.available = available
        refreshLinkState()
    }

    /** Simule le module LoRa lié ou non. */
    fun setLoraAvailable(available: Boolean) {
        lora.available = available
        refreshLinkState()
    }

    fun sendText(text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        send(EnvelopeType.TEXT, body)
    }

    /**
     * Tentative d'envoi de média. Sans data, le routeur refuse : le LoRa ne peut
     * pas porter ce contenu, et on le dit franchement plutôt que de laisser le
     * message en attente indéfinie.
     */
    fun sendMediaPlaceholder() {
        send(EnvelopeType.MEDIA_REF, "[Photo]")
    }

    private fun send(type: EnvelopeType, text: String) {
        val conversationId = _state.value.openConversationId ?: return

        val envelope = AsnEnvelope(
            type = type,
            timestampMs = System.currentTimeMillis(),
            messageId = randomMessageId(),
            body = text.encodeToByteArray(),
        )

        when (val decision = router.route(envelope, _state.value.policy)) {
            is RoutingDecision.Unroutable -> {
                appendMessage(
                    conversationId,
                    newMessage(text, channel = null, status = MessageStatus.ECHEC, reason = decision.reason),
                )
            }

            is RoutingDecision.Use -> {
                // En mode REDONDANT le message part par les deux canaux ; on
                // affiche le premier, le destinataire dédupliquera via messageId.
                val channel = decision.transports.first().type
                val message = newMessage(text, channel = channel, status = MessageStatus.ENVOI)
                appendMessage(conversationId, message)

                viewModelScope.launch {
                    val packet = CipherPacket(
                        recipient = demoIdentity(conversationId),
                        ciphertext = envelope.body, // TODO(étape 2) : chiffrer via AsnCrypto
                        messageId = envelope.messageId,
                    )
                    val ok = decision.transports.all { it.send(packet) is SendResult.Sent }
                    updateStatus(
                        conversationId,
                        message.id,
                        if (ok) MessageStatus.ENVOYE else MessageStatus.ECHEC,
                    )
                }
            }
        }
    }

    private fun refreshLinkState() {
        _state.update {
            it.copy(
                dataAvailable = data.available,
                loraAvailable = lora.available,
                linkState = when {
                    data.available -> LinkState.DATA
                    lora.available -> LinkState.LORA
                    else -> LinkState.HORS_LIGNE
                },
            )
        }
    }

    private fun newMessage(
        text: String,
        channel: TransportType?,
        status: MessageStatus,
        reason: String? = null,
    ) = UiMessage(
        id = UUID.randomUUID().toString(),
        text = text,
        fromMe = true,
        timestampMs = System.currentTimeMillis(),
        channel = channel,
        status = status,
        failureReason = reason,
    )

    private fun appendMessage(conversationId: String, message: UiMessage) {
        _state.update { state ->
            state.copy(
                conversations = state.conversations.map { conversation ->
                    if (conversation.contact.id == conversationId) {
                        conversation.copy(messages = conversation.messages + message)
                    } else {
                        conversation
                    }
                },
            )
        }
    }

    private fun updateStatus(conversationId: String, messageId: String, status: MessageStatus) {
        _state.update { state ->
            state.copy(
                conversations = state.conversations.map { conversation ->
                    if (conversation.contact.id != conversationId) {
                        conversation
                    } else {
                        conversation.copy(
                            messages = conversation.messages.map { m ->
                                if (m.id == messageId) m.copy(status = status) else m
                            },
                        )
                    }
                },
            )
        }
    }

    private fun randomMessageId(): ByteArray {
        val uuid = UUID.randomUUID()
        return ByteBuffer.allocate(AsnEnvelope.MESSAGE_ID_SIZE)
            .putLong(uuid.mostSignificantBits)
            .putLong(uuid.leastSignificantBits)
            .array()
    }

    private fun demoIdentity(contactId: String) =
        ops.asn.model.IdentityId(contactId.encodeToByteArray())
}

/** Données de démonstration, le temps que la persistance arrive. */
private fun demoConversations(): List<UiConversation> {
    val now = System.currentTimeMillis()
    return listOf(
        UiConversation(
            contact = UiContact("contact-1", "Camille", nodeIdHex = "0A1B2C3D"),
            messages = listOf(
                UiMessage(
                    id = "m1",
                    text = "Tu me reçois sur le relais nord ?",
                    fromMe = false,
                    timestampMs = now - 600_000,
                    channel = TransportType.LORA,
                    status = MessageStatus.ENVOYE,
                ),
            ),
        ),
        UiConversation(
            contact = UiContact("contact-2", "Nadir", nodeIdHex = null),
            messages = listOf(
                UiMessage(
                    id = "m2",
                    text = "On se cale à 14h.",
                    fromMe = false,
                    timestampMs = now - 3_600_000,
                    channel = TransportType.DATA,
                    status = MessageStatus.ENVOYE,
                ),
            ),
        ),
    )
}
