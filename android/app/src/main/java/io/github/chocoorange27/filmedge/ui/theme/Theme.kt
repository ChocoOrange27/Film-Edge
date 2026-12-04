package io.github.chocoorange27.filmedge.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Film Edge darkroom aesthetic palette, matching `app/style.css` verbatim.
 */
object FilmEdgeColors {
    val Bg = Color(0xFF181C1E)
    val StageCenter = Color(0xFF22282A)
    val Panel = Color(0xFF202527)
    val PanelRaised = Color(0xFF292F31)
    val InputBg = Color(0xFF181E20)
    val Line = Color(0xFF343A3C)
    val LineSoft = Color(0xFF2C3538)
    val BorderActive = Color(0xFF8D7C5D)
    val Text = Color(0xFFEEEAE2)
    val TextSecondary = Color(0xFFD2D4CB)
    val Muted = Color(0xFF8F989B)
    val Subtle = Color(0xFF687477)
    val Accent = Color(0xFFDBB77D)
    val AccentDark = Color(0xFFC9A269)
    val OnAccent = Color(0xFF1F1D19)
    val Success = Color(0xFF94AC96)
    val Error = Color(0xFFDF9F84)
    val ErrorSurface = Color(0xFF3B2F2B)
    val SelectedCard = Color(0xFF333733)
}

private val DarkColorScheme = darkColorScheme(
    primary = FilmEdgeColors.Accent,
    onPrimary = FilmEdgeColors.OnAccent,
    primaryContainer = Color(0xFF393C32),
    onPrimaryContainer = Color(0xFFF4E6CC),
    secondary = FilmEdgeColors.AccentDark,
    onSecondary = FilmEdgeColors.OnAccent,
    secondaryContainer = FilmEdgeColors.PanelRaised,
    onSecondaryContainer = FilmEdgeColors.Text,
    background = FilmEdgeColors.Bg,
    onBackground = FilmEdgeColors.Text,
    surface = FilmEdgeColors.Panel,
    onSurface = FilmEdgeColors.Text,
    surfaceVariant = FilmEdgeColors.PanelRaised,
    onSurfaceVariant = FilmEdgeColors.Muted,
    outline = FilmEdgeColors.Line,
    outlineVariant = FilmEdgeColors.LineSoft,
    error = FilmEdgeColors.Error,
    onError = Color(0xFF251A17),
    errorContainer = FilmEdgeColors.ErrorSurface,
    onErrorContainer = Color(0xFFF2D9CE),
)

val TabularNumberStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum",
)

private val FilmEdgeTypography = Typography(
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.5.sp,
        color = FilmEdgeColors.Text,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.3.sp,
        color = FilmEdgeColors.Text,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = FilmEdgeColors.Text,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        color = FilmEdgeColors.Muted,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
        color = FilmEdgeColors.TextSecondary,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
        color = FilmEdgeColors.Muted,
    ),
)

@Composable
fun FilmEdgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = FilmEdgeTypography,
        content = content,
    )
}
