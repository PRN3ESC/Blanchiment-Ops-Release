package ops.asn.transport.lora

import ops.asn.model.NodeId

/**
 * Trame LoRa ASN — format binaire compact.
 *
 * Chaque octet compte : le payload utile d'un paquet SX1262 tourne autour de
 * 200–230 octets une fois les entêtes radio déduits. L'entête ASN est donc
 * réduit à 15 octets :
 *
 * ```
 *  0        ver:4b | flags:4b
 *  1..4     srcNode  (uint32, big-endian)
 *  5..8     dstNode  (uint32, big-endian)
 *  9..10    msgId    (uint16)
 * 11        fragIdx  (uint8)
 * 12        fragCnt  (uint8)
 * 13..n     payload
 * n+1..n+2  crc16    (CRC-16/CCITT-FALSE sur les octets 0..n)
 * ```
 */
data class LoraFrame(
    val version: Int = VERSION,
    val flags: Int,
    val srcNode: NodeId,
    val dstNode: NodeId,
    val msgId: Int,
    val fragIdx: Int,
    val fragCnt: Int,
    val payload: ByteArray,
) {
    init {
        require(version in 0..0x0F) { "version sur 4 bits" }
        require(flags in 0..0x0F) { "flags sur 4 bits" }
        require(msgId in 0..0xFFFF) { "msgId sur 16 bits" }
        require(fragCnt in 1..MAX_FRAGMENTS) { "fragCnt hors bornes : $fragCnt" }
        require(fragIdx in 0 until fragCnt) { "fragIdx $fragIdx hors de [0,$fragCnt[" }
    }

    val isFirst: Boolean get() = fragIdx == 0
    val isLast: Boolean get() = fragIdx == fragCnt - 1
    val ackRequested: Boolean get() = flags and FLAG_ACK_REQ != 0

    fun encode(): ByteArray {
        val out = ByteArray(HEADER_SIZE + payload.size + CRC_SIZE)
        out[0] = ((version shl 4) or flags).toByte()
        writeInt(out, 1, srcNode.value)
        writeInt(out, 5, dstNode.value)
        out[9] = (msgId ushr 8).toByte()
        out[10] = msgId.toByte()
        out[11] = fragIdx.toByte()
        out[12] = fragCnt.toByte()
        payload.copyInto(out, HEADER_SIZE)

        val crc = crc16(out, 0, HEADER_SIZE + payload.size)
        out[out.size - 2] = (crc ushr 8).toByte()
        out[out.size - 1] = crc.toByte()
        return out
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LoraFrame) return false
        return version == other.version && flags == other.flags &&
            srcNode == other.srcNode && dstNode == other.dstNode &&
            msgId == other.msgId && fragIdx == other.fragIdx &&
            fragCnt == other.fragCnt && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var r = version
        r = 31 * r + flags
        r = 31 * r + srcNode.value
        r = 31 * r + dstNode.value
        r = 31 * r + msgId
        r = 31 * r + fragIdx
        r = 31 * r + fragCnt
        r = 31 * r + payload.contentHashCode()
        return r
    }

    companion object {
        const val VERSION = 1
        const val HEADER_SIZE = 13
        const val CRC_SIZE = 2
        const val MAX_FRAGMENTS = 255

        const val FLAG_ACK_REQ = 0x1
        const val FLAG_IS_ACK = 0x2

        /**
         * Payload utile par trame pour un MTU radio donné.
         * Ex. MTU 222 ⇒ 207 octets utiles.
         */
        fun usablePayload(mtu: Int): Int = mtu - HEADER_SIZE - CRC_SIZE

        fun decode(raw: ByteArray): DecodeResult {
            if (raw.size < HEADER_SIZE + CRC_SIZE) {
                return DecodeResult.Malformed("trame trop courte : ${raw.size} octets")
            }
            val bodyEnd = raw.size - CRC_SIZE
            val expected = ((raw[bodyEnd].toInt() and 0xFF) shl 8) or (raw[bodyEnd + 1].toInt() and 0xFF)
            val actual = crc16(raw, 0, bodyEnd)
            if (expected != actual) {
                return DecodeResult.CrcError(expected, actual)
            }

            val ver = (raw[0].toInt() and 0xFF) ushr 4
            val flags = raw[0].toInt() and 0x0F
            val fragCnt = raw[12].toInt() and 0xFF
            val fragIdx = raw[11].toInt() and 0xFF
            if (fragCnt == 0 || fragIdx >= fragCnt) {
                return DecodeResult.Malformed("fragmentation incohérente : idx=$fragIdx cnt=$fragCnt")
            }

            return DecodeResult.Ok(
                LoraFrame(
                    version = ver,
                    flags = flags,
                    srcNode = NodeId(readInt(raw, 1)),
                    dstNode = NodeId(readInt(raw, 5)),
                    msgId = ((raw[9].toInt() and 0xFF) shl 8) or (raw[10].toInt() and 0xFF),
                    fragIdx = fragIdx,
                    fragCnt = fragCnt,
                    payload = raw.copyOfRange(HEADER_SIZE, bodyEnd),
                ),
            )
        }

        private fun writeInt(dst: ByteArray, off: Int, v: Int) {
            dst[off] = (v ushr 24).toByte()
            dst[off + 1] = (v ushr 16).toByte()
            dst[off + 2] = (v ushr 8).toByte()
            dst[off + 3] = v.toByte()
        }

        private fun readInt(src: ByteArray, off: Int): Int =
            ((src[off].toInt() and 0xFF) shl 24) or
                ((src[off + 1].toInt() and 0xFF) shl 16) or
                ((src[off + 2].toInt() and 0xFF) shl 8) or
                (src[off + 3].toInt() and 0xFF)

        /** CRC-16/CCITT-FALSE : poly 0x1021, init 0xFFFF. Trivial à refaire côté firmware. */
        internal fun crc16(data: ByteArray, from: Int, to: Int): Int {
            var crc = 0xFFFF
            for (i in from until to) {
                crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
                repeat(8) {
                    crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1
                    crc = crc and 0xFFFF
                }
            }
            return crc
        }
    }
}

sealed interface DecodeResult {
    data class Ok(val frame: LoraFrame) : DecodeResult
    data class CrcError(val expected: Int, val actual: Int) : DecodeResult
    data class Malformed(val reason: String) : DecodeResult
}
