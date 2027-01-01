package app.aroma.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.aroma.R

/** Literata for titles: a cut with finer lines for large sizes, and two stronger ones for smaller sizes. */
private val LargeTitle = FontFamily(Font(R.font.literata_display, FontWeight.SemiBold))
private val Title = FontFamily(Font(R.font.literata_title, FontWeight.SemiBold))
private val SmallTitle = FontFamily(Font(R.font.literata_text, FontWeight.SemiBold))

private val Sans =
    FontFamily(
        Font(R.font.aroma_sans_regular, FontWeight.Normal),
        Font(R.font.aroma_sans_medium, FontWeight.Medium),
        Font(R.font.aroma_sans_semibold, FontWeight.SemiBold),
        Font(R.font.aroma_sans_bold, FontWeight.Bold),
    )

private val Centred = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
const val TABULAR = "tnum"

/** The names of pages, sections and dishes are set in Literata, everything else in Aroma Sans. */
@Immutable
class AromaTypography(private val colors: AromaColors, private val locale: LocaleList) {
    private fun style(
        family: FontFamily,
        size: Double,
        lineHeight: Int,
        tracking: Double,
        weight: FontWeight,
    ) = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        letterSpacing = tracking.em,
        lineHeightStyle = Centred,
        lineBreak = LineBreak.Heading,
        hyphens = Hyphens.None,
        localeList = locale,
    )

    private fun title(family: FontFamily, size: Double, lineHeight: Int, tracking: Double) =
        style(family, size, lineHeight, tracking, FontWeight.SemiBold)

    private fun figure(size: Double, lineHeight: Int, tracking: Double, weight: FontWeight = FontWeight.Bold) =
        style(Sans, size, lineHeight, tracking, weight)

    private fun text(
        size: Double,
        lineHeight: Int,
        color: Color = Color.Unspecified,
        weight: FontWeight = FontWeight.Normal,
        tracking: Double = 0.0,
    ) = style(Sans, size, lineHeight, tracking, weight).copy(color = color, lineBreak = LineBreak.Paragraph)

    private fun step(size: Double, lineHeight: Int) =
        style(Sans, size, lineHeight, tracking = -0.022, FontWeight.SemiBold).copy(lineBreak = LineBreak.Paragraph)

    /** The name of a dish on its photo. */
    val hero = title(LargeTitle, 36.0, 41, tracking = -0.014)
    val display = title(LargeTitle, 34.0, 40, tracking = -0.014)

    /** For a title too long for [display]. */
    val displaySmall = title(LargeTitle, 28.0, 34, tracking = -0.012)
    val feature = title(Title, 24.0, 30, tracking = -0.012)
    val section = title(Title, 21.5, 28, tracking = -0.01)

    /** The title of a page once it has scrolled away. */
    val barTitle = title(SmallTitle, 19.0, 24, tracking = -0.008)
    val group = title(SmallTitle, 17.5, 23, tracking = -0.006)
    val cardTitle = title(SmallTitle, 17.0, 22, tracking = -0.006)
    val cardTitleSmall = title(SmallTitle, 15.5, 20, tracking = -0.004)
    val monogram = title(Title, 17.0, 20, tracking = 0.0)

    val numeralLarge = figure(54.0, 58, tracking = -0.035).tabular()
    val stepNumber = figure(28.0, 30, tracking = -0.03).copy(color = colors.accent)
    val day = figure(26.0, 30, tracking = -0.03)
    val numeral = figure(23.0, 26, tracking = -0.02)
    val numeralSmall = figure(16.5, 21, tracking = -0.012, FontWeight.SemiBold)

    /** Above a title, for what it belongs to. */
    val eyebrow = text(14.5, 20, colors.accent, FontWeight.SemiBold)

    /** For words that count and yet are no title. */
    val strong = text(17.0, 23, weight = FontWeight.SemiBold, tracking = -0.01)
    val body = text(17.0, 25)
    val amount = text(17.0, 25, colors.accent, FontWeight.SemiBold)
    val bodyLarge = text(20.0, 28)

    /** A thing on a list. */
    val item = text(17.5, 24, weight = FontWeight.Medium, tracking = -0.008)
    val headnote = text(17.0, 26, colors.inkSecondary)
    val bodySmall = text(15.0, 21, colors.inkSecondary)
    val subtitle = text(15.5, 21, colors.inkSecondary)
    val label = text(15.0, 20, weight = FontWeight.Medium)
    val button = text(16.5, 20, weight = FontWeight.SemiBold, tracking = -0.008)
    val buttonSmall = text(15.0, 20, weight = FontWeight.SemiBold, tracking = -0.005)
    val meta = text(14.0, 19, colors.inkSecondary)
    val dayName = text(12.5, 16, colors.inkSecondary, FontWeight.Medium)
    val nav = text(11.5, 14, weight = FontWeight.Medium)
    val navSelected = text(11.5, 14, weight = FontWeight.SemiBold)

    /** A step to cook by, from the largest size down. It is set in the first one that leaves room for what stands below it. */
    val cookSteps = listOf(step(34.0, 44), step(30.0, 40), step(26.0, 35), step(23.0, 31))

    /** Tablets stand further away than a phone in the hand. */
    val cookStepsLarge = listOf(step(48.0, 60), step(42.0, 53), step(36.0, 46), step(30.0, 40))
    internal val material = Typography(bodyMedium = bodySmall.copy(color = Color.Unspecified), labelLarge = label)
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = TABULAR)
