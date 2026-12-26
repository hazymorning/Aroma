package app.aroma.feature.home

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.throughTheDay
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeLook
import app.aroma.ui.components.BoxHeader
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconCircleMark
import app.aroma.ui.components.ItemRow
import app.aroma.ui.components.ItemSize
import app.aroma.ui.components.RatingInput
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.figuresCentred
import app.aroma.ui.components.ratingTouchInset
import app.aroma.ui.components.spokenList
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import app.aroma.ui.theme.tabular
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun WeekBox(state: HomeUiState, title: String, onOpenPlan: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val days = DayOfWeek.entries.map(state.weekStart::with)
    val planned = days.filter { day -> state.week.any { it.date == day } }
    TonalBox(modifier, contentPadding = PaddingValues(start = BoxPadding, end = BoxPadding, bottom = Space.s12)) {
        BoxHeader(
            title = title,
            meta =
                planned.size.takeIf { it > 0 }?.let { count ->
                    pluralStringResource(R.plurals.home_week_planned, count, count, days.size)
                },
            onClick = { onOpenPlan(state.date) },
        )
        Row(Modifier.padding(top = Space.s4).balancedBelow()) {
            days.forEach { day ->
                WeekDay(
                    day = day,
                    today = state.date,
                    planned = day in planned,
                    marked = planned.isNotEmpty(),
                    locale = locale,
                    onClick = { onOpenPlan(day) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun Modifier.balancedBelow(): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val inset = ((placeable.width / DayOfWeek.entries.size.toFloat() - TodayCircle.toPx()) / 2).roundToInt().coerceAtLeast(0)
        layout(placeable.width, placeable.height + inset) { placeable.place(0, 0) }
    }

@Composable
private fun WeekDay(
    day: LocalDate,
    today: LocalDate,
    planned: Boolean,
    marked: Boolean,
    locale: Locale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val past = day.isBefore(today)
    val isToday = day == today
    val name = remember(day, locale) { weekdayShort(day, locale) }
    val described = stringResource(if (planned) R.string.home_week_day_planned else R.string.home_week_day_free, name, day.dayOfMonth)
    Column(
        modifier
            .clip(AromaTheme.shapes.box)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Space.s4)
            .semantics(mergeDescendants = true) {
                contentDescription = described
                selected = isToday
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = AromaTheme.type.meta, color = if (past) colors.inkTertiary else colors.inkSecondary)
        Box(
            Modifier
                .padding(top = Space.s4)
                .size(TodayCircle)
                .then(if (isToday) Modifier.background(colors.ink, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            val figureStyle = AromaTheme.type.cardTitle.tabular()
            Text(
                text = day.dayOfMonth.toString(),
                style = figureStyle,
                color =
                    when {
                        isToday -> colors.onInk
                        past -> colors.inkTertiary
                        else -> colors.ink
                    },
                textAlign = TextAlign.Center,
                modifier = Modifier.figuresCentred(figureStyle.fontSize),
            )
        }
        if (marked) {
            Box(
                Modifier
                    .padding(top = Space.s4)
                    .size(PlannedDot)
                    .then(if (planned) Modifier.background(colors.accent, CircleShape) else Modifier),
            )
        }
    }
}

private val TodayCircle = 32.dp
private val PlannedDot = 4.dp

@Composable
internal fun DaysBox(state: HomeUiState, title: String, onOpenPlan: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val days =
        state.week
            .filter { it.date in state.date..state.date.plusDays(DAYS_AHEAD) }
            .groupBy { it.date }
            .entries
            .take(DAYS_SHOWN)
    TonalBox(modifier, contentPadding = PaddingValues(bottom = if (days.isEmpty()) BoxPadding else Space.s4)) {
        BoxHeader(title, onClick = { onOpenPlan(state.date) }, padding = BoxPadding)
        if (days.isEmpty()) {
            Text(
                stringResource(R.string.home_days_empty),
                style = AromaTheme.type.bodySmall,
                modifier = Modifier.padding(horizontal = BoxPadding),
            )
        }
        days.forEachIndexed { index, (day, meals) ->
            if (index > 0) Separator()
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpenPlan(day) }
                    .padding(horizontal = BoxPadding, vertical = Space.s12),
            ) {
                Text(dayName(day, state.date, locale), style = AromaTheme.type.meta)
                Text(
                    text = meals.throughTheDay().joinToString { it.name },
                    style = AromaTheme.type.body,
                    maxLines = 2,
                    modifier = Modifier.padding(top = Space.s4),
                )
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun dayName(day: LocalDate, today: LocalDate, locale: Locale): String =
    when (day) {
        today -> stringResource(R.string.home_today)
        today.plusDays(1) -> stringResource(R.string.home_tomorrow)
        else -> stringResource(R.string.home_week_day_free, weekdayShort(day, locale), day.dayOfMonth)
    }

private const val DAYS_AHEAD = 6L
private const val DAYS_SHOWN = 5

@Composable
internal fun ShoppingBox(
    block: HomeBlock,
    title: String,
    state: HomeUiState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    val list = state.listIdOf(block) ?: return
    if (block.look == HomeLook.Items) {
        ItemsBox(title, state.items[list].orEmpty(), { actions.onOpenShopping(list) }, { actions.onToggleItem(list, it) }, modifier)
    } else {
        val open = state.openItems[list] ?: 0
        LinkBox(R.drawable.ic_basket, title, { actions.onOpenShopping(list) }, modifier) {
            RollingText(pluralStringResource(R.plurals.home_shopping_open, open, open), style = AromaTheme.type.meta)
        }
    }
}

@Composable
private fun ItemsBox(
    title: String,
    items: List<ShoppingItem>,
    onOpen: () -> Unit,
    onToggle: (ShoppingItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val open = items.count { !it.checked }
    TonalBox(modifier, contentPadding = PaddingValues(bottom = Space.s4)) {
        BoxHeader(title, pluralStringResource(R.plurals.home_shopping_open, open, open), BoxPadding, onOpen)
        items.take(ITEMS_SHOWN).forEachIndexed { index, item ->
            if (index > 0) Separator(start = ItemSize.Regular.textEdge)
            ItemRow(item = item, onToggle = { onToggle(item) })
        }
    }
}

private const val ITEMS_SHOWN = 5

@Composable
internal fun PantryBox(title: String, have: List<String>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    LinkBox(R.drawable.ic_pantry, title, onOpen, modifier) {
        Text(
            text = if (have.isEmpty()) stringResource(R.string.pantry_hint) else stringResource(R.string.pantry_with, spokenList(have)),
            style = AromaTheme.type.meta,
            maxLines = 1,
        )
    }
}

@Composable
private fun LinkBox(
    @DrawableRes icon: Int,
    title: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    meta: @Composable () -> Unit,
) {
    TonalBox(modifier, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircleMark(icon)
            Column(Modifier.weight(1f).padding(start = Space.s12)) {
                Text(title, style = AromaTheme.type.label)
                meta()
            }
            DecorativeIcon(R.drawable.ic_chevron_right, AromaTheme.colors.inkSecondary)
        }
    }
}

@Composable
internal fun RatePromptSlot(toRate: RateReminder, actions: HomeActions, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = toRate,
        contentKey = { it.recipeId },
        transitionSpec = { fadeIn(Motion.state()) togetherWith fadeOut(Motion.edge()) using roomAtOnce() },
        modifier = modifier,
        label = "ratePrompt",
    ) { reminder -> RatePrompt(reminder, actions) }
}

internal fun roomAtOnce(): SizeTransform =
    SizeTransform(clip = false) { initial, target -> if (target.height < initial.height) snap(Motion.EDGE / 2) else snap() }

/** Home asks how a recipe was; no notification does. */
@Composable
private fun RatePrompt(toRate: RateReminder, actions: HomeActions) {
    TonalBox(contentPadding = PaddingValues()) {
        Box {
            Row(Modifier.padding(start = BoxPadding, top = Space.s12, bottom = Space.s16 - ratingTouchInset(RateStarSize))) {
                RecipeImage(
                    image = toRate.photo,
                    size = PhotoSize.Small,
                    shape = AromaTheme.shapes.thumbnail,
                    fallbackIconSize = Glyph.control,
                    modifier =
                        Modifier
                            .padding(top = Space.s4)
                            .size(ThumbnailSize)
                            .clip(AromaTheme.shapes.thumbnail)
                            .clickable(onClickLabel = stringResource(R.string.home_open_recipe)) { actions.onOpenRecipe(toRate.recipeId) }
                            .semantics { contentDescription = toRate.name },
                )
                Spacer(Modifier.width(Space.s16))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cook_rate_question),
                        style = AromaTheme.type.meta,
                        modifier = Modifier.padding(end = TouchTarget, bottom = EyebrowGap),
                    )
                    Text(
                        text = toRate.name,
                        style = AromaTheme.type.cardTitle,
                        maxLines = 2,
                        modifier = Modifier.padding(end = TouchTarget),
                    )
                    RatingInput(
                        rating = toRate.stars?.toDouble(),
                        starSize = RateStarSize,
                        onRate = actions.onRateCooked,
                        modifier = Modifier.offset(x = -ratingTouchInset(RateStarSize)),
                    )
                }
            }
            IconButton(
                R.drawable.ic_close,
                stringResource(R.string.home_rate_dismiss),
                actions.onDismissReminder,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = Space.s4, end = Space.s4),
            )
        }
    }
}

private val RateStarSize = 28.dp
