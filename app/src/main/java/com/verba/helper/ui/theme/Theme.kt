package com.verba.helper.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object VerbaColors {
    val Bg = Color(0xFF0A111D)
    val Panel = Color(0xFF101D2E)
    val Panel2 = Color(0xFF16263A)
    val Card = Color(0xCC17283F)
    val Line = Color(0xFF31516B)
    val BorderIce = Color(0x557FD4FF)
    val TextMain = Color(0xFFEAF6FF)
    val TextMuted = Color(0xFF8DA9C0)
    val Ice = Color(0xFF8ED8FF)
    val IceBright = Color(0xFFD9F4FF)
    val Gold = Color(0xFFFFD48A)
    val Success = Color(0xFF1F6B5C)
    val Danger = Color(0xFFE5485D)
}

private val DarkScheme = darkColorScheme(
    primary = VerbaColors.Ice,
    onPrimary = VerbaColors.Bg,
    secondary = VerbaColors.IceBright,
    onSecondary = VerbaColors.Bg,
    background = VerbaColors.Bg,
    onBackground = VerbaColors.TextMain,
    surface = VerbaColors.Panel,
    onSurface = VerbaColors.TextMain,
    surfaceVariant = VerbaColors.Panel2,
    onSurfaceVariant = VerbaColors.TextMuted,
    outline = VerbaColors.Line,
    error = VerbaColors.Danger
)

@Composable
fun VerbaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        content = content
    )
}
