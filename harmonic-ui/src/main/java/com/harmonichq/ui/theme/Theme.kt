package com.harmonichq.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.harmonichq.ui.R

/** Inter, the website's only typeface. The latin subset, cut to four static weights. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private fun inter(size: Int, weight: FontWeight, color: androidx.compose.ui.graphics.Color = HarmonicColors.Ink) = TextStyle(
    fontFamily = Inter,
    fontWeight = weight,
    fontSize = size.sp,
    color = color,
    // Numbers line up in columns, as on the website.
    fontFeatureSettings = "tnum",
)

/** The type steps the pictures use. */
object HarmonicType {
    /** A screen's title in the top bar. */
    val Title = inter(22, FontWeight.SemiBold)
    /** A panel's title. */
    val PanelTitle = inter(20, FontWeight.SemiBold)
    /** A row, a button. */
    val Body = inter(17, FontWeight.Normal)
    /** A button's words, in the button's own content colour. */
    val Button = inter(17, FontWeight.SemiBold, androidx.compose.ui.graphics.Color.Unspecified)
    /** A row's value, its age. */
    val Secondary = inter(15, FontWeight.Normal, HarmonicColors.Meta)
    /** A cell's label. */
    val Label = inter(12, FontWeight.Normal, HarmonicColors.Meta)
    /** A tab's name. */
    val Tab = inter(12, FontWeight.Medium, HarmonicColors.Meta)
}

private val Colors = darkColorScheme(
    primary = HarmonicColors.Primary,
    onPrimary = HarmonicColors.OnPrimary,
    secondaryContainer = HarmonicColors.NavIndicator,
    onSecondaryContainer = HarmonicColors.Primary,
    background = HarmonicColors.Canvas,
    onBackground = HarmonicColors.Ink,
    surface = HarmonicColors.Canvas,
    onSurface = HarmonicColors.Ink,
    surfaceVariant = HarmonicColors.Surface,
    onSurfaceVariant = HarmonicColors.Meta,
    surfaceContainer = HarmonicColors.Surface,
    surfaceContainerHigh = HarmonicColors.Rail,
    outline = HarmonicColors.Rule,
    outlineVariant = HarmonicColors.Rule,
    error = HarmonicColors.GlucoseLow,
    onError = HarmonicColors.OnLow,
    scrim = HarmonicColors.Scrim,
)

private val Type = Typography(
    titleLarge = HarmonicType.Title,
    titleMedium = HarmonicType.PanelTitle,
    bodyLarge = HarmonicType.Body,
    bodyMedium = HarmonicType.Secondary,
    labelLarge = HarmonicType.Button,
    labelMedium = HarmonicType.Tab,
    labelSmall = HarmonicType.Label,
)

/** Harmonic's look: Material 3 components in Harmonic's colours and Inter, dark only. */
@Composable
fun HarmonicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
