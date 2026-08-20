package ops.asn.transport

import kotlinx.coroutines.flow.Flow
import ops.asn.model.IdentityId

enum class TransportType { DATA, LORA }

/**
 * Un paquet prêt à partir : le ciphertext Signal, plus le strict minimum de
 * métadonnées nécessaires à l'acheminement.
 *
 * Le transport ne voit jamais le clair — [ciphertext] est déjà chiffré par
 * `core-crypto`.
 */
data class CipherPacket(
    val recipient: IdentityId,
    val ciphertext: ByteArray,
    /** Reprise du messageId de l'enveloppe : sert à dédupliquer entre canaux. */
    val messageId: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CipherPacket) return false
        return recipient.bytes.contentEquals(other.recipient.bytes) &&
            ciphertext.contentEquals(other.ciphertext) &&
            messageId.contentEquals(other.messageId)
    }

    override fun hashCode(): Int {
        var result = recipient.bytes.contentHashCode()
        result = 31 * result + ciphertext.contentHashCode()
        result = 31 * result + messageId.contentHashCode()
        return result
    }
}

sealed interface SendResult {
    data object Sent : SendResult

    /** Mis en file : sera réémis quand le canal redeviendra disponible. */
    data object Queued : SendResult

    data class Failed(val reason: String, val cause: Throwable? = null) : SendResult
}

/**
 * Abstraction d'un canal de transport. `transport-data` et `transport-lora`
 * en fournissent chacun une implémentation, interchangeables du point de vue
 * du [MessageRouter].
 */
interface Transport {
    val type: TransportType

    /** Réseau joignable (DATA) ou module radio lié et prêt (LORA). */
    fun isAvailable(): Boolean

    /** Taille utile maximale d'un paquet, avant fragmentation éventuelle. */
    val maxPayloadBytes: Int

    suspend fun send(packet: CipherPacket): SendResult

    /** Ciphertexts entrants, déjà réassemblés le cas échéant. */
    val inbound: Flow<CipherPacket>
}
