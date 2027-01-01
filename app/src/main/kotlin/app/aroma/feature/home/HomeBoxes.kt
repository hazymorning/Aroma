package app.aroma.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.throughTheDay
import app.aroma.ui.components.Card
import app.aroma.ui.components.DayMark
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DishFan
import app.aroma.ui.components.DishImage
import app.aroma.ui.components.DishThumbnail
import app.aroma.ui.components.HeaderAction
import app.aroma.ui.components.HoldAction
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.ItemRow
import app.aroma.ui.components.ItemSize
import app.aroma.ui.components.RatingInput
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.lineAbove
import app.aroma.ui.components.onEndMargin
import app.aroma.ui.components.pressScale
import app.aroma.ui.components.pressTint
import app.aroma.ui.components.ratingTouchInset
import app.aroma.ui.components.spokenList
import app.aroma.ui.components.surface
import app.aroma.ui.components.weekday
import app.aroma.ui.components.weekdayAbove
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.components.withinSentence
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Radius
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import java.time.DayOfWeek
import java.time.LocalDate

@Composable
@ReadOnlyComposable
private fun toPlan(onOpen: () -> Unit) = HeaderAction(R.drawable.ic_chevron_right, stringResource(R.string.shortcut_plan_long), onOpen)

/** Seven photos for seven days. A day without a dish has a plus. */
@Composable
internal fun WeekStrip(
    state: HomeUiState,
    title: String,
    onOpenPlan: (LocalDate) -> Unit,
    onAddTo: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    held: HoldAction? = null,
) {
    val days = DayOfWeek.entries.map(state.weekStart::with)
    val locale = currentLocale()
    Column(modifier) {
        SectionTitle(title, action = toPlan { onOpenPlan(state.date) }, held = held)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = PageMargin)) {
            val gap = (maxWidth / GAPS_IN_WEEK).coerceAtMost(WidestGap)
            val width = ((maxWidth - gap * (days.size - 1)) / days.size).coerceAtMost(WidestDay)
            val size = DpSize(width, (width * DAY_RATIO).coerceIn(LowestDay, HighestDay))
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                days.forEach { day ->
                    val meals = state.week.filter { it.date == day }
                    val isFree = meals.isEmpty() && day >= state.date
                    DayTile(
                        day,
                        state.date,
                        meals,
                        size,
                        gap,
                        if (isFree) stringResource(R.string.plan_add_for, weekday(day, locale)) else null,
                    ) {
                        if (isFree) onAddTo(day) else onOpenPlan(day)
                    }
                }
            }
        }
    }
}

@Composable
private fun DayTile(
    day: LocalDate,
    today: LocalDate,
    meals: List<MealPlanEntry>,
    size: DpSize,
    gap: Dp,
    adds: String?,
    onClick: () -> Unit,
) {
    val colors = AromaTheme.colors
    val locale = currentLocale()
    val isToday = day == today
    val name = remember(day, locale) { weekdayShort(day, locale) }
    val described =
        stringResource(if (meals.isEmpty()) R.string.home_week_day_free else R.string.home_week_day_planned, name, day.dayOfMonth)
    val main = meals.firstOrNull { it.meal == Meal.Dinner } ?: meals.throughTheDay().lastOrNull()
    val interaction = remember { MutableInteractionSource() }
    val shape = AromaTheme.shapes.day
    Column(
        Modifier
            .width(size.width)
            .pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = adds, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = described
                selected = isToday
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val word =
            AromaTheme.type.dayName.let {
                when {
                    isToday -> it.copy(color = colors.ink, fontWeight = FontWeight.Bold)
                    day < today -> it.copy(color = colors.inkTertiary)
                    else -> it
                }
            }
        Text(
            text = (if (isToday) todayOver(size.width + gap, word) else null) ?: weekdayAbove(day, locale),
            style = word,
            softWrap = false,
            modifier = Modifier.wrapContentWidth(unbounded = true).padding(bottom = Space.s8).clearAndSetSemantics {},
        )
        Box(
            Modifier
                .size(size)
                .then(if (isToday) Modifier.ringed(AromaTheme.ground, colors.ink, Radius.day) else Modifier)
                .graphicsLayer { alpha = if (day < today) DAY_OVER else 1f }
                .clip(shape)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) {
            if (main != null) {
                DishImage(main.recipe?.photo, main.name, PhotoSize.Small, Modifier.matchParentSize(), shape)
            } else {
                Spacer(Modifier.matchParentSize().surface(shape))
                if (adds != null) DecorativeIcon(R.drawable.ic_add, colors.inkSecondary, size = Glyph.meta)
            }
        }
    }
}

