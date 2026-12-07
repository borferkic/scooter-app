package dev.boris.scooter.protocol

/** Función 1: autenticación con el PIN. Las demás funciones se añaden al revisarlas. */
object Commands {
    const val CODE_PIN = 0x01
    const val CODE_CHANGE_PIN = 0x06
    const val CODE_LOCK = 0x02
    const val CODE_STATUS = 0x03

    /**
     * Envía el PIN: A5 0A 01 d1 d2 d3 d4 d5 d6 <suma>.
     * Cada dígito va como un byte 00..09.
     * Igual que la app original, un PIN de menos de 6 dígitos se rellena con ceros
     * por la derecha ("1234" -> 1 2 3 4 0 0). A diferencia de ella, rechaza PIN con
     * letras o con más de 6 dígitos en lugar de mandar una trama mal formada.
     */
    fun pin(pin: String): ByteArray = Frame.command(CODE_PIN, *digits(pin))

    fun changePin(oldPin: String, newPin: String): ByteArray =
        Frame.command(CODE_CHANGE_PIN, *digits(oldPin), *digits(newPin))

    /** Función 2: A5 05 02 01 = bloquear, A5 05 02 00 = desbloquear. */
    fun lock(locked: Boolean): ByteArray = Frame.command(CODE_LOCK, if (locked) 0x01 else 0x00)

    /** Pide el estado: A5 04 03 AC. */
    fun requestStatus(): ByteArray = Frame.command(CODE_STATUS)

    // Función 4. Formato A5 05 <código> <valor>, igual que la app original.
    const val CODE_LIGHT = 0x04
    const val CODE_GEAR = 0x05
    const val CODE_ASSIST = 0x07
    const val CODE_CRUISE = 0x08

    /** 0 = apagada, 1 = encendida, 2 = otro modo (la app original lo usa en el modelo "Box"). */
    fun light(mode: Int): ByteArray { require(mode in 0..2); return Frame.command(CODE_LIGHT, mode) }

    /** Marchas verificadas el 6/12/2026: 0 = eco (10), 1 = D (20), 2 = S (30), 3 = peatón (6 km/h). */
    fun gear(gear: Int): ByteArray { require(gear in 0..3); return Frame.command(CODE_GEAR, gear) }

    fun assist(on: Boolean): ByteArray = Frame.command(CODE_ASSIST, if (on) 1 else 0)
    fun cruise(on: Boolean): ByteArray = Frame.command(CODE_CRUISE, if (on) 1 else 0)

    fun isValidPin(pin: String): Boolean = pin.length in 1..6 && pin.all { it in '0'..'9' }

    private fun digits(pin: String): IntArray {
        require(isValidPin(pin)) { "El PIN debe tener de 1 a 6 dígitos" }
        val padded = pin.padEnd(6, '0')
        return IntArray(6) { padded[it] - '0' }
    }
}

sealed interface ScooterResponse {
    /** 5A 05 01 xx: 01 = PIN correcto, 00 = incorrecto. */
    data class PinResult(val accepted: Boolean) : ScooterResponse
    data class ChangePinResult(val accepted: Boolean) : ScooterResponse
    data class Status(val status: ScooterStatus) : ScooterResponse
    /** 5A 05 <código> <valor>: confirmación de luz, marcha, asistencia, autopiloto o bloqueo. */
    data class Ack(val code: Int, val value: Int) : ScooterResponse
    /** Cualquier otra trama: se conserva en bruto para la pantalla de diagnóstico. */
    data class Unknown(val response: RawResponse) : ScooterResponse

    companion object {
        private val ACK_CODES = setOf(
            Commands.CODE_LOCK, Commands.CODE_LIGHT, Commands.CODE_GEAR, Commands.CODE_ASSIST, Commands.CODE_CRUISE,
        )

        fun decode(bytes: ByteArray): ScooterResponse? {
            val r = Frame.parseResponse(bytes) ?: return null
            return when {
                r.code == Commands.CODE_PIN && r.data.isNotEmpty() -> PinResult(r.u8(0) == 0x01)
                r.code == Commands.CODE_CHANGE_PIN && r.data.isNotEmpty() -> ChangePinResult(r.u8(0) == 0x01)
                r.code == Commands.CODE_STATUS && r.data.size >= 10 -> Status(ScooterStatus.from(r))
                r.code in ACK_CODES && r.data.isNotEmpty() -> Ack(r.code, r.u8(0))
                else -> Unknown(r)
            }
        }
    }
}

/**
 * Trama de estado 5A 13 03 ... (verificada con tu scooter el 6/12/2026).
 * Índices sobre los datos, que empiezan en el byte 3 de la trama.
 */
data class ScooterStatus(
    val batteryPercent: Int,
    val speedKmh: Float,
    val totalKm: Float,
    val tripKm: Float,
    val tripSeconds: Int,
    val locked: Boolean,
    val miles: Boolean,
    val lightOn: Boolean,
    val assist: Boolean,
    /** Autopiloto (control de crucero): bit 2. */
    val cruise: Boolean,
    /** Bits 1-0 del byte de banderas: 0..3. La app original lo leía mal como 0, 1, 10, 11. */
    val gear: Int,
    val hasWalkMode: Boolean?,
    /** La trama de estado de este scooter usa suma + 5 (verificado el 6/12/2026). */
    val checksumOk: Boolean,
    /** Byte 10 de los datos, de significado desconocido. Se muestra en diagnóstico por si cambia con el calor. */
    val unknownByte: Int?,
) {
    companion object {
        fun from(r: RawResponse): ScooterStatus {
            val flags = r.u8(9)
            return ScooterStatus(
                batteryPercent = r.u8(0),
                speedKmh = r.u16(1) / 10f,
                totalKm = r.u16(3) / 10f,
                tripKm = r.u16(5) / 10f,
                tripSeconds = r.u16(7),
                locked = flags and 0x80 != 0,
                miles = flags and 0x40 != 0,
                lightOn = flags and 0x20 != 0,
                assist = flags and 0x08 != 0,
                cruise = flags and 0x04 != 0,
                gear = flags and 0x03,
                hasWalkMode = if (r.data.size > 13) r.u8(13) != 0xA1 else null,
                checksumOk = r.raw.size >= 4 &&
                    ((Frame.checksum(r.raw.copyOfRange(0, r.raw.size - 1)).toInt() + 5) and 0xFF) ==
                    (r.raw.last().toInt() and 0xFF),
                unknownByte = if (r.data.size > 10) r.u8(10) else null,
            )
        }
    }
}
