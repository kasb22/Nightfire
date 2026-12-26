package com.pulse.video.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object PulseColors {
    val Bg = Color(0xFF05080F)
    val Surface = Color(0xFF0C1322)
    val Surface2 = Color(0xFF131D32)
    val Surface3 = Color(0xFF1B2944)
    val Line = Color(0xFF22344F)
    val Text = Color(0xFFE8F1FF)
    val Muted = Color(0xFF7D90B5)
    val Live = Color(0xFFFB7185)
    val On = Color(0xFF34D399)
    val Off = Color(0xFF64748B)

    fun accent(theme: String): Color = when (theme) {
        "aurora" -> Color(0xFF34D399)
        "neon" -> Color(0xFFC084FC)
        else -> Color(0xFF22D3EE)
    }
}

@Composable
fun PulseTheme(theme: String, content: @Composable () -> Unit) {
    val accent = PulseColors.accent(theme)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accent,
            onPrimary = Color(0xFF04101B),
            secondary = PulseColors.Live,
            background = PulseColors.Bg,
            surface = PulseColors.Surface,
            onBackground = PulseColors.Text,
            onSurface = PulseColors.Text,
            outline = PulseColors.Line
        ),
        content = content
    )
}
