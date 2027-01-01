package app.aroma.widget

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.NO_BREAK_SPACE
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingSection
import app.aroma.core.model.shoppingAisles
import app.aroma.ui.components.styledText
import app.aroma.ui.theme.Glyph
import java.text.NumberFormat

internal enum class ShoppingLayout {
    /** One cell: how much is still open. */
    Count,

    /** Too low for the items. */
    Bar,
    Items,

    /** From three rows on. */
    Aisles,
    ;

    companion object {
        private val ItemsHeight = 150.dp

        /** Around the size the widget has when it is put down. */
        val previewSizes: Set<DpSize> = setOf(DpSize(WidgetSizes.Narrow, ItemsHeight), DpSize(130.dp, 200.dp), DpSize(160.dp, 230.dp))

        fun at(size: DpSize): ShoppingLayout =
            when {
                size.width < WidgetSizes.Narrow -> Count
                size.height < WidgetSizes.Low && size.width < WidgetSizes.Wide -> Count
                size.height < ItemsHeight -> Bar
                size.height < WidgetSizes.Tall -> Items
                else -> Aisles
            }
    }
}

@Composable
internal fun ShoppingContent(list: ShoppingList?, lingering: Set<String>, onToggle: (ShoppingItem) -> Unit) {
    val layout = ShoppingLayout.at(LocalSize.current)
    when {
        list == null -> NoList()
        layout == ShoppingLayout.Count -> Count(list)
        layout == ShoppingLayout.Bar -> Bar(list)
        else -> Items(list, lingering, aisles = layout == ShoppingLayout.Aisles, onToggle)
    }
}

@Composable
private fun NoList() {
    val context = LocalContext.current
    val sentence = context.getString(R.string.widget_no_lists_title)
    val hint = context.getString(R.string.widget_no_lists_message)
    WidgetSurface(GlanceModifier.clickable(openShopping()).semantics { contentDescription = "$sentence. $hint" }) {
        Message(R.drawable.ic_basket, sentence, LocalSize.current, GlanceModifier.fillMaxSize(), hint)
    }
}

/** For a list that has nothing to show. In little room only the sign is left. */
@Composable
private fun Message(
    @DrawableRes icon: Int,
    sentence: String,
    size: DpSize,
    modifier: GlanceModifier = GlanceModifier,
    hint: String? = null,
) {
    val typesetter = rememberTypesetter()
    val colors = GlanceTheme.colors
    val words =
        remember(typesetter, sentence, hint, size) {
            val width = size.width - WidgetPadding * 2
            val type = typesetter.type
            val name = typesetter.set(AnnotatedString(sentence), listOf(type.group, type.cardTitleSmall), width, centred = true) { 2 }
            val below = hint?.let { typesetter.set(it, type.bodySmall, width, lines = 2, centred = true) }
            listOfNotNull(name, below).takeIf { lines -> lines.all { it.keepsWords } }
        }
    val height = words?.fold(0.dp) { sum, line -> sum + line.height } ?: 0.dp
    val hasWords = words != null && height <= size.height - SmallInset * 2
    Column(modifier, verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!hasWords || height + SignSize + SignGap <= size.height - SmallInset * 2) {
            WidgetGlyph(icon, colors.ink, SignSize)
            if (hasWords) Spacer(GlanceModifier.height(SignGap))
        }
        if (hasWords) words?.forEachIndexed { index, line -> WordsImage(line, if (index == 0) colors.ink else colors.inkSecondary) }
    }
}

