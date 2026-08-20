package ops.asn.crypto

import ops.asn.model.AsnEnvelope
import ops.asn.model.IdentityId

/**
 * Frontière de chiffrement d'ASN.
 *
 * Tout le reste de l'application parle à cette interface et ne voit jamais
 * de primitive cryptographique. L'implémentation délègue au Signal Protocol
 * (`libsignal` : X3DH pour l'établissement de session, Double Ratchet ensuite).
 *
 * ASN n'écrit aucune crypto maison — c'est une règle d'architecture, pas une
 * préférence de style.
 *
 * Le chiffrement est **indépendant du transport** : la sortie de [encrypt] part
 * indifféremment par data ou par LoRa.
 */
interface AsnCrypto {

    /** Identité locale (empreinte de la clé publique). */
    val selfIdentity: IdentityId

    /** Une session Signal est-elle déjà établie avec ce correspondant ? */
    fun hasSession(peer: IdentityId): Boolean

    /**
     * Établit une session à partir d'un *prekey bundle* (X3DH).
     *
     * À privilégier sur data ou hors-bande (QR) : un premier message de session
     * pèse 250–350 octets, soit plusieurs trames LoRa (cf. ARCHITECTURE.md §3).
     */
    fun establishSession(peer: IdentityId, preKeyBundle: ByteArray)

    /** Sérialise puis chiffre l'enveloppe. Retourne le ciphertext Signal. */
    fun encrypt(peer: IdentityId, envelope: AsnEnvelope): ByteArray

    /** Déchiffre puis désérialise. Fait avancer le ratchet. */
    fun decrypt(peer: IdentityId, ciphertext: ByteArray): DecryptResult

    /**
     * Empreinte de sécurité à comparer hors-bande (QR / lecture à voix haute)
     * pour détecter un homme du milieu.
     */
    fun safetyNumber(peer: IdentityId): String
}

sealed interface DecryptResult {
    data class Ok(val envelope: AsnEnvelope) : DecryptResult

    /** Message déjà reçu (fréquent en mode REDONDANT : data + LoRa). */
    data object Duplicate : DecryptResult

    /** L'identité du pair a changé : possible MITM, exige une confirmation utilisateur. */
    data class IdentityChanged(val newIdentity: IdentityId) : DecryptResult

    data class Failed(val reason: String, val cause: Throwable? = null) : DecryptResult
}
