package dev.boris.scooter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.boris.scooter.R
import dev.boris.scooter.ble.ConnectionState
import dev.boris.scooter.data.ScooterRepository
import dev.boris.scooter.protocol.Commands
import dev.boris.scooter.protocol.ScooterStatus

@Composable
fun MainScreen(repo: ScooterRepository, permissionsGranted: Boolean, onRequestPermissions: () -> Unit) {
    val state by repo.connection.state.collectAsStateWithLifecycle()
    val status by repo.status.collectAsStateWithLifecycle()
    val pending by repo.pending.collectAsStateWithLifecycle()
    val scanning by repo.scanning.collectAsStateWithLifecycle()

    val current = status
    when {
        !permissionsGranted -> Panel(title = stringResource(R.string.connect_title)) {
            T(stringResource(R.string.permission_needed), size = 12)
            BoxButton(stringResource(R.string.grant), Modifier.fillMaxWidth(), color = Bz.accent, borderColor = Bz.accent, onClick = onRequestPermissions)
        }
        state == ConnectionState.Ready && current != null -> Dashboard(repo, current, pending)
        else -> ConnectPanel(repo, busy = scanning || state !is ConnectionState.Idle && state !is ConnectionState.WrongPin && state !is ConnectionState.Failed)
    }
}

@Composable
private fun ConnectPanel(repo: ScooterRepository, busy: Boolean) {
    val saved = remember { repo.pinStore.load() }
    var pin by remember { mutableStateOf(saved ?: "") }
    var rememberPin by remember { mutableStateOf(saved != null) }
    val btOn = remember(busy) { repo.bluetoothEnabled() }

    Panel(title = stringResource(R.string.connect_title), background = Bz.panel) {
        T(stringResource(R.string.pin_label), color = Bz.label, size = 11)
        BasicTextField(
            value = pin,
            onValueChange = { v -> if (v.length <= 6 && v.all { it.isDigit() }) pin = v },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            textStyle = TextStyle(color = Bz.fg, fontFamily = Bz.mono, fontSize = 22.sp),
            cursorBrush = SolidColor(Bz.accent),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Bz.border)
                .background(Bz.bg)
                .padding(12.dp),
        )
        T(stringResource(R.string.pin_hint), color = Bz.label, size = 10)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = !busy) { rememberPin = !rememberPin }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T(if (rememberPin) "[x] " else "[ ] ", color = if (rememberPin) Bz.accent else Bz.label)
            T(stringResource(R.string.remember_pin), size = 12)
        }
        if (!btOn) T(stringResource(R.string.bt_off), color = Bz.orange, size = 12)
        if (busy) {
            BoxButton(stringResource(R.string.disconnect), Modifier.fillMaxWidth(), onClick = repo::disconnect)
        } else {
            BoxButton(
                stringResource(R.string.connect), Modifier.fillMaxWidth(),
                color = Bz.accent, borderColor = Bz.accent,
                enabled = btOn && Commands.isValidPin(pin),
            ) { repo.connect(pin, rememberPin) }
        }
        if (saved != null && !busy) {
            BoxButton(stringResource(R.string.forget_pin), Modifier.fillMaxWidth(), minHeight = 44.dp) {
                repo.pinStore.clear(); pin = ""; rememberPin = false
            }
        }
    }
}

