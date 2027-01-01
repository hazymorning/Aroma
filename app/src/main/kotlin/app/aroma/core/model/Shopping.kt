package app.aroma.core.model

data class ShoppingListInfo(val id: String, val name: String)

/** The first of the [wanted] lists that still exists, else the oldest. */
fun List<ShoppingListInfo>.pick(vararg wanted: String?): ShoppingListInfo? =
    wanted.firstNotNullOfOrNull { id -> firstOrNull { it.id == id } } ?: firstOrNull()

data class Aisle(val id: String, val name: String)

/** Without [unit] and [food], [note] holds the line as it was typed. */
data class ShoppingItem(
    val id: String,
    val listId: String,
    val quantity: Double = 0.0,
    val unit: IngredientUnit? = null,
    val food: IngredientFood? = null,
    val note: String = "",
    val checked: Boolean = false,
    val aisle: Aisle? = null,
    val recipeNames: List<String> = emptyList(),
    /** Of the first of these recipes that has one. */
    val photo: Photo? = null,
)

data class ShoppingList(
    val id: String,
    val name: String,
    val items: List<ShoppingItem>,
    val aisles: List<Aisle> = emptyList(),
)

data class ShoppingSection(val aisle: Aisle?, val items: List<ShoppingItem>)

data class ShoppingGroups(val sections: List<ShoppingSection> = emptyList(), val checked: List<ShoppingItem> = emptyList()) {
    val open: Int get() = sections.sumOf { it.items.size }
}

/** An item just ticked stays in its place for a moment. [movingSoon] says whether that place is among the checked ones. */
fun ShoppingList.grouped(movingSoon: Map<String, Boolean>): ShoppingGroups {
    val (checked, open) = items.partition { movingSoon[it.id] ?: it.checked }
    return ShoppingGroups(aisles(open), checked)
}

/** Items of the [session] stay, even once checked, and open ones added since join them. */
fun ShoppingList.shoppingAisles(session: Set<String>): List<ShoppingSection> = aisles(items.filter { it.id in session || !it.checked })

/** Items without an aisle come last. */
private fun ShoppingList.aisles(shown: List<ShoppingItem>): List<ShoppingSection> {
    val byAisle = shown.groupBy { it.aisle }
    return (aisles + null).mapNotNull { aisle -> byAisle[aisle]?.let { ShoppingSection(aisle, it) } }
}
