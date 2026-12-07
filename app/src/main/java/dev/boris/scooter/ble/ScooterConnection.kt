package dev.boris.scooter.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import dev.boris.scooter.protocol.Commands
import dev.boris.scooter.protocol.ScooterResponse
import dev.boris.scooter.protocol.toHex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** UUID sacados del APK original (clase ScooterStatus). */
object ScooterUuids {
    val WRITE_SERVICE: UUID = UUID.fromString("0000ffe5-0000-1000-8000-00805f9b34fb")
    val WRITE_CHAR: UUID = UUID.fromString("0000ffe9-0000-1000-8000-00805f9b34fb")
    val NOTIFY_SERVICE: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
    val NOTIFY_CHAR: UUID = UUID.fromString("0000ffe4-0000-1000-8000-00805f9b34fb")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Connecting : ConnectionState
    data object Authenticating : ConnectionState
    data object Ready : ConnectionState
    data class Reconnecting(val attempt: Int, val waitMs: Long) : ConnectionState
    data object WrongPin : ConnectionState
    data class Failed(val reason: String) : ConnectionState
}

/**
 * Conexión con el scooter. Corrige los fallos de la app original:
 * - Cola en serie: una operación GATT a la vez, cada una con tiempo límite.
 *   No hay contadores globales que acumulen retrasos.
 * - Reconexión automática con esperas crecientes (1, 2, 4, 8, 15, 15... s)
 *   cuando el enlace se pierde (p. ej. código 0x08, tiempo de espera).
 * - Tras reconectar, reenvía el PIN guardado en memoria sin pedírtelo otra vez.
 * - No descarta notificaciones repetidas.
 * - No escribe tramas ni PIN en el log del sistema.
 * - Mantiene viva la conexión pidiendo el estado cada segundo: tu scooter corta
 *   el enlace si pasa unos segundos sin recibir nada (comprobado el 6/12/2026).
 */
