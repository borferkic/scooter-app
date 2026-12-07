package dev.boris.scooter.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.boris.scooter.BuildConfig
import dev.boris.scooter.R
import dev.boris.scooter.data.ScooterRepository

@Composable
fun AboutScreen() {
    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.about_title), background = Bz.panel, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(
                painterResource(R.drawable.ic_borizilla), contentDescription = "borizilla os",
                modifier = Modifier.size(64.dp).border(1.dp, Bz.border),
            )
            T("Boris SdK", size = 24, bold = true)
        }
    }

    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.contact)) {
        // Los enlaces se abren en el navegador; la app en sí no tiene permiso de Internet.
        Link(R.drawable.ic_github, "github.com/borferkic", "https://github.com/borferkic")
        Link(R.drawable.ic_instagram, "@borissdk", "https://instagram.com/borissdk")
        Link(R.drawable.ic_linkedin, "beacons.ai/borissdk", "https://beacons.ai/borissdk")
    }

    Panel(Modifier.fillMaxWidth(), title = stringResource(R.string.app_section)) {
        T(stringResource(R.string.version, BuildConfig.VERSION_NAME), size = 12)
        T(stringResource(R.string.scooter_id, ScooterRepository.SCOOTER_NAME), size = 12)
        Row { T("✓ ", color = Bz.accent, size = 12); T(stringResource(R.string.only_bt), size = 12) }
        Row { T("✓ ", color = Bz.accent, size = 12); T(stringResource(R.string.languages), size = 12) }
        // Solo abre el navegador: la app no tiene permiso de Internet ni consulta nada por su cuenta.
        val context = LocalContext.current
        BoxButton(stringResource(R.string.check_updates), Modifier.fillMaxWidth(), minHeight = 44.dp,
            color = Bz.accent, borderColor = Bz.accent) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ScooterRepository.RELEASES_URL))) }
        }
        T(stringResource(R.string.check_updates_hint), color = Bz.label, size = 10)
    }
}

@Composable
private fun Link(icon: Int, text: String, url: String) {
    val context = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        T(text, size = 13)
    }
}
