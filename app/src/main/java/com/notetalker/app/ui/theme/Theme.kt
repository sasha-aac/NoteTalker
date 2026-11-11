package com.notetalker.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val WindowBackground = Color(0xFF2A2A2C)
val OnSurfaceText = Color(0xFFE8EAED)
val MutedText = Color(0xFF9AA0A6)
val SearchPill = Color(0xFF3A3A3D)
val CardOutline = Color(0xFF5F6368)
val Accent = Color(0xFFA8C7FA)
val FabColor = Color(0xFF244EA4)
val SelectionBlue = Color(0xFF8AB4F8)
val SearchHighlight = Color(0xFFFDD663)

/** Dark note colours (index 0 is the default, uncoloured note). */
val NoteColorValues = listOf(
    Color(0xFF1F1F21), // Default
    Color(0xFF77172E), // Coral
    Color(0xFF692B17), // Peach
    Color(0xFF7C4A03), // Sand
    Color(0xFF264D3B), // Mint
    Color(0xFF0C625D), // Sage
    Color(0xFF256377), // Fog
    Color(0xFF284255), // Storm
    Color(0xFF472E5B), // Dusk
    Color(0xFF6C394F), // Blossom
    Color(0xFF4B443A), // Clay
    Color(0xFF232427), // Chalk
)

val NoteColorNames = listOf(
    "Default", "Coral", "Peach", "Sand", "Mint", "Sage", "Fog", "Storm", "Dusk", "Blossom", "Clay", "Chalk",
)

fun noteColor(index: Int): Color = NoteColorValues.getOrElse(index) { NoteColorValues[0] }

private val Scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF062E6F),
    background = WindowBackground,
    onBackground = OnSurfaceText,
    surface = Color(0xFF2B2B2E),
    onSurface = OnSurfaceText,
    surfaceVariant = SearchPill,
    onSurfaceVariant = MutedText,
    surfaceContainer = Color(0xFF2B2B2E),
    surfaceContainerHigh = Color(0xFF353538),
    outline = CardOutline,
)

@Composable
fun NoteTalkerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
