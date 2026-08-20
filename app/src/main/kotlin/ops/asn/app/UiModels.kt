package ops.asn.app

import ops.asn.transport.TransportType

/** Correspondant affiché dans la liste. */
data class UiContact(
    val id: String,
    val name: String,
    /** Adresse LoRa courte, affichée en hexa. null = non appairé en LoRa. */
    val nodeIdHex: String?,
)

enum class MessageStatus { ENVOI, ENVOYE, ECHEC }

data class UiMessage(
    val id: String,
    val text: String,
    val fromMe: Boolean,
    val timestampMs: Long,
    /** Canal qui a réellement porté le message. null tant qu'il n'est pas parti. */
    val channel: TransportType?,
    val status: MessageStatus,
    /** Renseigné quand le message n'a pas pu partir (ex. média sans data). */
    val failureReason: String? = null,
)

data class UiConversation(
    val contact: UiContact,
    val messages: List<UiMessage>,
) {
    val preview: String
        get() = messages.lastOrNull()?.text ?: "Aucun message"
}

/** État global du lien, tel qu'affiché en haut de l'écran. */
enum class LinkState {
    /** Data disponible : messagerie complète. */
    DATA,

    /** Plus de data, module LoRa lié : texte et position seulement. */
    LORA,

    /** Aucun canal. */
    HORS_LIGNE,
}
