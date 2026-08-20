package ops.asn.transport

import ops.asn.model.AsnEnvelope

/** Préférence d'acheminement exprimée par l'utilisateur. */
enum class ChannelPolicy {
    /** Data si disponible, sinon LoRa. Comportement par défaut. */
    AUTO,

    /** Forcer LoRa (mode discret / hors-réseau), même si la data est là. */
    LORA_ONLY,

    /** Forcer data. */
    DATA_ONLY,

    /**
     * Émettre sur les deux canaux. Le destinataire déduplique via `messageId`.
     * Utile en zone de couverture incertaine, au prix du temps d'antenne.
     */
    REDUNDANT,
}

sealed interface RoutingDecision {
    data class Use(val transports: List<Transport>) : RoutingDecision
    data class Unroutable(val reason: String) : RoutingDecision
}

/**
 * Choisit le ou les canaux d'émission d'une enveloppe.
 *
 * Règles, dans l'ordre :
 *  1. un média/vocal exige la data — aucun repli LoRa possible (débit) ;
 *  2. la politique utilisateur restreint les candidats ;
 *  3. seuls les transports réellement disponibles sont retenus.
 */
class MessageRouter(
    private val data: Transport?,
    private val lora: Transport?,
) {
    init {
        require(data?.type != TransportType.LORA) { "le transport 'data' a le mauvais type" }
        require(lora?.type != TransportType.DATA) { "le transport 'lora' a le mauvais type" }
    }

    fun route(envelope: AsnEnvelope, policy: ChannelPolicy = ChannelPolicy.AUTO): RoutingDecision {
        val dataUp = data?.takeIf { it.isAvailable() }
        val loraUp = lora?.takeIf { it.isAvailable() }

        if (envelope.requiresDataChannel()) {
            return dataUp?.let { RoutingDecision.Use(listOf(it)) }
                ?: RoutingDecision.Unroutable(
                    "${envelope.type} exige le canal data ; LoRa ne peut pas porter ce contenu",
                )
        }

        val chosen = when (policy) {
            ChannelPolicy.DATA_ONLY -> listOfNotNull(dataUp)
            ChannelPolicy.LORA_ONLY -> listOfNotNull(loraUp)
            ChannelPolicy.REDUNDANT -> listOfNotNull(dataUp, loraUp)
            ChannelPolicy.AUTO -> listOfNotNull(dataUp ?: loraUp)
        }

        return if (chosen.isEmpty()) {
            RoutingDecision.Unroutable("aucun canal disponible pour la politique $policy")
        } else {
            RoutingDecision.Use(chosen)
        }
    }
}
