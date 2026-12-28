package app.palmwright.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.palmwright.R

/** The colours follow T3 Code's phone app: near black or near white, one blue, and colour only where it says something. */
@Immutable
class Colors(
    val dark: Boolean,
    val screen: Color, val card: Color, val raised: Color, val pressed: Color,
    val line: Color, val edge: Color,
    val text: Color, val soft: Color, val faint: Color,
    val accent: Color, val accentBack: Color,
    val action: Color, val onAction: Color,
    val good: Color, val goodBack: Color, val warn: Color, val warnBack: Color, val bad: Color, val badBack: Color,
    val keyword: Color, val string: Color, val number: Color, val call: Color, val type: Color,
)

val Dark = Colors(
    true, Color(0xFF0A0A0A), Color(0xFF111111), Color(0xFF1A1B1B), Color(0xFF202121),
    Color(0xFF1B1B1C), Color(0xFF262728),
    Color(0xFFF5F5F5), Color(0xFFA3A3A3), Color(0xFF7C7C7E),
    Color(0xFF5C8BFF), Color(0x245C8BFF),
    Color(0xFFF5F5F5), Color(0xFF0A0A0A),
    Color(0xFF4ADE80), Color(0x1F4ADE80), Color(0xFFFFB900), Color(0x1FFFB900), Color(0xFFFF6467), Color(0x1FFF6467),
    Color(0xFFC792EA), Color(0xFFA5D6A7), Color(0xFFF6B17A), Color(0xFF82AAFF), Color(0xFF7FDBCA),
)
val Light = Colors(
    false, Color(0xFFFCFCFC), Color(0xFFFFFFFF), Color(0xFFF1F1F3), Color(0xFFE9E9EC),
    Color(0xFFEDEDF0), Color(0xFFDFDFE3),
    Color(0xFF1F1F23), Color(0xFF62626B), Color(0xFF8A8A93),
    Color(0xFF1B4ED8), Color(0x141B4ED8),
    Color(0xFF1F1F23), Color(0xFFFCFCFC),
    Color(0xFF15803D), Color(0x1416A34A), Color(0xFFB45309), Color(0x18F59E0B), Color(0xFFC10007), Color(0x12DC2626),
    Color(0xFF8B2FC9), Color(0xFF1A7F4B), Color(0xFFB4540A), Color(0xFF1D4ED8), Color(0xFF0F766E),
)

val Sans = FontFamily(
    Font(R.font.dm_sans_regular), Font(R.font.dm_sans_italic, style = FontStyle.Italic), Font(R.font.dm_sans_medium, FontWeight.Medium),
    Font(R.font.dm_sans_semibold, FontWeight.SemiBold), Font(R.font.dm_sans_bold, FontWeight.Bold),
)
val Mono = FontFamily(Font(R.font.mono_regular), Font(R.font.mono_medium, FontWeight.Medium))

private fun style(size: Double, line: Double, weight: FontWeight = FontWeight.Normal, family: FontFamily = Sans, spacing: Double = 0.0) = TextStyle(
    fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

object Type {
    val display = style(28.0, 34.0, FontWeight.Bold, spacing = -0.025)
    val title = style(20.0, 26.0, FontWeight.SemiBold, spacing = -0.015)
    val heading = style(16.5, 22.0, FontWeight.SemiBold, spacing = -0.01)
    val body = style(16.0, 24.0, spacing = -0.003)
    val item = style(15.5, 21.0, FontWeight.Medium, spacing = -0.005)
    val small = style(14.0, 19.5)
    val label = style(13.0, 17.0, FontWeight.Medium)
    val tiny = style(12.0, 16.0, FontWeight.Medium)
    val mono = style(12.8, 19.0, family = Mono)
    val monoSmall = style(12.0, 17.0, family = Mono)
}

private val LocalColors = staticCompositionLocalOf { Dark }
val colors: Colors @Composable @ReadOnlyComposable get() = LocalColors.current

enum class Appearance(val label: String) { System("Same as Android"), Light("Light"), Dark("Dark") }

@Composable
fun Theme(appearance: Appearance, content: @Composable () -> Unit) {
    val c = when (appearance) { Appearance.System -> if (isSystemInDarkTheme()) Dark else Light; Appearance.Light -> Light; Appearance.Dark -> Dark }
    val scheme = (if (c.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, background = c.screen, surface = c.screen, onSurface = c.text, onBackground = c.text,
        surfaceContainerLow = c.card, surfaceContainer = c.card, surfaceContainerHigh = c.raised, outline = c.edge, outlineVariant = c.line,
    )
    val view = LocalView.current
    LaunchedEffect(c.dark) { (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).run { isAppearanceLightStatusBars = !c.dark; isAppearanceLightNavigationBars = !c.dark } } }
    CompositionLocalProvider(LocalColors provides c, LocalTextSelectionColors provides TextSelectionColors(c.accent, c.accent.copy(alpha = 0.3f))) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