@Composable
private fun Count(list: ShoppingList) {
    val context = LocalContext.current
    val size = LocalSize.current
    val open = list.open
    val described =
        if (open > 0) {
            context.resources.getQuantityString(R.plurals.widget_items_left_on, open, open, list.name)
        } else {
            "${list.name}, ${standing(list)}"
        }
    val typesetter = rememberTypesetter()
    val word = context.getString(R.string.widget_open)
    val figures = figures(list)
    val (number, below) =
        remember(typesetter, figures, word, size) {
            val type = typesetter.type
            val width = size.width - SmallInset * 2
            val roomy = min(size.width, size.height) >= RoomyCount
            val styles = if (roomy) listOf(type.numeralLarge, type.day) else listOf(type.day, type.numeral)
            typesetter.set(AnnotatedString(figures), styles, width) { 1 } to typesetter.set(word, type.meta, width)
        }
    WidgetSurface(GlanceModifier.clickable(openShopping(list.id)).semantics { contentDescription = described }) {
        val frame = GlanceModifier.fillMaxSize()
        if (open == 0) {
            Message(emptySign(list), standing(list), size, frame)
        } else {
            Column(frame, verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
                val picture = remember(number) { number.figures(context) }
                InkImage(picture, GlanceTheme.colors.ink, GlanceModifier.height(number.figureHeight), description = number.text)
                if (number.figureHeight + WordBelow + below.height <= size.height - SmallInset * 2) {
                    Spacer(GlanceModifier.height(WordBelow))
                    WordsImage(below, GlanceTheme.colors.inkSecondary)
                }
            }
        }
    }
}

@Composable
private fun Bar(list: ShoppingList) {
    val size = LocalSize.current
    val typesetter = rememberTypesetter()
    val standing = standing(list)
    val isStacked = size.width < WidgetSizes.Wide && size.height >= StackedBarHeight
    val foot = WidgetPadding - LineAir
    val room =
        if (isStacked) {
            DpSize(size.width - WidgetPadding * 2, size.height - AddEnd - AddDisc - foot)
        } else {
            DpSize(size.width - WidgetPadding - TitleGap - AddSpace, size.height - SmallInset * 2)
        }
    val title = remember(typesetter, list.name, standing, room) { typesetter.title(list.name, standing, room) }
    WidgetSurface(GlanceModifier.clickable(openShopping(list.id))) {
        if (isStacked) {
            Box(GlanceModifier.fillMaxSize().padding(start = WidgetPadding, bottom = foot), Alignment.BottomStart) { TitleWords(title) }
            Box(GlanceModifier.fillMaxSize().padding(top = AddEnd, end = AddEnd), Alignment.TopEnd) { AddButton(list) }
        } else {
            Row(GlanceModifier.fillMaxSize().padding(start = WidgetPadding, end = AddEnd), verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.defaultWeight()) { TitleWords(title) }
                AddButton(list)
            }
        }
    }
}

@Composable
private fun Items(list: ShoppingList, lingering: Set<String>, aisles: Boolean, onToggle: (ShoppingItem) -> Unit) {
    val context = LocalContext.current
    val size = LocalSize.current
    val typesetter = rememberTypesetter()
    val shape = remember(typesetter, size.width) { typesetter.itemShape(size.width) }
    val rows = remember(typesetter, shape) { Rows(context, typesetter, shape) }
    val sections = list.shoppingAisles(lingering)
    val pictured = sections.flatMap { it.items }.take(MOST_PICTURES).mapTo(HashSet()) { it.id }
    // One group of things without an aisle is simply the list.
    val aisled = aisles && (sections.size > 1 || sections.any { it.aisle != null })
    val standing = standing(list)
    val figures = figures(list)
    val head =
        remember(typesetter, list.name, standing, figures, shape, size) {
            typesetter.head(list.name, listOf(standing, figures).takeIf { sections.isNotEmpty() }.orEmpty(), shape.inset, size)
        }
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize()) {
            Row(
                GlanceModifier.fillMaxWidth().padding(start = shape.inset, end = AddEnd, top = HeadSpace),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(GlanceModifier.defaultWeight().clickable(openShopping(list.id))) { TitleWords(head.beside) }
                AddButton(list)
            }
            Box(GlanceModifier.fillMaxWidth().clickable(openShopping(list.id)).padding(start = shape.inset, bottom = HeadSpace / 2)) {
                head.name?.let { WordsImage(it, GlanceTheme.colors.ink) }
            }
            if (sections.isEmpty()) {
                val left = size.height - head.height - HeadSpace * 1.5f
                val frame =
                    GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                        .clickable(openShopping(list.id))
                        .padding(bottom = HeadSpace)
                Message(emptySign(list), standing, size.copy(height = left - HeadSpace), frame)
            } else {
                LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    sections.forEach { section ->
                        if (aisled) item(rowId("aisle:${section.aisle?.id}")) { AisleHead(section.heading(), shape) }
                        items(section.items, itemId = { rowId(it.id) }) { ItemRow(it, rows, it.id in pictured, onToggle) }
                    }
                    item { Spacer(GlanceModifier.height(HeadSpace)) }
                }
            }
        }
    }
}

