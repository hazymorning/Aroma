package app.aroma.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.aroma.R

/** Newsreader at optical size 34, for titles and large figures. */
private val SerifDisplay = FontFamily(Font(R.font.newsreader_display, FontWeight.Normal))

/** Newsreader at optical size 22, for section titles and the collapsed header. */
private val SerifSubhead = FontFamily(Font(R.font.newsreader_subhead, FontWeight.Normal))

/** Newsreader at optical size 17, for names in cards and rows; italic for headnotes and groups. */
private val SerifText =
    FontFamily(
        Font(R.font.newsreader_text, FontWeight.Normal),
        Font(R.font.newsreader_text_italic, FontWeight.Normal, FontStyle.Italic),
    )

/** Instrument Sans, for all UI text. */
private val Sans =
    FontFamily(
        Font(R.font.instrument_sans_regular, FontWeight.Normal),
        Font(R.font.instrument_sans_medium, FontWeight.Medium),
    )

/** Centres lines in their line height, so text aligns with the boxes around it. */
private val Centred = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** Tabular figures, so amounts, times and counts do not jitter and align in columns. */
const val TABULAR = "tnum"

/**
 * Serif for names and titles, sans for UI, never all caps or tracked out. One scale of six sizes, 13, 15, 17, 22, 28
 * and 34 sp; only the tab labels, at 12 so the longest fits at large text, and cook mode's step number stand off it.
 * The sans has two weights, medium only for what acts, for the heads of boxes and groups and for what is chosen.
 * Every role hyphenates in the reader's language; titles balance their lines.
 */
@Immutable
class AromaTypography(colors: AromaColors, private val locale: LocaleList) {
    private fun title(
        family: FontFamily,
        size: Int,
        lineHeight: Int,
        color: Color = Color.Unspecified,
        tracking: Double = 0.0,
        italic: Boolean = false,
    ) = TextStyle(
        color = color,
        fontFamily = family,
        fontWeight = FontWeight.Normal,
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

    /** Page titles. */
    val display = title(SerifDisplay, 34, 40, tracking = -0.005)

    /** Title on the recipe page, and Home's greeting where the page title's size would crowd it. */
    val recipeTitle = title(SerifDisplay, 28, 34, tracking = -0.005)

    /** Section titles, and the recipe in the Today box. */
    val section = title(SerifSubhead, 22, 28)

    /** Recipe names in cards, rows and the plan. */
    val cardTitle = title(SerifText, 17, 22)

    val headnote = title(SerifText, 17, 26, italic = true).copy(lineBreak = LineBreak.Paragraph)

    /** Ingredient group names, e.g. "Mürbeteig". */
    val groupLabel = title(SerifText, 17, 24, color = colors.accent, italic = true)

    /** Step number in cook mode. */
    val numeralLarge = title(SerifDisplay, 64, 64).tabular()

    /** Day numbers in the plan, step numbers on the recipe page. */
    val numeral = title(SerifDisplay, 28, 32).tabular()

    /** Collapsed header title. */
    val barTitle = section

    /** The user's initial on Home's settings button. */
    val monogram = section

    /** The user's initial at the top of the settings page. */
    val monogramLarge = title(SerifDisplay, 28, 32)

    /** Descriptions and explanations. */
    val bodySmall = text(15, 20, colors.inkSecondary)

    /** The line under a page or recipe title. */
    val subtitle = bodySmall

    /** Running text: ingredients, steps, settings. */
    val body = text(17, 24)

    /** The profile name. */
    val labelLarge = text(17, 22, weight = FontWeight.Medium)

    /** Buttons, box titles and group heads. */
    val label = text(15, 20, weight = FontWeight.Medium)

    /** Times, counts, sources. */
    val meta = text(13, 18, colors.inkSecondary, tabular = true)

    /** Selected navigation bar label, at 12 as on Android, so "Wochenplan" keeps its tab at large text on a phone. */
    val navSelected = text(12, 16, weight = FontWeight.Medium)

    /** Unselected navigation bar labels. */
    val nav = text(12, 16)

    /** Cook mode step, sized for reading at arm's length. */
    val cookStep = text(22, 32)

    /** Cook mode step on a tablet, which stands further off than a phone in the hand. */
    val cookStepLarge = text(28, 40)

    /**
     * Roles in Material's slots, uncoloured: Material colours text by its container (the snackbar's paper on
     * ink), and a role's own secondary ink would override that.
     */
    internal val material =
        Typography(
            displayLarge = display.uncoloured(),
            displayMedium = display.uncoloured(),
            displaySmall = recipeTitle.uncoloured(),
            headlineLarge = recipeTitle.uncoloured(),
            headlineMedium = section.uncoloured(),
            headlineSmall = section.uncoloured(),
            titleLarge = barTitle.uncoloured(),
            titleMedium = label.uncoloured(),
            titleSmall = label.uncoloured(),
            bodyLarge = body.uncoloured(),
            bodyMedium = bodySmall.uncoloured(),
            bodySmall = meta.uncoloured(),
            labelLarge = label.uncoloured(),
            labelMedium = label.uncoloured(),
            labelSmall = meta.uncoloured(),
        )

    private fun TextStyle.uncoloured() = copy(color = Color.Unspecified)
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = TABULAR)
