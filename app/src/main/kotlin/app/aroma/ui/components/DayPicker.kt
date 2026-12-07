package app.aroma.ui.components

import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.tabular
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * [weeks] from [first] as a calendar: the days' names over a row of figures per week. Today's figure is sage,
 * and the [selected] day stands on the selection's sage circle; a day outside the calendar leaves it empty.
 */
@Composable
fun DayPicker(
    first: LocalDate,
    today: LocalDate,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    weeks: Int = 2,
) {
    val locale = currentLocale()
    val haptics = LocalHapticFeedback.current
    Column(modifier.selectableGroup()) {
        // Every day tells TalkBack its whole date, so the names above them are for the eye only.
        WeekColumns(Modifier.clearAndSetSemantics {}) {
            repeat(DAYS_PER_WEEK) { index ->
                Text(
                    text = remember(first, index, locale) { weekdayShort(first.plusDays(index.toLong()), locale) },
                    style = AromaTheme.type.meta,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        repeat(weeks) { week ->
            WeekColumns {
                repeat(DAYS_PER_WEEK) { index ->
                    val day = first.plusDays(week * DAYS_PER_WEEK.toLong() + index)
                    Day(
                        day = day,
                        isToday = day == today,
                        chosen = day == selected,
                        locale = locale,
                        onClick = {
                            if (day != selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(day)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Day(
    day: LocalDate,
    isToday: Boolean,
    chosen: Boolean,
    locale: Locale,
    onClick: () -> Unit,
) {
    val colors = AromaTheme.colors
    val fill by animateColorAsState(if (chosen) colors.accentSoft else colors.accentSoft.copy(alpha = 0f), Motion.state(), label = "day")
    val interaction = remember { MutableInteractionSource() }
    val date =
        remember(day, locale) { day.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd"), locale)) }
    val description = if (isToday) stringResource(R.string.day_today, date) else date
    Box(
        Modifier
            .height(TouchTarget)
            .selectable(chosen, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(DayCircle)
                .clip(CircleShape)
                .background(fill)
                .indication(interaction, PressTint),
        ) {
            val style = AromaTheme.type.cardTitle.tabular()
            Text(
                text = day.dayOfMonth.toString(),
                style = style,
                color = if (isToday) colors.accent else colors.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.figuresCentred(style.fontSize),
            )
        }
    }
}

/**
 * Seven columns whose outer circles meet the page margins, each as wide as the step between their centres,
 * so the days take every bit of the row for their taps while their circles keep to the margins.
 */
@Composable
private fun WeekColumns(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxWidth()) { measurables, constraints ->
        val margin = PageMargin.toPx()
        val circle = DayCircle.toPx()
        val step = (constraints.maxWidth - 2 * margin - circle) / (DAYS_PER_WEEK - 1)
        val cell = Constraints.fixedWidth(step.roundToInt().coerceAtLeast(circle.roundToInt()))
        val placeables = measurables.map { it.measure(cell) }
        val height = placeables.maxOf { it.height }
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { index, placeable ->
                val centre = margin + circle / 2 + index * step
                placeable.place((centre - placeable.width / 2f).roundToInt(), (height - placeable.height) / 2)
            }
        }
    }
}

private const val DAYS_PER_WEEK = 7

/** The chosen day's circle, as large as an icon button's. */
private val DayCircle = 40.dp
