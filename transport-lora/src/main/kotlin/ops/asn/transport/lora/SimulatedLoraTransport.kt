package ops.asn.transport.lora

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import ops.asn.model.IdentityId
import ops.asn.model.NodeId
import ops.asn.transport.CipherPacket
import ops.asn.transport.SendResult
import ops.asn.transport.Transport
import ops.asn.transport.TransportType
import kotlin.random.Random

/**
 * Transport LoRa simulé : même chaîne de traitement que le vrai lien
 * (fragmentation → encodage → « air » → décodage → réassemblage), mais sans
 * matériel. Permet de développer et de tester le comportement hors-réseau
 * avant que le firmware existe.
 *
 * Modélise ce qui fait réellement mal sur une liaison radio : MTU serré,
 * perte de paquets, temps d'antenne. Le débit LoRa est si bas que le délai
 * par trame se voit à l'œil nu — c'est voulu.
 */
class SimulatedLoraTransport(
    private val selfNode: NodeId,
    private val resolveNode: (IdentityId) -> NodeId?,
    private val mtu: Int = 222,
    /** Probabilité de perte par trame, dans [0,1]. */
    private val frameLossRate: Double = 0.0,
    /** Temps d'antenne simulé par trame. */
    private val airtimePerFrameMs: Long = 120,
    private val random: Random = Random.Default,
) : Transport {

    override val type = TransportType.LORA
    override val maxPayloadBytes: Int = LoraFrame.usablePayload(mtu)

    /** Le module radio est-il lié et prêt ? Pilotable dans les tests. */
    var linked: Boolean = true

    private val _inbound = MutableSharedFlow<CipherPacket>(extraBufferCapacity = 64)
    override val inbound: Flow<CipherPacket> = _inbound.asSharedFlow()

    private val reassembler = Reassembler()
    private var msgIdCounter = 0

    /** Trames effectivement émises sur « l'air » — point de branchement du pair simulé. */
    val onAir = MutableSharedFlow<ByteArray>(extraBufferCapacity = 256)

    override fun isAvailable(): Boolean = linked

    override suspend fun send(packet: CipherPacket): SendResult {
        if (!linked) return SendResult.Queued

        val dst = resolveNode(packet.recipient)
            ?: return SendResult.Failed("aucun NodeId connu pour ce destinataire (non appairé en LoRa)")

        val msgId = nextMsgId()
        val frames = try {
            Fragmenter.fragment(packet.ciphertext, selfNode, dst, msgId, mtu)
        } catch (e: IllegalArgumentException) {
            return SendResult.Failed(e.message ?: "fragmentation impossible", e)
        }

        for (frame in frames) {
            delay(airtimePerFrameMs)
            if (random.nextDouble() < frameLossRate) continue // trame perdue
            onAir.emit(frame.encode())
        }
        return SendResult.Sent
    }

    /** Injecte une trame reçue « depuis l'air ». */
    suspend fun receiveFromAir(raw: ByteArray, senderIdentity: IdentityId) {
        val decoded = LoraFrame.decode(raw)
        if (decoded !is DecodeResult.Ok) return // CRC/trame invalide : silencieusement ignorée
        val frame = decoded.frame
        if (frame.dstNode != selfNode && frame.dstNode != NodeId.BROADCAST) return

        reassembler.accept(frame)?.let { ciphertext ->
            _inbound.emit(
                CipherPacket(
                    recipient = senderIdentity,
                    ciphertext = ciphertext,
                    messageId = ByteArray(16), // renseigné après déchiffrement de l'enveloppe
                ),
            )
        }
    }

    private fun nextMsgId(): Int {
        msgIdCounter = (msgIdCounter + 1) and 0xFFFF
        return msgIdCounter
    }
}