/** A ring around a tile, with a little of the page between the two. */
private fun Modifier.ringed(page: Color, ring: Color, radius: Dp): Modifier =
    drawBehind {
        listOf(RingGap + RingLine to ring, RingGap to page).forEach { (out, color) ->
            val by = out.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(-by, -by),
                size = Size(size.width + by * 2, size.height + by * 2),
                cornerRadius = CornerRadius(radius.toPx() + by),
            )
        }
    }

/** "Heute", unless it is wider than the [room] there is above the photo. */
@Composable
private fun todayOver(room: Dp, style: TextStyle): String? {
    val today = stringResource(R.string.home_today)
    val needed = rememberTextMeasurer().measure(today, style).size.width
    return today.takeIf { needed <= with(LocalDensity.current) { room.roundToPx() } }
}

/** So many gaps between two days would fill a week, which leaves each photo a bit more than three times as wide as a gap. */
private const val GAPS_IN_WEEK = 30
private val WidestGap = Space.s20
private val WidestDay = 104.dp
private val LowestDay = 56.dp
private val HighestDay = 124.dp
private const val DAY_RATIO = 1.5f
private const val DAY_OVER = 0.75f
private val RingGap = 2.dp
private val RingLine = 2.dp

/** The next days with something planned, each with its dishes. */
@Composable
internal fun NextDays(
    state: HomeUiState,
    title: String,
    onOpenPlan: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    held: HoldAction? = null,
) {
    val days = state.week.filter { it.date in state.date..state.date.plusDays(DAYS_AHEAD) }.groupBy { it.date }
    val column = DateColumn * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Column(modifier) {
        SectionTitle(title, action = toPlan { onOpenPlan(state.date) }, held = held)
        if (days.isEmpty()) SmallNote(stringResource(R.string.home_days_empty))
        days.entries.forEachIndexed { index, (day, meals) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = if (index == 0) 0.dp else Space.s8)
                    .clickable(role = Role.Button) { onOpenPlan(day) }
                    .padding(horizontal = PageMargin, vertical = Space.s4),
                horizontalArrangement = Arrangement.spacedBy(Space.s16),
            ) {
                DayMark(day, state.date, Modifier.width(column).heightIn(min = DayPhoto).wrapContentHeight())
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
                    meals.throughTheDay().forEach { meal ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.s16), verticalAlignment = Alignment.CenterVertically) {
                            DishThumbnail(meal.recipe?.photo, meal.name, Modifier.size(DayPhoto), AromaTheme.shapes.tile)
                            Text(meal.name, AromaTheme.type.cardTitle, Modifier.weight(1f), maxLines = NAME_LINES)
                        }
                    }
                }
            }
        }
    }
}

private const val DAYS_AHEAD = 6L
private val DateColumn = 42.dp
private val DayPhoto = 56.dp

@Composable
internal fun ShoppingRows(
    title: String,
    items: List<ShoppingItem>,
    onOpen: () -> Unit,
    onToggle: (ShoppingItem) -> Unit,
    modifier: Modifier = Modifier,
    held: HoldAction? = null,
) {
    // The last row takes the room of one item, so it never stands for a single one.
    val shown = if (items.size > ITEMS_SHOWN + 1) items.take(ITEMS_SHOWN) else items
    val words = ItemSize.Regular.words
    Column(modifier) {
        SectionTitle(
            title,
            action = HeaderAction(R.drawable.ic_chevron_right, stringResource(R.string.shortcut_shopping_long), onOpen),
            gap = Space.s4,
            held = held,
        )
        shown.forEachIndexed { index, item ->
            ItemRow(item, onToggle = { onToggle(item) }, Modifier.lineAbove(index > 0, start = words))
        }
        if (shown.size < items.size) {
            Text(
                text = stringResource(R.string.home_shopping_more, items.size - shown.size),
                style = AromaTheme.type.bodySmall,
                modifier =
                    Modifier
                        .lineAbove(true, start = words)
                        .fillMaxWidth()
                        .clickable(onClickLabel = stringResource(R.string.shortcut_shopping_long), role = Role.Button, onClick = onOpen)
                        .heightIn(min = ItemSize.Regular.minHeight)
                        .padding(start = words, end = PageMargin)
                        .wrapContentHeight(),
            )
        }
    }
}

private const val ITEMS_SHOWN = 5

