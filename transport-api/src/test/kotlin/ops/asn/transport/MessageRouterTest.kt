package ops.asn.transport

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import ops.asn.model.AsnEnvelope
import ops.asn.model.EnvelopeType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private class FakeTransport(
    override val type: TransportType,
    private var available: Boolean,
) : Transport {
    override val maxPayloadBytes = 1024
    override fun isAvailable() = available
    override suspend fun send(packet: CipherPacket) = SendResult.Sent
    override val inbound: Flow<CipherPacket> = emptyFlow()
    fun setAvailable(v: Boolean) { available = v }
}

private fun envelope(type: EnvelopeType) = AsnEnvelope(
    type = type,
    timestampMs = 0,
    messageId = ByteArray(16),
    body = ByteArray(0),
)

class MessageRouterTest {

    private fun router(dataUp: Boolean, loraUp: Boolean): Triple<MessageRouter, FakeTransport, FakeTransport> {
        val data = FakeTransport(TransportType.DATA, dataUp)
        val lora = FakeTransport(TransportType.LORA, loraUp)
        return Triple(MessageRouter(data, lora), data, lora)
    }

    private fun assertRoutedTo(decision: RoutingDecision, vararg types: TransportType) {
        assertIs<RoutingDecision.Use>(decision)
        assertEquals(types.toList(), decision.transports.map { it.type })
    }

    @Test
    fun `en AUTO la data est preferee quand elle est disponible`() {
        val (r, _, _) = router(dataUp = true, loraUp = true)
        assertRoutedTo(r.route(envelope(EnvelopeType.TEXT)), TransportType.DATA)
    }

    @Test
    fun `en AUTO un texte bascule sur LoRa quand la data tombe`() {
        val (r, data, _) = router(dataUp = true, loraUp = true)
        data.setAvailable(false)
        assertRoutedTo(r.route(envelope(EnvelopeType.TEXT)), TransportType.LORA)
    }

    @Test
    fun `un media ne bascule jamais sur LoRa`() {
        val (r, _, _) = router(dataUp = false, loraUp = true)
        val decision = r.route(envelope(EnvelopeType.MEDIA_REF))
        assertIs<RoutingDecision.Unroutable>(decision)
        assertTrue(decision.reason.contains("data"))
    }

    @Test
    fun `un vocal ne bascule jamais sur LoRa`() {
        val (r, _, _) = router(dataUp = false, loraUp = true)
        assertIs<RoutingDecision.Unroutable>(r.route(envelope(EnvelopeType.VOICE)))
    }

    @Test
    fun `une position passe par LoRa comme par data`() {
        val (r, data, _) = router(dataUp = true, loraUp = true)
        data.setAvailable(false)
        assertRoutedTo(r.route(envelope(EnvelopeType.LOCATION)), TransportType.LORA)
    }

    @Test
    fun `LORA_ONLY ignore une data pourtant disponible`() {
        val (r, _, _) = router(dataUp = true, loraUp = true)
        assertRoutedTo(
            r.route(envelope(EnvelopeType.TEXT), ChannelPolicy.LORA_ONLY),
            TransportType.LORA,
        )
    }

    @Test
    fun `REDONDANT emet sur les deux canaux`() {
        val (r, _, _) = router(dataUp = true, loraUp = true)
        assertRoutedTo(
            r.route(envelope(EnvelopeType.TEXT), ChannelPolicy.REDUNDANT),
            TransportType.DATA,
            TransportType.LORA,
        )
    }

    @Test
    fun `aucun canal disponible rend le message non routable`() {
        val (r, _, _) = router(dataUp = false, loraUp = false)
        assertIs<RoutingDecision.Unroutable>(r.route(envelope(EnvelopeType.TEXT)))
    }

    @Test
    fun `DATA_ONLY echoue si la data est absente meme avec LoRa up`() {
        val (r, _, _) = router(dataUp = false, loraUp = true)
        assertIs<RoutingDecision.Unroutable>(
            r.route(envelope(EnvelopeType.TEXT), ChannelPolicy.DATA_ONLY),
        )
    }

    @Test
    fun `un appareil sans module LoRa fonctionne en data seule`() {
        val data = FakeTransport(TransportType.DATA, true)
        val r = MessageRouter(data = data, lora = null)
        assertRoutedTo(r.route(envelope(EnvelopeType.TEXT)), TransportType.DATA)
    }
}
