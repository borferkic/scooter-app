package dev.boris.scooter.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.boris.scooter.R
import dev.boris.scooter.ScooterApp
import dev.boris.scooter.ble.ConnectionState
import dev.boris.scooter.data.ScooterRepository

class MainActivity : ComponentActivity() {
    private val repo: ScooterRepository get() = (application as ScooterApp).repository

    private var permissionsGranted by mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshPermissions() }

    /** Guarda el log de tramas donde elijas (sin permiso de almacenamiento). */
    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { it.write(repo.logText().toByteArray()) }
                repo.show(R.string.msg_log_saved)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshPermissions()
        setContent {
            ScooterTheme {
                App(
                    repo = repo,
                    permissionsGranted = permissionsGranted,
                    onRequestPermissions = ::askPermissions,
                    onExportLog = { exportLauncher.launch("scooter-log.txt") },
                )
            }
        }
    }

    private fun askPermissions() = permissionLauncher.launch(PERMISSIONS)

    private fun refreshPermissions() {
        // POST_NOTIFICATIONS es opcional: sin él la conexión funciona igual, solo no se ve la notificación.
        permissionsGranted = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private companion object {
        val PERMISSIONS = arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }
}

@Composable
private fun App(
    repo: ScooterRepository,
    permissionsGranted: Boolean,
    onRequestPermissions: () -> Unit,
    onExportLog: () -> Unit,
) {
    var screen by rememberSaveable { mutableIntStateOf(0) }
    val state by repo.connection.state.collectAsStateWithLifecycle()
    val scanning by repo.scanning.collectAsStateWithLifecycle()
    val message by repo.message.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it.text, Toast.LENGTH_SHORT).show()
            repo.clearMessage()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bz.bg)
            .systemBarsPadding()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar(screen, state, scanning)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (screen) {
                0 -> MainScreen(repo, permissionsGranted, onRequestPermissions)
                1 -> DiagnosticsScreen(repo, onExportLog)
                else -> AboutScreen()
            }
        }
        NavBar(screen) { screen = it }
    }
}

/** Barra superior estilo Waybar: espacios de trabajo 1 2 3 y estado de la conexión. */
@Composable
private fun TopBar(screen: Int, state: ConnectionState, scanning: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (0..2).forEach { i ->
                if (i == screen) {
                    T("${i + 1}", Modifier.background(Bz.accent).padding(horizontal = 7.dp, vertical = 1.dp), color = Bz.darker, size = 12, bold = true)
                } else {
                    T("${i + 1}", Modifier.padding(horizontal = 4.dp, vertical = 1.dp), color = Bz.label, size = 12)
                }
            }
        }
        val (text, color) = stateLabel(state, scanning)
        T(text, color = color, size = 12)
    }
}

@Composable
fun stateLabel(state: ConnectionState, scanning: Boolean): Pair<String, Color> = when {
    scanning -> stringResource(R.string.state_scanning) to Bz.orange
    state is ConnectionState.Ready -> stringResource(R.string.state_ready) to Bz.accent
    state is ConnectionState.Connecting -> stringResource(R.string.state_connecting) to Bz.orange
    state is ConnectionState.Authenticating -> stringResource(R.string.state_auth) to Bz.orange
    state is ConnectionState.Reconnecting -> stringResource(R.string.state_reconnecting, state.attempt) to Bz.orange
    state is ConnectionState.WrongPin -> stringResource(R.string.state_wrong_pin) to Bz.red
    state is ConnectionState.Failed -> stringResource(R.string.state_failed) to Bz.red
    else -> stringResource(R.string.state_idle) to Bz.label
}

/** Menú inferior: tres botones grandes y cuadrados; el activo en verde. */
@Composable
private fun NavBar(screen: Int, onSelect: (Int) -> Unit) {
    val labels = listOf(R.string.nav_home, R.string.nav_diag, R.string.nav_about)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, label ->
            NavButton(stringResource(label), selected = i == screen, modifier = Modifier.weight(1f)) { onSelect(i) }
        }
    }
}