private fun rowId(key: String): Long = key.hashCode().toLong()

/** The name of the list, and below it how much is still open. */
private class Title(val name: Words?, val standing: Words?) {
    val height: Dp get() = (name?.height ?: 0.dp) + (standing?.height ?: 0.dp)
}

/** What stands [beside] the plus, and the [name] in a row of its own where a narrow widget has too little room for it there. */
private class Head(val beside: Title, val name: Words? = null) {
    val height: Dp get() = max(beside.height, TargetSize) + (name?.height ?: 0.dp)
}

/** How much is still open can be said in several ways, of which the first that fits is taken. */
private fun Typesetter.head(name: String, standings: List<String>, inset: Dp, size: DpSize): Head {
    val room = size.width - inset - AddSpace
    val beside = title(name, standings.firstOrNull(), DpSize(room - TitleGap, size.height / 2))
    if (size.width >= WidgetSizes.Wide || beside.name?.isOnOneLine == true) return Head(beside)
    val standing = standings.map { standing(it, room) }.let { ways -> ways.firstOrNull { it.keepsWords } ?: ways.lastOrNull() }
    return Head(Title(name = null, standing), name(name, DpSize(size.width - inset * 2, size.height / 3)))
}

private fun Typesetter.title(name: String, standing: String?, room: DpSize): Title {
    val below = standing?.let { standing(it, room.width) }
    return Title(name(name, room.copy(height = room.height - (below?.height ?: 0.dp))), below)
}

private fun Typesetter.name(name: String, room: DpSize): Words {
    val styles = listOf(type.section, type.group, type.cardTitleSmall)
    return set(AnnotatedString(name), styles, room.width, smallest = SmallestType) { style ->
        linesIn(room.height, style).coerceAtMost(if (style == styles.last()) 2 else 1)
    }
}

private fun Typesetter.standing(standing: String, width: Dp): Words =
    set(AnnotatedString(standing), listOf(type.meta), width, smallest = SmallestType) { 1 }

@Composable
private fun TitleWords(title: Title) {
    Column {
        title.name?.let { WordsImage(it, GlanceTheme.colors.ink) }
        title.standing?.let { WordsImage(it, GlanceTheme.colors.inkSecondary) }
    }
}

@Composable
private fun AddButton(list: ShoppingList) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    Box(
        GlanceModifier
            .size(TargetSize)
            .clickable(openShopping(list.id, add = true), rippleOverride = R.drawable.widget_ripple_round)
            .semantics { contentDescription = context.getString(R.string.widget_add_item) },
        contentAlignment = Alignment.Center,
    ) {
        Disc(colors.button, AddDisc) { WidgetGlyph(R.drawable.ic_add, colors.onButton, Glyph.control) }
    }
}

/** Where things stand in a row. The [end] keeps the words clear of the scroll bar. */
private class ItemShape(
    width: Dp,
    val inset: Dp,
    val tick: Dp,
    val gap: Dp,
    val end: Dp,
    val style: TextStyle,
) {
    val room: Dp = width - inset - tick - gap - end
}

