package app.aroma.widget

import androidx.compose.ui.unit.DpSize
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.feature.shopping.grouped
import app.aroma.feature.shopping.itemLine
import java.util.Locale

internal sealed interface ShoppingRow {
    /** Stable across list changes, so a tap on a row the launcher still shows reaches that item. */
    val id: Long

    /** A null [aisle] heads the items without one. */
    data class Heading(val aisle: Aisle?) : ShoppingRow {
        override val id: Long get() = "aisle:${aisle?.id}".hashCode().toLong()
    }

    data class Item(val item: ShoppingItem) : ShoppingRow {
        override val id: Long get() = item.id.hashCode().toLong()
    }
}

/** Open items grouped by aisle as in the app; [lingering] items keep their place although checked. */
internal fun shoppingRows(list: ShoppingList, lingering: Set<String>): List<ShoppingRow> {
    val items = list.items.associateBy { it.id }
    val shown = list.copy(items = list.items.map { if (it.id in lingering) it.copy(checked = false) else it })
    return shown.grouped().sections.flatMap { section ->
        listOf(ShoppingRow.Heading(section.aisle)) + section.items.map { ShoppingRow.Item(items.getValue(it.id)) }
    }
}

/** Prefers the widget's chosen list, then the list open in the app, then the first. */
internal fun pickList(lists: List<ShoppingListInfo>, chosen: String?, openInApp: String?): ShoppingListInfo? =
    lists.firstOrNull { it.id == chosen } ?: lists.firstOrNull { it.id == openInApp } ?: lists.firstOrNull()

/** One line as the app formats it, e.g. "500 g flour, sifted". */
internal fun ShoppingItem.text(locale: Locale): String {
    val line = itemLine(this, locale)
    val words = listOf(line.measureText(), line.text).filter { it.isNotBlank() }.joinToString(" ")
    return line.note?.let { "$words, $it" } ?: words
}

internal enum class ShoppingLayout {
    /** One cell: the open item count only. */
    Count,

    /** One row: list name, open count and the add button. */
    Bar,

    /** Checkable items under a header. */
    List,

    /** Tall: items under their aisle names. */
    Aisles,
    ;

    companion object {
        /** Responsive breakpoints; the launcher uses the closest that fits. */
        val sizes: Set<DpSize> =
            setOf(
                DpSize(WidgetSizes.Smallest, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Low),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Tall),
            )

        fun at(size: DpSize): ShoppingLayout =
            when {
                size.width < WidgetSizes.Narrow -> Count
                size.height < WidgetSizes.Low -> Bar
                size.height >= WidgetSizes.Tall -> Aisles
                else -> List
            }
    }
}
