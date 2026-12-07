package dev.boris.scooter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.boris.scooter.R
import dev.boris.scooter.ble.ConnectionState
import dev.boris.scooter.data.ScooterRepository

/** Velocidad máxima de cada marcha según el firmware (verificado el 6/12/2026). */
private val GEAR_LIMITS = listOf(10f, 20f, 30f, 6f)

@Composable
fun DiagnosticsScreen(repo: ScooterRepository, onExportLog: () -> Unit) {
    val state by repo.connection.state.collectAsStateWithLifecycle()
    val status by repo.status.collectAsStateWithLifecycle()
    val latency by repo.connection.latencyMs.collectAsStateWithLifecycle()
    val rssi by repo.rssi.collectAsStateWithLifecycle()
    val reconnections by repo.connection.reconnections.collectAsStateWithLifecycle()
    val test by repo.speedTest.collectAsStateWithLifecycle()
    val selfTest by repo.selfTest.collectAsStateWithLifecycle()
    val log by repo.connection.diagnostics.collectAsStateWithLifecycle()
    val lightTest by repo.lightTest.collectAsStateWithLifecycle()
    val ready = state == ConnectionState.Ready

    // Estado de la conexión
    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.diag_title), background = Bz.panel) {
        val (text, color) = stateLabel(state, false)
        T(text, color = color)
        val unknown = status?.unknownByte
        T(stringResource(R.string.unknown_byte, unknown?.let { "%02X".format(it) } ?: "--"), color = Bz.label, size = 11)
    }

    // Test de velocidad por marcha
    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.speed_test_title)) {
        val labels = listOf(R.string.gear_eco, R.string.gear_d, R.string.gear_s, R.string.gear_walk)
        labels.forEachIndexed { gear, label ->
            val measured = test.maxByGear[gear]
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                T(stringResource(label), Modifier.width(64.dp), size = 12)
                Box(Modifier.weight(1f).height(8.dp).background(Bz.lighter)) {
                    val frac = ((measured ?: 0f) / GEAR_LIMITS[gear]).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxWidth(frac).height(8.dp).background(if (gear == status?.gear) Bz.magenta else Bz.accent))
                }
                T(measured?.let { "%.1f".format(it) } ?: "--", Modifier.width(44.dp), size = 12, textAlign = TextAlign.End)
            }
        }
        T(stringResource(R.string.limits_fixed), color = Bz.label, size = 10)
        if (test.running) {
            T(stringResource(R.string.speed_test_hint), color = Bz.label, size = 10)
            BoxButton(stringResource(R.string.speed_test_stop), Modifier.fillMaxWidth(), minHeight = 44.dp,
                color = Bz.orange, borderColor = Bz.orange, onClick = repo::stopSpeedTest)
        } else {
            BoxButton(stringResource(R.string.speed_test_start), Modifier.fillMaxWidth(), minHeight = 44.dp,
                color = Bz.accent, borderColor = Bz.accent, enabled = ready, onClick = repo::startSpeedTest)
        }
    }

    // Métricas
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric(stringResource(R.string.latency), latency?.let { stringResource(R.string.ms_value, it.toInt()) } ?: "--",
            if ((latency ?: 0L) < 300) Bz.accent else Bz.orange, Modifier.weight(1f))
        Metric(stringResource(R.string.signal), rssi?.let { stringResource(R.string.dbm_value, it) } ?: "--",
            if ((rssi ?: -100) > -75) Bz.accent else Bz.orange, Modifier.weight(1f))
        Metric(stringResource(R.string.reconnections), reconnections.toString(), Bz.fg, Modifier.weight(1f))
    }

    // Test de la luz trasera: la app cambia el modo de luz y tú marcas lo que ves.
    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.light_test_title)) {
        lightTest.steps.forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val mark = when (step.seen) { true -> "✓ "; false -> "✗ "; null -> "… " }
                T(mark, color = when (step.seen) { true -> Bz.accent; false -> Bz.red; null -> Bz.orange }, size = 12)
                Column {
                    T(stringResource(R.string.light_step, i + 1, step.mode), size = 12)
                    T(stringResource(if (step.acked) R.string.light_ack_ok else R.string.light_ack_missing),
                        color = if (step.acked) Bz.label else Bz.red, size = 10)
                }
            }
        }
        val waiting = lightTest.running && lightTest.steps.lastOrNull()?.seen == null && lightTest.steps.isNotEmpty()
        if (waiting) {
            T(stringResource(R.string.light_test_hint), color = Bz.label, size = 10)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BoxButton(stringResource(R.string.light_seen_yes), Modifier.weight(1f), minHeight = 44.dp,
                    color = Bz.accent, borderColor = Bz.accent) { repo.markLightSeen(true) }
                BoxButton(stringResource(R.string.light_seen_no), Modifier.weight(1f), minHeight = 44.dp,
                    color = Bz.red, borderColor = Bz.red) { repo.markLightSeen(false) }
            }
        } else if (!lightTest.running) {
            if (lightTest.steps.isNotEmpty()) T(stringResource(R.string.light_step_restore), color = Bz.label, size = 10)
            BoxButton(stringResource(R.string.light_test_run), Modifier.fillMaxWidth(), minHeight = 44.dp,
                color = Bz.orange, borderColor = Bz.orange, enabled = ready) { repo.startLightTest() }
        }
    }

    // Autodiagnóstico (solo lee, no cambia nada del scooter)
    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.selftest_title)) {
        selfTest.forEach { item ->
            Row {
                T(if (item.ok) "✓ " else "✗ ", color = if (item.ok) Bz.accent else Bz.red, size = 12)
                T(stringResource(item.label), size = 12)
            }
        }
        BoxButton(stringResource(R.string.selftest_run), Modifier.fillMaxWidth(), minHeight = 44.dp, enabled = ready) { repo.runSelfTest() }
    }

    // Tramas en vivo
    Panel(Modifier.fillMaxWidth(), background = Bz.panel) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            T(stringResource(R.string.log_title), color = Bz.label, size = 11)
            T(stringResource(R.string.export), Modifier.clickable(enabled = log.isNotEmpty(), onClick = onExportLog), color = Bz.accent, size = 11)
        }
        T(log.takeLast(14).joinToString("\n"), size = 10)
    }
}

@Composable
private fun Metric(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Panel(modifier, title = label, padding = 8.dp) {
        T(value, color = color, size = 14, bold = true, digits = true)
    }
}
