package app.aroma.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.aroma.R

private val SerifDisplay = FontFamily(Font(R.font.newsreader_display, FontWeight.Normal))
private val SerifSubhead = FontFamily(Font(R.font.newsreader_subhead, FontWeight.Normal))
private val SerifSubheadStrong = FontFamily(Font(R.font.newsreader_subhead_semibold, FontWeight.SemiBold))

private val SerifText =
    FontFamily(
        Font(R.font.newsreader_text, FontWeight.Normal),
        Font(R.font.newsreader_text_italic, FontWeight.Normal, FontStyle.Italic),
    )

private val Sans =
    FontFamily(
        Font(R.font.instrument_sans_regular, FontWeight.Normal),
        Font(R.font.instrument_sans_medium, FontWeight.Medium),
    )

@Composable
@ReadOnlyComposable
internal fun capitalsAboveMiddle(style: TextStyle): Dp = with(LocalDensity.current) { style.fontSize.toDp() } * CAPITALS_RISE

private const val CAPITALS_RISE = 0.1f
private val Centred = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
const val TABULAR = "tnum"

@Immutable
class AromaTypography(colors: AromaColors, private val locale: LocaleList) {
    private fun title(
        family: FontFamily,
        size: Int,
        lineHeight: Int,
        color: Color = Color.Unspecified,
        tracking: Double = 0.0,
        italic: Boolean = false,
        weight: FontWeight = FontWeight.Normal,
    ) = TextStyle(
        color = color,
        fontFamily = family,
        fontWeight = weight,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        letterSpacing = tracking.em,
        lineHeightStyle = Centred,
        lineBreak = LineBreak.Heading,
        hyphens = Hyphens.Auto,
        localeList = locale,
    )

    private fun text(
        size: Int,
        lineHeight: Int,
        color: Color = Color.Unspecified,
        weight: FontWeight = FontWeight.Normal,
        tabular: Boolean = false,
    ) = TextStyle(
        color = color,
        fontFamily = Sans,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        lineHeightStyle = Centred,
        lineBreak = LineBreak.Paragraph,
        hyphens = Hyphens.Auto,
        localeList = locale,
        fontFeatureSettings = if (tabular) TABULAR else null,
    )

    val display = title(SerifDisplay, 34, 40, tracking = -0.005)
    val recipeTitle = title(SerifDisplay, 28, 34, tracking = -0.005)
    val section = title(SerifSubheadStrong, 22, 28, weight = FontWeight.SemiBold)
    val feature = title(SerifSubhead, 22, 28)
    val cardTitle = title(SerifText, 17, 22)

    val headnote = title(SerifText, 17, 26, italic = true).copy(lineBreak = LineBreak.Paragraph)
    val groupLabel = title(SerifText, 17, 24, color = colors.accent, italic = true)
    val numeralLarge = title(SerifDisplay, 64, 64).tabular()
    val numeral = title(SerifDisplay, 28, 32).tabular()
    val barTitle = feature
    val monogram = feature
    val monogramLarge = title(SerifDisplay, 28, 32)
    val bodySmall = text(15, 20, colors.inkSecondary)
    val subtitle = bodySmall
    val body = text(17, 24)
    val dialogTitle = text(17, 22, weight = FontWeight.Medium)
    val label = text(15, 20, weight = FontWeight.Medium)
    val meta = text(13, 18, colors.inkSecondary, tabular = true)
    val navSelected = text(12, 16, weight = FontWeight.Medium)
    val nav = text(12, 16)
    val cookStep = text(22, 32)
    val cookStepLarge = text(28, 40)
    internal val material = Typography(bodyMedium = bodySmall.copy(color = Color.Unspecified), labelLarge = label)
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = TABULAR)
