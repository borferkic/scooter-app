package dev.boris.scooter.protocol

/**
 * Formato de trama del scooter (familia HH-).
 *
 * Comando (app -> scooter):  A5 <longitud total> <código> <datos...> <suma>
 * Respuesta (scooter -> app): 5A <longitud total> <código> <datos...> <suma>
 *
 * <longitud total> cuenta todos los bytes, incluida la suma final.
 * <suma> = suma de todos los bytes anteriores, módulo 256.
 */
object Frame {
    const val HEADER_COMMAND: Byte = 0xA5.toByte()
    const val HEADER_RESPONSE: Byte = 0x5A.toByte()

    /** Construye una trama de comando completa, con longitud y suma. */
    fun command(code: Int, vararg data: Int): ByteArray {
        require(code in 0..0xFF) { "Código fuera de rango: $code" }
        data.forEach { require(it in 0..0xFF) { "Byte fuera de rango: $it" } }
        val length = 3 + data.size + 1
        val body = ByteArray(length - 1)
        body[0] = HEADER_COMMAND
        body[1] = length.toByte()
        body[2] = code.toByte()
        data.forEachIndexed { i, b -> body[3 + i] = b.toByte() }
        return body + checksum(body)
    }

    fun checksum(bytes: ByteArray): Byte {
        var sum = 0
        for (b in bytes) sum += b.toInt() and 0xFF
        return (sum and 0xFF).toByte()
    }

    /**
     * Valida una respuesta recibida. Devuelve null si no tiene la forma esperada.
     * Si la suma no cuadra se marca, pero no se descarta: la app original no la
     * comprobaba y aún no sabemos si el firmware la calcula siempre.
     */
    fun parseResponse(bytes: ByteArray): RawResponse? {
        if (bytes.size < 3 || bytes[0] != HEADER_RESPONSE) return null
        val declared = bytes[1].toInt() and 0xFF
        val code = bytes[2].toInt() and 0xFF
        val hasChecksum = declared == bytes.size && bytes.size >= 4
        val checksumOk = hasChecksum &&
            checksum(bytes.copyOfRange(0, bytes.size - 1)) == bytes.last()
        val dataEnd = if (hasChecksum) bytes.size - 1 else bytes.size
        return RawResponse(
            code = code,
            data = bytes.copyOfRange(3, dataEnd),
            checksumOk = checksumOk,
            raw = bytes.copyOf(),
        )
    }
}

class RawResponse(
    val code: Int,
    val data: ByteArray,
    val checksumOk: Boolean,
    val raw: ByteArray,
) {
    fun u8(index: Int): Int = data[index].toInt() and 0xFF
    fun u16(index: Int): Int = (u8(index) shl 8) or u8(index + 1)
    fun hex(): String = raw.toHex()
}

fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
