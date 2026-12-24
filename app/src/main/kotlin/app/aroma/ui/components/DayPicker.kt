package app.aroma.ui.components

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
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import app.aroma.ui.theme.tabular
import java.time.LocalDate
import kotlin.math.roundToInt

/** Two weeks, so a dish can go to the same day next week. */
@Composable
internal fun DayPicker(today: LocalDate, selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    val locale = currentLocale()
    val haptics = LocalHapticFeedback.current
    Column(Modifier.selectableGroup()) {
        // TalkBack reads each day with its whole date, so the names above are for the eye only.
        WeekColumns(Modifier.clearAndSetSemantics {}) {
            repeat(DAYS_PER_WEEK) { index ->
                Text(
                    text = remember(today, index, locale) { weekdayShort(today.plusDays(index.toLong()), locale) },
                    style = AromaTheme.type.meta,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        repeat(WEEKS) { week ->
            WeekColumns {
                repeat(DAYS_PER_WEEK) { index ->
                    val day = today.plusDays(week * DAYS_PER_WEEK.toLong() + index)
                    Day(day, isToday = day == today, chosen = day == selected) {
                        if (day != selected) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(day)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Day(day: LocalDate, isToday: Boolean, chosen: Boolean, onClick: () -> Unit) {
    val colors = AromaTheme.colors
    val locale = currentLocale()
    val fill by animateColorAsState(if (chosen) colors.accentSoft else colors.accentSoft.copy(alpha = 0f), Motion.state(), label = "day")
    val interaction = remember { MutableInteractionSource() }
    val date = remember(day, locale) { longDate(day, locale) }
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
                .size(IconCircle)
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

@Composable
private fun WeekColumns(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxWidth()) { measurables, constraints ->
        val margin = PageMargin.toPx()
        val circle = IconCircle.toPx()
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

private const val WEEKS = 2
private const val DAYS_PER_WEEK = 7