private fun Typesetter.itemShape(width: Dp): ItemShape =
    if (width >= WidgetSizes.Wide) {
        ItemShape(width, inset = 16.dp, tick = 24.dp, gap = 14.dp, end = 16.dp, type.body)
    } else {
        ItemShape(width, inset = 14.dp, tick = 22.dp, gap = 10.dp, end = 14.dp, type.bodySmall)
    }

/** Keeps what is set and drawn, so a tick redraws no row but its own. */
private class Rows(private val context: Context, private val typesetter: Typesetter, val shape: ItemShape) {
    private val rows = HashMap<Pair<IngredientLine, Boolean>, RowWords>()
    private val nameStyle = shape.style.copy(lineBreak = LineBreak.Heading)
    private val amountStyle = shape.style

    fun of(line: IngredientLine, checked: Boolean): RowWords = rows.getOrPut(line to checked) { set(line, checked) }

    private fun set(line: IngredientLine, checked: Boolean): RowWords {
        val isNamed = line.text.isNotBlank()
        val text = if (isNamed) line.styledText(noteColor = if (checked) Ink.First else Ink.Second) else AnnotatedString(line.measure)
        val measure = if (isNamed && line.hasMeasure) AnnotatedString(line.measure) else null
        val amount = measure?.let { typesetter.set(it, listOf(amountStyle), shape.room) { 2 } }
        val beside = amount?.let { nameBeside(it, text) }
        val name = beside ?: typesetter.set(text, listOf(nameStyle), shape.room) { ROW_LINES }
        return RowWords(context, name, amount, isBeside = beside != null, checked)
    }

    /** The name in the room that the amount leaves, or nothing if that is too little for it. */
    private fun nameBeside(amount: Words, text: AnnotatedString): Words? {
        val room = shape.room - amount.width - AmountGap
        val name = typesetter.set(text, nameStyle, room, ROW_LINES)
        return name.takeIf { it.keepsWords && (it.layout.lineCount == 1 || room >= RoomForLines) }
    }
}

/** All names start on one line, and all amounts end on one. An amount that is not [isBeside] its name stands below it. */
private class RowWords(
    context: Context,
    val name: Words,
    val amount: Words?,
    val isBeside: Boolean,
    val checked: Boolean,
) {
    val height: Dp = if (amount == null || isBeside) name.height else name.height + amount.height
    val namePicture by lazy { name.picture(context, struck = checked) }
    val amountPicture by lazy { amount?.picture(context) }
}

@Composable
@ReadOnlyComposable
private fun ShoppingSection.heading(): String = aisle?.name ?: LocalContext.current.getString(R.string.shopping_other)

@Composable
private fun AisleHead(name: String, shape: ItemShape) {
    val typesetter = rememberTypesetter()
    val words =
        remember(typesetter, name, shape) { typesetter.set(name, typesetter.type.label, shape.room + shape.tick + shape.gap, lines = 2) }
    Box(GlanceModifier.fillMaxWidth().padding(start = shape.inset, top = AisleAbove, bottom = AisleBelow)) {
        WordsImage(words, GlanceTheme.colors.inkSecondary)
    }
}

@Composable
private fun ItemRow(item: ShoppingItem, rows: Rows, isPictured: Boolean, onToggle: (ShoppingItem) -> Unit) {
    val context = LocalContext.current
    val shape = rows.shape
    val line = IngredientFormatter.format(item, context.locale)
    val words = rows.of(line, item.checked)
    val description = context.getString(if (item.checked) R.string.widget_item_checked else R.string.widget_item_open, line.readable())
    Row(
        GlanceModifier
            .fillMaxWidth()
            .height(max(RowHeight, words.height + RowSpace * 2))
            .clickable { onToggle(item) }
            .semantics { contentDescription = description }
            .padding(start = shape.inset, end = shape.end),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tick(item.checked, shape.tick)
        Spacer(GlanceModifier.width(shape.gap))
        Row(GlanceModifier.defaultWeight()) {
            Column(GlanceModifier.defaultWeight()) {
                RowName(words, isPictured)
                if (!words.isBeside) RowAmount(words, isPictured)
            }
            if (words.isBeside) RowAmount(words, isPictured, GlanceModifier.padding(start = AmountGap))
        }
    }
}

