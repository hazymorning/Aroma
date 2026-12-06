package app.aroma.core.model

data class ShoppingListInfo(val id: String, val name: String)

/** A shop section, such as produce or dairy, that sorts a shopping list. */
data class Aisle(val id: String, val name: String)

/** Without [unit] and [food], [note] holds the line as typed; [recipeNames] are the recipes it is for. */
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

/** [aisles] are in the list's own order, used to sort items and to file one under. */
data class ShoppingList(
    val id: String,
    val name: String,
    val items: List<ShoppingItem>,
    val aisles: List<Aisle> = emptyList(),
)