@Composable
private fun Dashboard(repo: ScooterRepository, s: ScooterStatus, pending: Int?) {
    val busy = pending != null

    // Velocidad
    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.speed), background = Bz.panel, padding = 16.dp) {
        Row(verticalAlignment = Alignment.Bottom) {
            // Orbitron a 96 sp: "99.9" cabe con el "km/h" al lado (máximo considerado).
            T("%.1f".format(s.speedKmh.coerceAtMost(99.9f)), size = 96, bold = true, digits = true)
            T(" " + stringResource(R.string.speed_unit), Modifier.padding(bottom = 14.dp), color = Bz.label, size = 16)
        }
        // Línea de estado como en el boceto: marcha y máximo a la izquierda, bloqueo a la derecha.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val gearNames = listOf(R.string.gear_eco, R.string.gear_d, R.string.gear_s, R.string.gear_walk)
            val gearMax = listOf(10, 20, 30, 6)
            val g = s.gear.coerceIn(0, 3)
            T(stringResource(R.string.gear_line, stringResource(gearNames[g]), gearMax[g]), color = Bz.magenta, size = 13)
            T(stringResource(if (s.locked) R.string.status_locked else R.string.status_unlocked),
                color = if (s.locked) Bz.red else Bz.accent, size = 13)
        }
    }

    // Datos
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(Modifier.weight(1f), title = stringResource(R.string.battery)) {
            BigValue("${s.batteryPercent}", "%", batteryColor(s.batteryPercent))
            Box(Modifier.fillMaxWidth().height(4.dp).background(Bz.lighter)) {
                Box(Modifier.fillMaxWidth(s.batteryPercent.coerceIn(0, 100) / 100f).height(4.dp).background(batteryColor(s.batteryPercent)))
            }
        }
        Panel(Modifier.weight(1f), title = stringResource(R.string.trip)) {
            BigValue("%.1f".format(s.tripKm), "km")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(Modifier.weight(1f), title = stringResource(R.string.total)) {
            BigValue("%.1f".format(s.totalKm), "km")
        }
        Panel(Modifier.weight(1f), title = stringResource(R.string.ride_time)) {
            BigValue(formatTime(s.tripSeconds), null)
        }
    }

    // Controles
    val on = stringResource(R.string.on)
    val off = stringResource(R.string.off)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (s.locked) {
            BoxButton(stringResource(R.string.unlock), Modifier.weight(1f), hint = stringResource(R.string.unlock_hint),
                color = Bz.accent, borderColor = Bz.accent, enabled = !busy, minHeight = 64.dp) { repo.setLocked(false) }
        } else {
            BoxButton(stringResource(R.string.lock), Modifier.weight(1f), hint = stringResource(R.string.lock_hint),
                color = Bz.red, borderColor = Bz.red, enabled = !busy, minHeight = 64.dp) { repo.setLocked(true) }
        }
        Toggle(stringResource(R.string.light), s.lightOn, pending == Commands.CODE_LIGHT, busy, Bz.orange, on, off, Modifier.weight(1f), repo::toggleLight)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Toggle(stringResource(R.string.autopilot), s.cruise, pending == Commands.CODE_CRUISE, busy, Bz.cyan, on, off, Modifier.weight(1f), repo::toggleAutopilot)
        Toggle(stringResource(R.string.assist), s.assist, pending == Commands.CODE_ASSIST, busy, Bz.cyan, on, off, Modifier.weight(1f), repo::toggleAssist)
    }

    // Marchas: ECO / D / S en la primera línea, PEATÓN en la segunda.
    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.gear_title), padding = 8.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GearButton(stringResource(R.string.gear_eco), "10", s.gear == 0, busy, Modifier.weight(1f)) { repo.setGear(0) }
            GearButton(stringResource(R.string.gear_d), "20", s.gear == 1, busy, Modifier.weight(1f)) { repo.setGear(1) }
            GearButton(stringResource(R.string.gear_s), "30", s.gear == 2, busy, Modifier.weight(1f)) { repo.setGear(2) }
        }
        GearButton(stringResource(R.string.gear_walk), "6 km/h", s.gear == 3, busy, Modifier.fillMaxWidth(), inline = true) { repo.setGear(3) }
    }

    DisconnectButton(repo, enabled = !busy)
}

/** Número grande en Orbitron (28 sp: caben 9999.9 km) con la unidad pequeña al lado. */
@Composable
private fun BigValue(value: String, unit: String?, color: Color = Bz.fg) {
    Row(verticalAlignment = Alignment.Bottom) {
        T(value, size = 28, bold = true, color = color, digits = true)
        if (unit != null) T(" $unit", Modifier.padding(bottom = 3.dp), color = Bz.label, size = 12)
    }
}

/** [ desconectar ] en rojo; pide confirmación antes de cortar la conexión. */
@Composable
fun DisconnectButton(repo: ScooterRepository, enabled: Boolean = true) {
    var confirm by remember { mutableStateOf(false) }
    BoxButton(
        stringResource(R.string.disconnect), Modifier.fillMaxWidth(), minHeight = 44.dp,
        color = Bz.red, borderColor = Bz.red, enabled = enabled,
    ) { confirm = true }
    if (confirm) {
        Dialog(onDismissRequest = { confirm = false }) {
            Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.disconnect_title), background = Bz.panel, borderColor = Bz.red, padding = 16.dp) {
                T(stringResource(R.string.disconnect_question), size = 14)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoxButton(stringResource(R.string.cancel), Modifier.weight(1f), minHeight = 48.dp) { confirm = false }
                    BoxButton(stringResource(R.string.disconnect), Modifier.weight(1f), minHeight = 48.dp,
                        borderColor = Bz.red, filled = true) { confirm = false; repo.disconnect() }
                }
            }
        }
    }
}

@Composable
private fun Toggle(
    label: String, active: Boolean, waiting: Boolean, busy: Boolean, color: Color,
    on: String, off: String, modifier: Modifier, onClick: () -> Unit,
) {
    BoxButton(
        "$label ${if (active) on else off}", modifier,
        hint = if (waiting) stringResource(R.string.waiting) else if (active) stringResource(R.string.confirmed) else null,
        color = if (active) color else Bz.fg,
        borderColor = if (active) color else Bz.border,
        enabled = !busy, minHeight = 64.dp, onClick = onClick,
    )
}

@Composable
private fun GearButton(
    label: String, max: String, selected: Boolean, busy: Boolean, modifier: Modifier,
    inline: Boolean = false, onClick: () -> Unit,
) {
    val fg = if (selected) Bz.darker else Bz.fg
    val sub = if (selected) Bz.darker else Bz.label
    val content: @Composable () -> Unit = {
        T(label, color = fg, size = 13, bold = selected)
        T(if (inline) "  $max" else max, color = sub, size = 10)
    }
    val base = modifier
        .defaultMinSize(minHeight = if (inline) 40.dp else 48.dp)
        .border(1.dp, if (selected) Bz.magenta else Bz.border)
        .background(if (selected) Bz.magenta else Bz.bg)
        .clickable(enabled = !busy && !selected, onClick = onClick)
    if (inline) {
        Row(base, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { content() }
    } else {
        Column(base, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { content() }
    }
}

private fun batteryColor(p: Int): Color = when {
    p <= 15 -> Bz.red
    p <= 30 -> Bz.orange
    else -> Bz.accent
}

private fun formatTime(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
