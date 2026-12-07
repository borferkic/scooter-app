package dev.boris.scooter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import dev.boris.scooter.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colores del tema borizilla (~/.config/omarchy/themes/borizilla/colors.toml). */
object Bz {
    val bg = Color(0xFF1E1437)
    val panel = Color(0xFF170F2B)
    val darker = Color(0xFF100A1F)
    val lighter = Color(0xFF2A1E4A)
    val border = Color(0xFF4A3D72)
    val fg = Color(0xFFD9D3EC)
    val label = Color(0xFF8A7FB0)
    val accent = Color(0xFF5DFF2E)
    val magenta = Color(0xFFC38AD9)
    val red = Color(0xFFE5675B)
    val orange = Color(0xFFE8935A)
    val cyan = Color(0xFF5FC4B4)
    val logo = Color(0xFFFF4FE0)
    val mono = FontFamily.Monospace
    /** Orbitron (SIL OFL 1.1), incluida en la app: solo para números. */
    val digits = FontFamily(
        Font(R.font.orbitron_medium, FontWeight.Medium),
        Font(R.font.orbitron_bold, FontWeight.Bold),
    )
}

@Composable
fun ScooterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Bz.bg, surface = Bz.panel, primary = Bz.accent, onPrimary = Bz.darker,
            onBackground = Bz.fg, onSurface = Bz.fg, error = Bz.red,
        ),
        typography = MaterialTheme.typography.copy(
            bodyMedium = TextStyle(fontFamily = Bz.mono, fontSize = 13.sp, color = Bz.fg),
        ),
        content = content,
    )
}

/** Texto monoespaciado; todo en la app usa esta fuente, como en Omarchy. */
@Composable
fun T(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Bz.fg,
    size: Int = 13,
    bold: Boolean = false,
    textAlign: androidx.compose.ui.text.style.TextAlign? = null,
    digits: Boolean = false,
) = Text(
    text, modifier, textAlign = textAlign,
    color = color, fontSize = size.sp, fontFamily = if (digits) Bz.digits else Bz.mono,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    lineHeight = (size * if (digits) 1.1f else 1.35f).sp,
)

/** Panel cuadrado con borde fino, sin esquinas redondeadas. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    title: String? = null,
    background: Color = Color.Transparent,
    borderColor: Color = Bz.border,
    padding: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier
        .border(1.dp, borderColor)
        .background(background)
        .padding(padding),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    if (title != null) T(title, color = Bz.label, size = 11)
    content()
}

/** Botón cuadrado tipo "[ texto ]". */
@Composable
fun BoxButton(
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    color: Color = Bz.fg,
    borderColor: Color = Bz.border,
    filled: Boolean = false,
    enabled: Boolean = true,
    minHeight: Dp = 56.dp,
    onClick: () -> Unit,
) = Column(
    modifier
        .defaultMinSize(minHeight = minHeight)
        .border(1.dp, if (enabled) borderColor else Bz.lighter)
        .background(if (filled) borderColor else Bz.bg)
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.Center,
) {
    val textColor = when {
        !enabled -> Bz.label
        filled -> Bz.darker
        else -> color
    }
    T(label, color = textColor, size = 14, bold = true)
    if (hint != null) T(hint, color = if (filled) Bz.darker else Bz.label, size = 10)
}

/** Botón del menú inferior. */
@Composable
fun NavButton(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    androidx.compose.foundation.layout.Box(
        modifier
            .defaultMinSize(minHeight = 56.dp)
            .border(1.dp, if (selected) Bz.accent else Bz.border)
            .background(if (selected) Bz.accent else Bz.panel)
            .clickable(onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        T(label, color = if (selected) Bz.darker else Bz.fg, size = 14, bold = selected)
    }
