package app.aroma.core.model

data class ShoppingListInfo(val id: String, val name: String)

/** A part of the shop, such as fruit and vegetables or the dairy aisle, that a shopping list is sorted by. */
data class Aisle(val id: String, val name: String)

/**
 * A line of a shopping list: a [quantity] of a [food] in a [unit] with a [note], or the line as typed in
 * [note]. [recipeNames] are the recipes it is on the list for.
 */
data class ShoppingItem(
    val id: String,
    val listId: String,
    val quantity: Double = 0.0,
    val unit: IngredientUnit? = null,
    val food: IngredientFood? = null,
    val note: String = "",
    val checked: Boolean = false,
    val position: Int = 0,
    val aisle: Aisle? = null,
    val recipeNames: List<String> = emptyList(),
)

/** A shopping list: its items, and the aisles in the order the list keeps them, to sort the items by and to file one under. */
data class ShoppingList(
    val id: String,
    val name: String,
    val items: List<ShoppingItem>,
    val aisles: List<Aisle> = emptyList(),
)
