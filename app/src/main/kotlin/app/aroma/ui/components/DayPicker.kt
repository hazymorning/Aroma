package app.aroma.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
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
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.PressTintOnButton
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate
import kotlin.math.roundToInt

/** Two weeks, so a dish can go to the same day next week. With a pager for the [weeks] they stand side by side. */
@Composable
internal fun DayPicker(
    today: LocalDate,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    first: LocalDate = today,
    weeks: PagerState? = null,
) {
    val locale = currentLocale()
    val haptics = LocalHapticFeedback.current
    val week: @Composable (Int) -> Unit = { week ->
        WeekColumns {
            repeat(DAYS_PER_WEEK) { index ->
                val day = first.plusDays(week * DAYS_PER_WEEK.toLong() + index)
                Day(day, isToday = day == today, chosen = day == selected) {
                    if (day != selected) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(day)
                    }
                }
            }
        }
    }
    Column(Modifier.selectableGroup()) {
        // TalkBack reads each day with its whole date, so the names above are for the eye only.
        WeekColumns(Modifier.clearAndSetSemantics {}) {
            repeat(DAYS_PER_WEEK) { index ->
                Text(
                    text = weekdayAbove(first.plusDays(index.toLong()), locale),
                    style = AromaTheme.type.meta,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        if (weeks != null) HorizontalPager(weeks) { week(it) } else repeat(DAY_PICKER_WEEKS) { week(it) }
    }
}

@Composable
private fun Day(day: LocalDate, isToday: Boolean, chosen: Boolean, onClick: () -> Unit) {
    val colors = AromaTheme.colors
    val locale = currentLocale()
    val fill by animateFloatAsState(if (chosen) 1f else 0f, Motion.state(), label = "day")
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
                .size(DaySize)
                .clip(CircleShape)
                .then(if (isToday) Modifier.border(TodayRing, colors.inkTertiary, CircleShape) else Modifier)
                .drawBehind { drawRect(colors.button, alpha = fill) }
                .indication(interaction, if (chosen) PressTintOnButton else PressTint),
        ) {
            val style = AromaTheme.type.numeralSmall
            Text(
                text = day.dayOfMonth.toString(),
                style = style,
                color = lerp(colors.ink, colors.onButton, fill),
                textAlign = TextAlign.Center,
                modifier = Modifier.figuresCentred(style.fontSize).clearAndSetSemantics {},
            )
        }
    }
}

@Composable
private fun WeekColumns(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxWidth()) { measurables, constraints ->
        val margin = PageMargin.toPx()
        val circle = DaySize.toPx()
        val step = (constraints.maxWidth - 2 * margin - circle) / (DAYS_PER_WEEK - 1)
        val cell = Constraints.fixedWidth(step.roundToInt().coerceAtLeast(circle.roundToInt()))
        val placeables = measurables.map { it.measure(cell) }
        val height = placeables.maxOf { it.height }
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { index, placeable ->
                val centre = margin + circle / 2 + index * step
                placeable.placeRelative((centre - placeable.width / 2f).roundToInt(), (height - placeable.height) / 2)
            }
        }
    }
}

private val DaySize = 42.dp
private val TodayRing = 1.5.dp
internal const val DAY_PICKER_DAYS = 14L
internal const val DAY_PICKER_WEEKS = 2
private const val DAYS_PER_WEEK = 7
