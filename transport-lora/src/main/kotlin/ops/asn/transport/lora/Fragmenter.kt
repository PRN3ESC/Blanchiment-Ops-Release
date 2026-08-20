package ops.asn.transport.lora

import ops.asn.model.NodeId

/**
 * Découpe un ciphertext Signal en trames LoRa, et les réassemble à l'arrivée.
 *
 * Nécessaire parce qu'un message Signal dépasse régulièrement le MTU radio :
 * un simple « ok » chiffré tient en une trame, mais un message d'établissement
 * de session (PreKeySignalMessage, ~250–350 o) en demande deux ou trois.
 */
object Fragmenter {

    /**
     * @param mtu taille maximale d'un paquet radio, entête ASN et CRC compris.
     * @throws IllegalArgumentException si le message ne tient pas en
     *   [LoraFrame.MAX_FRAGMENTS] trames.
     */
    fun fragment(
        ciphertext: ByteArray,
        src: NodeId,
        dst: NodeId,
        msgId: Int,
        mtu: Int,
        ackRequested: Boolean = false,
    ): List<LoraFrame> {
        val usable = LoraFrame.usablePayload(mtu)
        require(usable > 0) { "MTU $mtu trop petit pour l'entête ASN" }

        // Un message vide reste un message : une trame, payload vide.
        val chunks = if (ciphertext.isEmpty()) {
            listOf(ByteArray(0))
        } else {
            ciphertext.asIterable().chunked(usable) { it.toByteArray() }
        }
        require(chunks.size <= LoraFrame.MAX_FRAGMENTS) {
            "message de ${ciphertext.size} o = ${chunks.size} fragments, " +
                "au-delà de la limite de ${LoraFrame.MAX_FRAGMENTS}"
        }

        val flags = if (ackRequested) LoraFrame.FLAG_ACK_REQ else 0
        return chunks.mapIndexed { idx, chunk ->
            LoraFrame(
                flags = flags,
                srcNode = src,
                dstNode = dst,
                msgId = msgId,
                fragIdx = idx,
                fragCnt = chunks.size,
                payload = chunk,
            )
        }
    }
}

/**
 * Réassemble les fragments reçus, potentiellement dans le désordre et
 * entremêlés entre expéditeurs.
 *
 * Les messages partiels sont indexés par `(srcNode, msgId)` et expirent au bout
 * de [ttlMs] : sur un lien radio, des fragments se perdent, et il ne faut pas
 * garder indéfiniment des moitiés de message en mémoire.
 */
class Reassembler(
    private val ttlMs: Long = 5 * 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Partial(
        val fragCnt: Int,
        val fragments: MutableMap<Int, ByteArray> = mutableMapOf(),
        var lastSeenMs: Long,
    )

    private val partials = mutableMapOf<Pair<Int, Int>, Partial>()

    /**
     * @return le ciphertext complet dès que la dernière pièce arrive, sinon null.
     */
    fun accept(frame: LoraFrame): ByteArray? {
        val now = clock()
        evictExpired(now)

        val key = frame.srcNode.value to frame.msgId

        // Un fragCnt qui change pour une même clé = réutilisation du msgId
        // (compteur 16 bits qui reboucle) : on repart de zéro.
        val partial = partials[key]?.takeIf { it.fragCnt == frame.fragCnt }
            ?: Partial(fragCnt = frame.fragCnt, lastSeenMs = now).also { partials[key] = it }

        partial.fragments[frame.fragIdx] = frame.payload
        partial.lastSeenMs = now

        if (partial.fragments.size < partial.fragCnt) return null

        partials.remove(key)
        val total = partial.fragments.values.sumOf { it.size }
        val out = ByteArray(total)
        var off = 0
        for (i in 0 until partial.fragCnt) {
            val chunk = partial.fragments.getValue(i)
            chunk.copyInto(out, off)
            off += chunk.size
        }
        return out
    }

    /** Messages incomplets encore en attente de fragments. */
    fun pendingCount(): Int = partials.size

    private fun evictExpired(now: Long) {
        partials.entries.removeAll { now - it.value.lastSeenMs > ttlMs }
    }
}
