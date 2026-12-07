package dev.boris.scooter.ble

import dev.boris.scooter.protocol.Commands
import dev.boris.scooter.protocol.ScooterResponse
import dev.boris.scooter.protocol.ScooterStatus
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

sealed interface LockResult {
    data object Done : LockResult
    /**
     * Tu scooter se apaga del todo al quedar bloqueado (comprobado el 6/12/2026),
     * así que perder la conexión justo después de bloquear cuenta como éxito.
     */
    data object LockedAndPoweredOff : LockResult
    /** No se bloquea con el scooter en marcha: sería peligroso. */
    data object RefusedWhileMoving : LockResult
    data object NotConnected : LockResult
    /** El scooter no confirmó el cambio tras todos los intentos. */
    data class NotConfirmed(val lastLocked: Boolean?) : LockResult
}

/**
 * Función 2: bloquear y desbloquear CON confirmación.
 * La app original mandaba la orden y no comprobaba nada. Aquí:
 * 1. Lee el estado. Si ya está como queremos, termina.
 * 2. Si se pide bloquear y la velocidad es mayor que 0, se niega.
 * 3. Envía la orden y vuelve a leer el estado hasta ver el bit de bloqueo
 *    (byte 12, bit 7) con el valor pedido. Hasta 3 intentos.
 */
class LockController(private val connection: ScooterConnection) {

    suspend fun setLocked(locked: Boolean): LockResult {
        if (connection.state.value != ConnectionState.Ready) return LockResult.NotConnected
        var last = readStatus()
        if (last?.locked == locked) return LockResult.Done
        if (locked && (last?.speedKmh ?: 0f) > 0f) return LockResult.RefusedWhileMoving

        repeat(MAX_ATTEMPTS) {
            if (!connection.send(Commands.lock(locked))) {
                return LockResult.NotConnected
            }
            repeat(CHECKS_PER_ATTEMPT) {
                last = readStatus()
                if (last?.locked == locked) {
                    // Al bloquear, el scooter se apagará: cerramos nosotros para no reconectar en bucle.
                    return if (locked) poweredOff() else LockResult.Done
                }
                if (locked && connection.state.value != ConnectionState.Ready) return poweredOff()
            }
        }
        return LockResult.NotConfirmed(last?.locked)
    }

    private fun poweredOff(): LockResult {
        connection.disconnect()
        return LockResult.LockedAndPoweredOff
    }

    /** Se suscribe a las respuestas ANTES de enviar, para no perder la del estado. */
    private suspend fun readStatus(): ScooterStatus? = coroutineScope {
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(STATUS_TIMEOUT_MS) {
                connection.responses.filterIsInstance<ScooterResponse.Status>().first().status
            }
        }
        if (!connection.send(Commands.requestStatus())) { waiter.cancel(); return@coroutineScope null }
        waiter.await()
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val CHECKS_PER_ATTEMPT = 3
        const val STATUS_TIMEOUT_MS = 700L
    }
}
