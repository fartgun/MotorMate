package uk.motormate.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.motormate.app.R
import uk.motormate.app.data.ThemeChoice
import uk.motormate.core.Status

/** Logbook paper and cluster lighting. [margin] is the red rule down the side of a ledger page. */
@Immutable
data class Palette(
    val page: Color, val panel: Color, val raised: Color, val rule: Color, val ink: Color, val faded: Color,
    val needle: Color, val onNeedle: Color, val stop: Color, val good: Color, val margin: Color,
    val drum: Color, val drumInk: Color,
) {
    fun of(status: Status) = when (status) {
        Status.STOP -> stop
        Status.ATTENTION -> needle
        Status.OK -> good
        Status.UNKNOWN -> faded
    }
}

private val Night = Palette(
    page = Color(0xFF14191B), panel = Color(0xFF1C2326), raised = Color(0xFF283135), rule = Color(0xFF374347),
    ink = Color(0xFFEDE7D8), faded = Color(0xFFA9B3B0), needle = Color(0xFFF3A73B), onNeedle = Color(0xFF241500),
    stop = Color(0xFFFF7A66), good = Color(0xFF93C592), margin = Color(0xFF8F4038), drum = Color(0xFF07090A), drumInk = Color(0xFFF5EFDF),
)
private val Paper = Palette(
    page = Color(0xFFF1ECDF), panel = Color(0xFFFAF7EE), raised = Color(0xFFE4DDCB), rule = Color(0xFFCBC2AC),
    ink = Color(0xFF1D2426), faded = Color(0xFF586160), needle = Color(0xFF9A4F00), onNeedle = Color(0xFFFFFFFF),
    stop = Color(0xFFAE2A18), good = Color(0xFF2F6B37), margin = Color(0xFFC9776C), drum = Color(0xFF14191B), drumInk = Color(0xFFF5EFDF),
)

val LocalPalette = staticCompositionLocalOf { Night }

private val Barlow = FontFamily(Font(R.font.barlow_regular, FontWeight.Normal), Font(R.font.barlow_semibold, FontWeight.SemiBold))
val Condensed = FontFamily(Font(R.font.barlow_condensed_medium, FontWeight.Medium), Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold))

private fun condensed(size: Int, line: Int, weight: FontWeight = FontWeight.SemiBold) =
    TextStyle(fontFamily = Condensed, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)
private fun barlow(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Barlow, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val Type = Typography(
    displaySmall = condensed(40, 44), headlineMedium = condensed(30, 34), headlineSmall = condensed(25, 29),
    titleLarge = condensed(22, 27), titleMedium = barlow(17, 23, FontWeight.SemiBold), titleSmall = barlow(15, 20, FontWeight.SemiBold),
    bodyLarge = barlow(17, 24), bodyMedium = barlow(15, 21), bodySmall = barlow(14, 19),
    labelLarge = barlow(16, 20, FontWeight.SemiBold), labelMedium = barlow(14, 18, FontWeight.SemiBold), labelSmall = barlow(13, 17),
)

@Composable
fun MotorTheme(choice: ThemeChoice = ThemeChoice.DARK, content: @Composable () -> Unit) {
    val dark = isDark(choice)
    val p = if (dark) Night else Paper
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = p.needle, onPrimary = p.onNeedle, primaryContainer = p.raised, onPrimaryContainer = p.ink,
        secondary = p.needle, onSecondary = p.onNeedle, secondaryContainer = p.raised, onSecondaryContainer = p.ink,
        tertiary = p.good, background = p.page, onBackground = p.ink, surface = p.page, onSurface = p.ink,
        surfaceVariant = p.raised, onSurfaceVariant = p.faded, surfaceContainer = p.panel, surfaceContainerLow = p.panel,
        surfaceContainerHigh = p.raised, surfaceContainerHighest = p.raised, surfaceContainerLowest = p.page,
        outline = p.faded, outlineVariant = p.rule, error = p.stop, onError = p.page, surfaceTint = p.panel,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(scheme, typography = Type, shapes = Shapes(small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(8.dp), large = RoundedCornerShape(12.dp)), content = content)
    }
}

@Composable
fun isDark(choice: ThemeChoice) = when (choice) {
    ThemeChoice.DARK -> true
    ThemeChoice.LIGHT -> false
    ThemeChoice.SYSTEM -> isSystemInDarkTheme()
}
