package ops.asn.transport.lora

import ops.asn.model.NodeId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** MTU représentatif d'un SX1262 en EU868. */
private const val MTU = 222
private val ALICE = NodeId(0x0A0A0A0A)
private val BOB = NodeId(0x0B0B0B0B)

class LoraFrameTest {

    @Test
    fun `encode puis decode restitue la trame`() {
        val frame = LoraFrame(
            flags = LoraFrame.FLAG_ACK_REQ,
            srcNode = ALICE,
            dstNode = BOB,
            msgId = 0xBEEF,
            fragIdx = 2,
            fragCnt = 5,
            payload = Random(1).nextBytes(64),
        )

        val decoded = LoraFrame.decode(frame.encode())

        assertIs<DecodeResult.Ok>(decoded)
        assertEquals(frame, decoded.frame)
        assertTrue(decoded.frame.ackRequested)
    }

    @Test
    fun `l'entete tient dans le budget annonce`() {
        val frame = LoraFrame(
            flags = 0, srcNode = ALICE, dstNode = BOB, msgId = 1,
            fragIdx = 0, fragCnt = 1, payload = ByteArray(LoraFrame.usablePayload(MTU)),
        )
        assertEquals(MTU, frame.encode().size)
        assertEquals(207, LoraFrame.usablePayload(MTU))
    }

    @Test
    fun `un bit corrompu est detecte par le CRC`() {
        val raw = LoraFrame(
            flags = 0, srcNode = ALICE, dstNode = BOB, msgId = 7,
            fragIdx = 0, fragCnt = 1, payload = "message".encodeToByteArray(),
        ).encode()

        raw[15] = (raw[15].toInt() xor 0x01).toByte()

        assertIs<DecodeResult.CrcError>(LoraFrame.decode(raw))
    }

    @Test
    fun `une trame tronquee est rejetee`() {
        assertIs<DecodeResult.Malformed>(LoraFrame.decode(ByteArray(10)))
    }

    @Test
    fun `le broadcast survit a l'aller-retour`() {
        val frame = LoraFrame(
            flags = 0, srcNode = ALICE, dstNode = NodeId.BROADCAST, msgId = 1,
            fragIdx = 0, fragCnt = 1, payload = ByteArray(0),
        )
        val decoded = LoraFrame.decode(frame.encode())
        assertIs<DecodeResult.Ok>(decoded)
        assertEquals(NodeId.BROADCAST, decoded.frame.dstNode)
    }
}

class FragmenterTest {

    private fun roundTrip(payload: ByteArray, order: (List<LoraFrame>) -> List<LoraFrame>): ByteArray? {
        val frames = Fragmenter.fragment(payload, ALICE, BOB, msgId = 42, mtu = MTU)
        val reassembler = Reassembler()
        var result: ByteArray? = null
        for (frame in order(frames)) {
            // On passe par l'encodage réel : c'est ce qui circule sur l'air.
            val decoded = LoraFrame.decode(frame.encode())
            assertIs<DecodeResult.Ok>(decoded)
            reassembler.accept(decoded.frame)?.let { result = it }
        }
        return result
    }

    @Test
    fun `un texte court tient en une seule trame`() {
        val short = "ok".encodeToByteArray()
        val frames = Fragmenter.fragment(short, ALICE, BOB, msgId = 1, mtu = MTU)
        assertEquals(1, frames.size)
        assertTrue(frames[0].isFirst && frames[0].isLast)
    }

    @Test
    fun `un message de session initiale demande plusieurs trames`() {
        // Ordre de grandeur d'un PreKeySignalMessage.
        val preKeyMessage = Random(2).nextBytes(340)
        val frames = Fragmenter.fragment(preKeyMessage, ALICE, BOB, msgId = 1, mtu = MTU)
        assertEquals(2, frames.size)
        assertContentEquals(preKeyMessage, roundTrip(preKeyMessage) { it })
    }

    @Test
    fun `reassemblage dans le desordre`() {
        val payload = Random(3).nextBytes(1000)
        assertContentEquals(payload, roundTrip(payload) { it.reversed() })
    }

    @Test
    fun `reassemblage avec fragments dupliques`() {
        val payload = Random(4).nextBytes(500)
        assertContentEquals(payload, roundTrip(payload) { frames -> frames + frames })
    }

    @Test
    fun `un message incomplet ne produit rien`() {
        val payload = Random(5).nextBytes(1000)
        val frames = Fragmenter.fragment(payload, ALICE, BOB, msgId = 9, mtu = MTU)
        val reassembler = Reassembler()

        // On perd le dernier fragment.
        frames.dropLast(1).forEach { assertNull(reassembler.accept(it)) }
        assertEquals(1, reassembler.pendingCount())
    }

    @Test
    fun `un message vide fait une trame vide`() {
        assertContentEquals(ByteArray(0), roundTrip(ByteArray(0)) { it })
    }

    @Test
    fun `deux expediteurs avec le meme msgId ne se melangent pas`() {
        val fromAlice = Random(6).nextBytes(400)
        val fromCarol = Random(7).nextBytes(400)
        val carol = NodeId(0x0C0C0C0C)

        val a = Fragmenter.fragment(fromAlice, ALICE, BOB, msgId = 77, mtu = MTU)
        val c = Fragmenter.fragment(fromCarol, carol, BOB, msgId = 77, mtu = MTU)

        val reassembler = Reassembler()
        val results = mutableListOf<ByteArray>()
        // Entrelacé, comme sur un canal partagé.
        for ((fa, fc) in a.zip(c)) {
            reassembler.accept(fa)?.let { results += it }
            reassembler.accept(fc)?.let { results += it }
        }

        assertEquals(2, results.size)
        assertContentEquals(fromAlice, results[0])
        assertContentEquals(fromCarol, results[1])
    }

    @Test
    fun `les fragments partiels expirent`() {
        var now = 0L
        val reassembler = Reassembler(ttlMs = 1000, clock = { now })
        val frames = Fragmenter.fragment(Random(8).nextBytes(400), ALICE, BOB, 1, MTU)

        reassembler.accept(frames[0])
        assertEquals(1, reassembler.pendingCount())

        now = 2000
        // Toute trame ultérieure déclenche le nettoyage.
        reassembler.accept(
            LoraFrame(
                flags = 0, srcNode = BOB, dstNode = ALICE, msgId = 2,
                fragIdx = 0, fragCnt = 2, payload = ByteArray(1),
            ),
        )
        assertEquals(1, reassembler.pendingCount()) // l'ancien évincé, le nouveau en attente
    }

    @Test
    fun `un gros message reste sous la limite de fragments`() {
        val payload = Random(9).nextBytes(LoraFrame.usablePayload(MTU) * 255)
        val frames = Fragmenter.fragment(payload, ALICE, BOB, 1, MTU)
        assertEquals(255, frames.size)
        assertNotNull(roundTrip(payload) { it })
    }
}
