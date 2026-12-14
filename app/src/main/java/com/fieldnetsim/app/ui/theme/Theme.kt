package com.fieldnetsim.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0B101B)
val CardDark = Color(0xFF131B2E)
val CardElevated = Color(0xFF1A2540)
val BorderSubtle = Color(0xFF283552)
val TextPrimary = Color(0xFFF8FAFC)
val TextMuted = Color(0xFF94A3B8)

val AccentGreen = Color(0xFF22C55E)
val AccentAmber = Color(0xFFF59E0B)
val AccentRed = Color(0xFFEF4444)
val AccentBlue = Color(0xFF38BDF8)
val AccentPurple = Color(0xFFA855F7)

private val DarkScheme = darkColorScheme(
    primary = AccentBlue,
    secondary = AccentAmber,
    tertiary = AccentPurple,
    background = BgDark,
    surface = CardDark,
    surfaceVariant = CardElevated,
    onPrimary = Color(0xFF06111F),
    onSecondary = Color(0xFF1A1002),
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextMuted,
    error = AccentRed,
    outline = BorderSubtle
)

@Composable
fun FieldNetSimTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        content = content
    )
}