/** How much is on the list, and what comes first. */
@Composable
internal fun ShoppingTile(
    title: String,
    open: Int,
    items: List<ShoppingItem>,
    onOpen: () -> Unit,
    held: HoldAction,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val count = pluralStringResource(R.plurals.home_shopping_open, open, open)
    Card(modifier.semantics(mergeDescendants = true) {}, onClick = onOpen, held = held) {
        Text(title, AromaTheme.type.group, maxLines = 2)
        RollingText(count, AromaTheme.type.meta)
        Column(Modifier.padding(top = Space.s12).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(Space.s8)) {
            val locale = currentLocale()
            items.filterNot { it.checked }.take(TILE_ITEMS).forEach { item ->
                val words = remember(item, locale) { IngredientFormatter.format(item, locale).readable() }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(TileCheck).border(1.5.dp, colors.inkTertiary, CircleShape))
                    Text(words, AromaTheme.type.label, maxLines = 1)
                }
            }
        }
    }
}

private const val TILE_ITEMS = 3
private val TileCheck = 16.dp

/** Beside another card the photos stand above the question, and in a card of its own beside it. */
@Composable
internal fun PantryTile(
    title: String,
    have: List<String>,
    photos: List<Photo>,
    beside: Boolean,
    onOpen: () -> Unit,
    held: HoldAction,
    modifier: Modifier = Modifier,
) {
    val locale = currentLocale()
    val hint =
        if (have.isEmpty()) {
            stringResource(R.string.pantry_hint)
        } else {
            stringResource(R.string.pantry_with, spokenList(have.map { it.withinSentence(locale) }))
        }
    Card(modifier.semantics(mergeDescendants = true) {}, onClick = onOpen, held = held) {
        if (beside) {
            DishFan(Modifier.align(Alignment.CenterHorizontally).padding(top = Space.s4), photos, height = TileFan)
            Spacer(Modifier.weight(1f).heightIn(min = Space.s16))
            Text(title, AromaTheme.type.group, maxLines = NAME_LINES)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = Space.s16)) {
                    Text(title, AromaTheme.type.group, maxLines = NAME_LINES)
                    Text(hint, AromaTheme.type.meta, Modifier.padding(top = 2.dp), maxLines = 2)
                }
                DishFan(photos = photos, height = TileFan)
            }
        }
    }
}

private val TileFan = 88.dp

@Composable
internal fun RatePromptSlot(toRate: RateReminder, actions: HomeActions, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = toRate,
        contentKey = { it.recipeId },
        transitionSpec = { fadeIn(Motion.state()) togetherWith fadeOut(Motion.edge()) using roomAtOnce() },
        modifier = modifier.padding(horizontal = BarMargin),
        label = "ratePrompt",
    ) { reminder -> RatePrompt(reminder, actions) }
}

internal fun roomAtOnce(): SizeTransform =
    SizeTransform(clip = false) { initial, target -> if (target.height < initial.height) snap(Motion.EDGE / 2) else snap() }

/** Home asks how a recipe was; no notification does. */
@Composable
private fun RatePrompt(toRate: RateReminder, actions: HomeActions) {
    val picture = remember { MutableInteractionSource() }
    val open = stringResource(R.string.home_open_recipe)
    Card(contentPadding = PaddingValues()) {
        Box {
            Row(
                Modifier.padding(start = CardPadding, top = CardPadding, bottom = CardPadding - ratingTouchInset(RateStarSize)),
                horizontalArrangement = Arrangement.spacedBy(Space.s16),
            ) {
                DishThumbnail(
                    toRate.photo,
                    toRate.name,
                    Modifier
                        .size(ThumbnailSize)
                        .pressScale(picture)
                        .clickable(picture, indication = null, role = Role.Button) { actions.onOpenRecipe(toRate.recipeId) }
                        .pressTint(picture, AromaTheme.shapes.thumbnail)
                        .semantics { contentDescription = open },
                )
                Column(Modifier.weight(1f).padding(top = 2.dp)) {
                    Text(stringResource(R.string.cook_rate_question), AromaTheme.type.meta, Modifier.padding(end = TouchTarget))
                    Text(toRate.name, AromaTheme.type.cardTitle, Modifier.padding(end = TouchTarget), maxLines = NAME_LINES)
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
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = Space.s8, end = CardPadding - (TouchTarget - Glyph.control) / 2)
                        .onEndMargin(R.drawable.ic_close),
                tint = AromaTheme.colors.inkSecondary,
            )
        }
    }
}

private val RateStarSize = 28.dp

/** Enough for a long name in large letters. */
internal const val NAME_LINES = 4