@Composable
private fun Tick(checked: Boolean, size: Dp) {
    val colors = GlanceTheme.colors
    if (checked) {
        Disc(colors.button, size) { WidgetGlyph(R.drawable.ic_check, colors.onButton, size * TICK) }
    } else {
        WidgetGlyph(R.drawable.widget_check_off, colors.inkTertiary, size)
    }
}

@Composable
private fun RowName(words: RowWords, isPictured: Boolean) {
    val colors = GlanceTheme.colors
    val name = words.name
    val ink = if (words.checked) colors.inkSecondary else colors.ink
    if (isPictured) {
        InkImage(words.namePicture, ink, GlanceModifier.height(name.height), second = colors.inkSecondary)
    } else {
        PlainWords(name.shown, name.fontSize, ink, struck = words.checked)
    }
}

@Composable
private fun RowAmount(words: RowWords, isPictured: Boolean, modifier: GlanceModifier = GlanceModifier) {
    val amount = words.amount ?: return
    val ink = GlanceTheme.colors.inkSecondary
    if (isPictured) {
        words.amountPicture?.let { InkImage(it, ink, modifier.height(amount.height)) }
    } else {
        PlainWords(amount.shown, amount.fontSize, ink, modifier)
    }
}

/** "8 offen", or why there is nothing to count. */
@Composable
@ReadOnlyComposable
private fun standing(list: ShoppingList): String {
    val context = LocalContext.current
    return when {
        list.items.isEmpty() -> context.getString(R.string.shopping_empty_title)
        list.open == 0 -> context.getString(R.string.shopping_done_title)
        else -> context.resources.getQuantityString(R.plurals.shopping_open, list.open, list.open).replace(' ', NO_BREAK_SPACE)
    }
}

@Composable
@ReadOnlyComposable
private fun figures(list: ShoppingList): String = NumberFormat.getInstance(LocalContext.current.locale).format(list.open)

@DrawableRes
private fun emptySign(list: ShoppingList): Int = if (list.items.isEmpty()) R.drawable.ic_basket else R.drawable.ic_basket_done

@Composable
@ReadOnlyComposable
private fun openShopping(listId: String? = null, add: Boolean = false): Action =
    actionStartActivity(LaunchRequest.Shopping(listId, add).intent(LocalContext.current))

private val ShoppingList.open: Int get() = items.count { !it.checked }

private const val ROW_LINES = 3

/** What a launcher takes of pictures has a limit. After this many rows the words come in the phone's own font. */
private const val MOST_PICTURES = 40

/** The size of the tick in its circle. */
private const val TICK = 0.62f

private val TargetSize = 48.dp
private val AddDisc = 40.dp

/** Beside the plus, whose target is larger than its disc. */
private val AddEnd = 10.dp
private val AddSpace = TargetSize + AddEnd
private val TitleGap = 8.dp

/** Still readable, whatever size the phone's text is set to. */
private val SmallestType = 12.dp
private val HeadSpace = 10.dp
private val StackedBarHeight = 110.dp

private val SignSize = 28.dp
private val SignGap = 10.dp
private val WordBelow = 5.dp
private val RoomyCount = 100.dp

private val RowHeight = 46.dp
private val RowSpace = 8.dp
private val AmountGap = 10.dp

/** What a name needs beside its amount if it takes more than one line. */
private val RoomForLines = 100.dp
private val AisleAbove = 14.dp
private val AisleBelow = 2.dp
