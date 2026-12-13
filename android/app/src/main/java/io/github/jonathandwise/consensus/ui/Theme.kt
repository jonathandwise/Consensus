package io.github.jonathandwise.consensus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val good = Color(0xFF3DD68C)
    val mid = Color(0xFFF5B942)
    val low = Color(0xFFF06A6A)
    val none = Color(0xFF5B6270)
    val accent = Color(0xFF4FD1C5)
    val you = Color(0xFFF5B942)

    fun forScore(score: Int?): Color = when {
        score == null -> none
        score >= 75 -> good
        score >= 60 -> mid
        else -> low
    }
}

private val Scheme = darkColorScheme(
    primary = Palette.accent,
    onPrimary = Color(0xFF00201D),
    primaryContainer = Color(0xFF0E3B37),
    onPrimaryContainer = Color(0xFFBFF3EC),
    secondary = Palette.mid,
    onSecondary = Color(0xFF2A1C00),
    secondaryContainer = Color(0xFF3A2E12),
    onSecondaryContainer = Color(0xFFFFE2A8),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF0F1115),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF1B1F27),
    onSurfaceVariant = Color(0xFFA9B0BD),
    surfaceContainerLowest = Color(0xFF0B0D10),
    surfaceContainerLow = Color(0xFF14171D),
    surfaceContainer = Color(0xFF171A21),
    surfaceContainerHigh = Color(0xFF1E222B),
    surfaceContainerHighest = Color(0xFF252A34),
    outline = Color(0xFF3A404C),
    outlineVariant = Color(0xFF2A2F39),
    error = Palette.low,
)

@Composable
fun ConsensusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
