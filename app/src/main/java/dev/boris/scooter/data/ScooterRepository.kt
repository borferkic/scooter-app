package dev.boris.scooter.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import dev.boris.scooter.R
import dev.boris.scooter.ble.ConnectionState
import dev.boris.scooter.ble.LockController
import dev.boris.scooter.ble.LockResult
import dev.boris.scooter.ble.ScooterConnection
import dev.boris.scooter.protocol.Commands
import dev.boris.scooter.protocol.ScooterResponse
import dev.boris.scooter.protocol.ScooterStatus
import dev.boris.scooter.service.ScooterService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Mensaje corto para el usuario, siempre traducido. */
data class UserMessage(@StringRes val text: Int, val id: Long = System.nanoTime())

data class SpeedTest(val running: Boolean = false, val maxByGear: Map<Int, Float> = emptyMap())

/** Un paso del test de la luz trasera: modo enviado, si el scooter lo confirmó y lo que vio Boris. */
data class LightStep(val mode: Int, val acked: Boolean, val seen: Boolean? = null)

data class LightTest(val running: Boolean = false, val steps: List<LightStep> = emptyList())

data class SelfTestItem(@StringRes val label: Int, val ok: Boolean)

/**
 * Punto único de acceso al scooter para la interfaz y el servicio.
 * Todo vive en memoria; lo único que se guarda es el PIN, y solo si lo pides.
 */
