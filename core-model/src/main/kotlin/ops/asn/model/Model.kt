package ops.asn.model

/**
 * Modèles de domaine ASN — Kotlin pur, aucune dépendance Android.
 *
 * L'[AsnEnvelope] est le *plaintext* remis à Signal : c'est ce que le chiffrement
 * protège, et c'est identique quel que soit le transport (data ou LoRa).
 */

/** Identité longue d'un correspondant : empreinte de sa clé publique Signal. */
@JvmInline
value class IdentityId(val bytes: ByteArray) {
    init {
        require(bytes.isNotEmpty()) { "IdentityId ne peut pas être vide" }
    }
}

/**
 * Adresse courte utilisée sur l'air en LoRa (4 octets).
 *
 * Une clé publique fait 33 octets : bien trop pour l'inclure dans chaque paquet
 * quand le MTU utile tourne autour de 200 octets. Le mapping NodeId ↔ IdentityId
 * est tenu localement (table d'appairage) et n'est jamais diffusé en clair.
 */
@JvmInline
value class NodeId(val value: Int) {
    companion object {
        val BROADCAST = NodeId(-1) // 0xFFFFFFFF
    }
}

data class Contact(
    val identity: IdentityId,
    val nodeId: NodeId?, // null tant que le correspondant n'est pas appairé en LoRa
    val displayName: String,
)

enum class EnvelopeType {
    /** Texte UTF-8. Routable data ET LoRa. */
    TEXT,

    /** Note vocale. Data uniquement (débit). Porte une MEDIA_REF. */
    VOICE,

    /** Référence à un média chiffré stocké sur le relais. Data uniquement. */
    MEDIA_REF,

    /** Position compacte. Routable data ET LoRa (usage balise). */
    LOCATION,

    /** Accusé de réception / de lecture. */
    RECEIPT,

    /** Signalisation interne (typing, rotation de clés, appairage…). */
    CONTROL,
}

/**
 * Enveloppe applicative — le contenu que Signal chiffre.
 *
 * @param messageId identifiant unique (16 octets) servant aussi à dédupliquer
 *   lorsqu'un message est émis en redondance sur les deux canaux.
 */
data class AsnEnvelope(
    val version: Int = CURRENT_VERSION,
    val type: EnvelopeType,
    val timestampMs: Long,
    val messageId: ByteArray,
    val body: ByteArray,
) {
    init {
        require(messageId.size == MESSAGE_ID_SIZE) {
            "messageId doit faire $MESSAGE_ID_SIZE octets, reçu ${messageId.size}"
        }
    }

    /** Un média ou un vocal ne peut pas transiter par LoRa : trop volumineux. */
    fun requiresDataChannel(): Boolean =
        type == EnvelopeType.VOICE || type == EnvelopeType.MEDIA_REF

    companion object {
        const val CURRENT_VERSION = 1
        const val MESSAGE_ID_SIZE = 16
    }

    // equals/hashCode explicites : les ByteArray se comparent par référence par défaut.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AsnEnvelope) return false
        return version == other.version &&
            type == other.type &&
            timestampMs == other.timestampMs &&
            messageId.contentEquals(other.messageId) &&
            body.contentEquals(other.body)
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + type.hashCode()
        result = 31 * result + timestampMs.hashCode()
        result = 31 * result + messageId.contentHashCode()
        result = 31 * result + body.contentHashCode()
        return result
    }
}