@SuppressLint("MissingPermission") // Los permisos BLUETOOTH_CONNECT/SCAN se piden en la UI antes de usar esta clase.
class ScooterConnection(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state

    private val _responses = MutableSharedFlow<ScooterResponse>(extraBufferCapacity = 64)
    val responses: SharedFlow<ScooterResponse> = _responses

    /** Últimas tramas en bruto, solo en memoria, para la pantalla de diagnóstico. */
    private val _diagnostics = MutableStateFlow<List<String>>(emptyList())
    val diagnostics: StateFlow<List<String>> = _diagnostics

    /** Tiempo entre pedir el estado y recibirlo, en ms. */
    private val _latencyMs = MutableStateFlow<Long?>(null)
    val latencyMs: StateFlow<Long?> = _latencyMs

    /** Reconexiones desde que se pulsó conectar. */
    private val _reconnections = MutableStateFlow(0)
    val reconnections: StateFlow<Int> = _reconnections

    private var statusSentAt = 0L
    private var rssiResult: CompletableDeferred<Int>? = null

    private var gatt: BluetoothGatt? = null
    private var address: String? = null
    private var pin: String? = null
    private var userWantsConnection = false
    private var reconnectJob: Job? = null
    private var attempt = 0
    private var keepAliveJob: Job? = null

    private val opMutex = Mutex()
    private var pendingOp: CompletableDeferred<Int>? = null
    private var pinResult: CompletableDeferred<Boolean>? = null

    fun connect(macAddress: String, pin: String) {
        require(Commands.isValidPin(pin)) { "El PIN debe tener de 1 a 6 dígitos" }
        this.address = macAddress
        this.pin = pin
        userWantsConnection = true
        attempt = 0
        _reconnections.value = 0
        openGatt()
    }

    fun disconnect() {
        userWantsConnection = false
        reconnectJob?.cancel()
        closeGatt()
        pin = null
        _state.value = ConnectionState.Idle
    }

    /** Envía una trama ya construida. Devuelve false si no se pudo escribir. */
    suspend fun send(frame: ByteArray): Boolean {
        val g = gatt ?: return false
        val ch = g.getService(ScooterUuids.WRITE_SERVICE)?.getCharacteristic(ScooterUuids.WRITE_CHAR)
            ?: return false
        log("TX", frame)
        if (frame.size > 2 && frame[2].toInt() == Commands.CODE_STATUS) statusSentAt = System.nanoTime()
        return runOp {
            g.writeCharacteristic(ch, frame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothGatt.GATT_SUCCESS
        } == BluetoothGatt.GATT_SUCCESS
    }

    /** Intensidad de la señal en dBm, o null si no se pudo leer. */
    suspend fun readRssi(): Int? = opMutex.withLock {
        // Dentro de la cola: Android solo admite una operación GATT a la vez.
        val g = gatt ?: return@withLock null
        val result = CompletableDeferred<Int>().also { rssiResult = it }
        if (!g.readRemoteRssi()) return@withLock null
        withTimeoutOrNull(OP_TIMEOUT_MS) { result.await() }
    }

    // --- Internos ---

    private fun openGatt() {
        val mac = address ?: return
        closeGatt()
        _state.value = ConnectionState.Connecting
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        val device = adapter.getRemoteDevice(mac)
        // autoConnect=false para el primer intento rápido; la reconexión la gestionamos nosotros.
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun startKeepAlive() {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (_state.value == ConnectionState.Ready) {
                delay(KEEP_ALIVE_MS)
                send(Commands.requestStatus()) // la respuesta llega por responses (función 3)
            }
        }
    }

    private fun closeGatt() {
        keepAliveJob?.cancel()
        pendingOp?.cancel()
        pinResult?.cancel()
        gatt?.close()
        gatt = null
    }

    private fun scheduleReconnect() {
        if (!userWantsConnection) return
        attempt++
        _reconnections.value++
        val waitMs = minOf(1000L shl minOf(attempt - 1, 3), 15_000L)
        _state.value = ConnectionState.Reconnecting(attempt, waitMs)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(waitMs)
            openGatt()
        }
    }

    private suspend fun setUpAfterConnect(g: BluetoothGatt) {
        g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        if (runOp { g.discoverServices() } != BluetoothGatt.GATT_SUCCESS) {
            g.disconnect(); return
        }
        val notifyChar = g.getService(ScooterUuids.NOTIFY_SERVICE)?.getCharacteristic(ScooterUuids.NOTIFY_CHAR)
        if (notifyChar == null) {
            userWantsConnection = false
            _state.value = ConnectionState.Failed("El scooter no expone el servicio esperado (ffe0/ffe4)")
            g.disconnect(); return
        }
        g.setCharacteristicNotification(notifyChar, true)
        val cccd = notifyChar.getDescriptor(ScooterUuids.CCCD)
        if (cccd != null) {
            runOp { g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS }
        }
        authenticate()
    }

    private suspend fun authenticate() {
        val p = pin ?: return
        _state.value = ConnectionState.Authenticating
        val result = CompletableDeferred<Boolean>().also { pinResult = it }
        if (!send(Commands.pin(p))) { gatt?.disconnect(); return }
        when (withTimeoutOrNull(5_000) { result.await() }) {
            true -> { attempt = 0; _state.value = ConnectionState.Ready; startKeepAlive() }
            false -> {
                // PIN incorrecto: no reintentamos solos para no bloquear el scooter.
                userWantsConnection = false
                this.pin = null
                _state.value = ConnectionState.WrongPin
                gatt?.disconnect()
            }
            null -> gatt?.disconnect() // Sin respuesta: se reconecta y reintenta.
        }
    }

    /**
     * Ejecuta una operación GATT y espera su callback. Una sola a la vez.
     * [start] devuelve true si Android aceptó la operación.
     */
    private suspend fun runOp(start: () -> Boolean): Int = opMutex.withLock {
        val done = CompletableDeferred<Int>().also { pendingOp = it }
        if (!start()) return@withLock -1
        withTimeoutOrNull(OP_TIMEOUT_MS) { done.await() } ?: -2
    }

    private fun completeOp(status: Int) {
        pendingOp?.complete(status)
    }

    private fun log(dir: String, bytes: ByteArray) {
        // El PIN se oculta también en el diagnóstico.
        val text = if (bytes.size > 2 && bytes[2].toInt() == Commands.CODE_PIN) "A5 0A 01 ** ** ** ** ** ** **"
        else bytes.toHex()
        _diagnostics.value = (_diagnostics.value + "$dir $text").takeLast(200)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g != gatt) return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> scope.launch { setUpAfterConnect(g) }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    closeGatt()
                    if (userWantsConnection) scheduleReconnect()
                    else if (_state.value !is ConnectionState.WrongPin && _state.value !is ConnectionState.Failed) {
                        _state.value = ConnectionState.Idle
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = completeOp(status)
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = completeOp(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = completeOp(status)
        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) rssiResult?.complete(rssi)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid != ScooterUuids.NOTIFY_CHAR) return
            log("RX", value)
            val response = ScooterResponse.decode(value) ?: return
            if (response is ScooterResponse.PinResult) pinResult?.complete(response.accepted)
            if (response is ScooterResponse.Status && statusSentAt != 0L) {
                _latencyMs.value = (System.nanoTime() - statusSentAt) / 1_000_000
            }
            _responses.tryEmit(response)
        }
    }

    private companion object {
        const val OP_TIMEOUT_MS = 3_000L
        const val KEEP_ALIVE_MS = 1_000L
    }
}