@SuppressLint("MissingPermission") // La UI pide BLUETOOTH_SCAN/CONNECT antes de llamar a connect().
class ScooterRepository(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val connection = ScooterConnection(context, scope)
    private val lockController = LockController(connection)
    val pinStore = PinStore(context)

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _message = MutableStateFlow<UserMessage?>(null)
    val message: StateFlow<UserMessage?> = _message

    /** Código de la orden que espera confirmación (luz, marcha...), o null. */
    private val _pending = MutableStateFlow<Int?>(null)
    val pending: StateFlow<Int?> = _pending

    private val _speedTest = MutableStateFlow(SpeedTest())
    val speedTest: StateFlow<SpeedTest> = _speedTest

    private val _rssi = MutableStateFlow<Int?>(null)
    val rssi: StateFlow<Int?> = _rssi

    private val _selfTest = MutableStateFlow<List<SelfTestItem>>(emptyList())
    val selfTest: StateFlow<List<SelfTestItem>> = _selfTest

    private val _lightTest = MutableStateFlow(LightTest())
    val lightTest: StateFlow<LightTest> = _lightTest
    private var lightBefore = 0

    private val _status = MutableStateFlow<ScooterStatus?>(null)
    val status: StateFlow<ScooterStatus?> = _status

    /** true mientras hay que mantener el servicio en primer plano. */
    val active: StateFlow<Boolean> = combine(scanning, connection.state) { scan, st ->
        scan || st !is ConnectionState.Idle && st !is ConnectionState.WrongPin && st !is ConnectionState.Failed
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private var rssiJob: Job? = null

    init {
        scope.launch {
            connection.responses.filterIsInstance<ScooterResponse.Status>().collect { r ->
                _status.value = r.status
                val test = _speedTest.value
                if (test.running) {
                    val best = test.maxByGear[r.status.gear] ?: 0f
                    if (r.status.speedKmh > best) {
                        _speedTest.value = test.copy(maxByGear = test.maxByGear + (r.status.gear to r.status.speedKmh))
                    }
                }
            }
        }
        scope.launch {
            connection.state.collect { st ->
                when (st) {
                    ConnectionState.Ready -> startRssiPolling()
                    ConnectionState.WrongPin -> { rssiJob?.cancel(); show(R.string.msg_wrong_pin) }
                    else -> rssiJob?.cancel()
                }
            }
        }
    }

    fun bluetoothEnabled(): Boolean =
        context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    /** Busca el scooter por su MAC unos segundos y conecta. */
    fun connect(pin: String, remember: Boolean) {
        if (!Commands.isValidPin(pin)) return
        if (remember) pinStore.save(pin) else pinStore.clear()
        _status.value = null
        _scanning.value = true
        context.startForegroundService(Intent(context, ScooterService::class.java))
        scope.launch {
            findScooter() // si no aparece se intenta igualmente: Android puede conocerlo de antes
            _scanning.value = false
            connection.connect(SCOOTER_MAC, pin)
        }
    }

    fun disconnect() {
        _scanning.value = false
        _lightTest.value = LightTest()
        connection.disconnect()
        _status.value = null
    }

    fun setLocked(locked: Boolean) = scope.launch {
        _pending.value = Commands.CODE_LOCK
        val result = lockController.setLocked(locked)
        _pending.value = null
        when (result) {
            LockResult.Done -> show(if (locked) R.string.msg_locked else R.string.msg_unlocked)
            LockResult.LockedAndPoweredOff -> { _status.value = null; show(R.string.msg_locked) }
            LockResult.RefusedWhileMoving -> show(R.string.msg_refused_moving)
            LockResult.NotConnected -> show(R.string.msg_not_connected)
            is LockResult.NotConfirmed -> show(R.string.msg_not_confirmed)
        }
    }

    fun toggleLight() = control(Commands.CODE_LIGHT) { Commands.light(if (it.lightOn) 0 else 1) }
    fun toggleAutopilot() = control(Commands.CODE_CRUISE) { Commands.cruise(!it.cruise) }
    fun toggleAssist() = control(Commands.CODE_ASSIST) { Commands.assist(!it.assist) }
    fun setGear(gear: Int) = control(Commands.CODE_GEAR) { Commands.gear(gear) }

    fun startSpeedTest() { _speedTest.value = SpeedTest(running = true) }
    fun stopSpeedTest() { _speedTest.value = _speedTest.value.copy(running = false) }

    fun runSelfTest() = scope.launch {
        val ready = connection.state.value == ConnectionState.Ready
        val st = if (ready) awaitStatus() else null
        val latency = connection.latencyMs.value
        val rssi = if (ready) connection.readRssi() else null
        _selfTest.value = listOf(
            SelfTestItem(R.string.check_pin, ready),
            SelfTestItem(R.string.check_status, st?.checksumOk == true),
            SelfTestItem(R.string.check_latency, latency != null && latency < 300),
            SelfTestItem(R.string.check_signal, rssi != null),
            SelfTestItem(R.string.check_walk, st?.hasWalkMode != false),
        )
    }

    /**
     * Test de la luz trasera: enciende la luz en modo 1 y luego en modo 2.
     * Tras cada paso, Boris marca si la luz trasera se ve encendida; al final
     * se deja la luz como estaba.
     */
    fun startLightTest() = scope.launch {
        if (connection.state.value != ConnectionState.Ready || _lightTest.value.running) return@launch
        lightBefore = if (_status.value?.lightOn == true) 1 else 0
        _lightTest.value = LightTest(running = true)
        runLightStep(LIGHT_TEST_MODES.first())
    }

    fun markLightSeen(seen: Boolean) = scope.launch {
        val test = _lightTest.value
        val last = test.steps.lastOrNull() ?: return@launch
        if (!test.running || last.seen != null) return@launch
        _lightTest.value = test.copy(steps = test.steps.dropLast(1) + last.copy(seen = seen))
        val next = LIGHT_TEST_MODES.getOrNull(test.steps.size)
        if (next != null) {
            runLightStep(next)
        } else {
            sendWithAck(Commands.CODE_LIGHT, Commands.light(lightBefore))
            _lightTest.value = _lightTest.value.copy(running = false)
        }
    }

    private suspend fun runLightStep(mode: Int) {
        val acked = sendWithAck(Commands.CODE_LIGHT, Commands.light(mode))
        _lightTest.value = _lightTest.value.copy(steps = _lightTest.value.steps + LightStep(mode, acked))
    }

    private suspend fun sendWithAck(code: Int, frame: ByteArray): Boolean = coroutineScope {
        val ack = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(ACK_TIMEOUT_MS) {
                connection.responses.filterIsInstance<ScooterResponse.Ack>().filter { it.code == code }.first()
            }
        }
        if (!connection.send(frame)) { ack.cancel(); return@coroutineScope false }
        ack.await() != null
    }

    fun logText(): String = connection.diagnostics.value.joinToString("\n")

    fun show(@StringRes text: Int) { _message.value = UserMessage(text) }
    fun clearMessage() { _message.value = null }

    // --- Internos ---

    /**
     * Envía una orden de control y espera la confirmación 5A 05 <código> ...
     * El estado (luz, marcha...) se actualiza con la siguiente lectura del keep-alive.
     */
    private fun control(code: Int, frame: (ScooterStatus) -> ByteArray) = scope.launch {
        val current = _status.value
        if (connection.state.value != ConnectionState.Ready || current == null) {
            show(R.string.msg_not_connected); return@launch
        }
        if (_pending.value != null) return@launch
        _pending.value = code
        val ack = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(ACK_TIMEOUT_MS) {
                connection.responses.filterIsInstance<ScooterResponse.Ack>().filter { it.code == code }.first()
            }
        }
        val sent = connection.send(frame(current))
        if (!sent) ack.cancel()
        if (!sent || ack.await() == null) show(R.string.msg_no_ack)
        awaitStatus()
        _pending.value = null
    }

    private suspend fun awaitStatus(): ScooterStatus? = withTimeoutOrNull(1_500) {
        connection.responses.filterIsInstance<ScooterResponse.Status>().first().status
    }

    private fun startRssiPolling() {
        rssiJob?.cancel()
        rssiJob = scope.launch {
            while (true) {
                _rssi.value = connection.readRssi()
                delay(3_000)
            }
        }
    }

    private suspend fun findScooter(): Boolean {
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
            ?: return false
        val found = CompletableDeferred<Boolean>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) { found.complete(true) }
            override fun onScanFailed(errorCode: Int) { found.complete(false) }
        }
        val filter = ScanFilter.Builder().setDeviceAddress(SCOOTER_MAC).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, callback)
        val ok = withTimeoutOrNull(SCAN_TIMEOUT_MS) { found.await() } ?: false
        scanner.stopScan(callback)
        return ok
    }

    companion object {
        /** Tu scooter. Se anuncia como "HH-DATE" o "DM-2509120001E7", por eso se identifica por MAC. */
        const val SCOOTER_MAC = "25:09:12:00:01:E7"
        const val SCOOTER_NAME = "DM-2509120001E7"
        private const val ACK_TIMEOUT_MS = 1_500L
        private const val SCAN_TIMEOUT_MS = 8_000L
        /** Modos de luz que acepta la orden A5 05 04 (0 apagada, 1 encendida, 2 otro modo). */
        private val LIGHT_TEST_MODES = listOf(1, 2)
        const val RELEASES_URL = "https://github.com/borferkic/scooter-app/releases/latest"
    }
}
