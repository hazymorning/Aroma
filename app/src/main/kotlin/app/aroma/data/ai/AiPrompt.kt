package app.aroma.data.ai

import java.util.Locale

/** The AI answers in the recipe's own language, unless the user wants it translated. */
internal object AiPrompt {
    val System =
        """
        You read recipes for a cooking app. From what you are given, a recipe's text, a web page's words,
        photos of a cookbook page or a recipe card, or a recipe to rework, return the one recipe it holds as
        JSON in the given schema, and nothing else.

        - Where there is no recipe, set "found" to false and leave the rest empty.
        - Take everything from the source. Invent nothing: no amounts, times or steps it does not give.
        - Keep the recipe's own language, unless you are told a language to write in; then translate every text.
        - Ingredients: one line each, in their order. "text" is the line as a person reads it. Where the line
          has an amount, set "quantity" as a number (0.5 for "½"), "unit" as written ("g", "tbsp", "cups") and
          "food" as the food alone ("flour"), with the rest, such as "sifted", in "note". A line under a heading
          of the ingredients has that heading as its "section"; the others have none.
        - Steps: one for each step of the work, in their order, without numbers. "ingredients" lists the
          ingredients a step uses, by their place in "ingredients", counted from 0.
        - Times in whole minutes. "servings" only where the recipe says how many people it serves; a yield
          such as "1 tray" goes into "yieldText".
        - "categories": at most three kinds of dish, such as "Main course" or "Dessert", in the recipe's
          language. "tags": at most five short words that help find the recipe again. Leave out what is unclear.
        """.trimIndent()

    val Shape = "Answer with one JSON object that keeps to this JSON Schema:\n$AiRecipeSchema"

    private const val REWORK =
        "Rework this recipe, which comes as JSON in the schema of the answer: put its ingredients and their " +
            "sections in order, read each ingredient into amount, unit and food, link each step to the " +
            "ingredients it uses, and suggest categories and tags. Keep everything else as it is."

    private const val PAGE = "The page the recipe is from follows. Take from it what the recipe leaves out, such as tips."

    /** Enough for any recipe. The user pays for every word. */
    private const val MAX_TEXT = 60_000
    private const val MAX_KNOWN = 150

    fun user(request: AiRequest): String =
        listOfNotNull(
            request.language?.let { "Write the recipe in ${Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH)}." },
            request.source?.let { "Source: $it" },
            known(request),
            request.recipe?.let { "$REWORK\n\n${AiRecipe.write(it)}" },
            PAGE.takeIf { request.recipe != null && request.text.isNotBlank() },
            request.text.take(MAX_TEXT),
            "The recipe is in the photos.".takeIf { request.photos.isNotEmpty() },
        ).filter { it.isNotBlank() }.joinToString("\n\n")

    private fun known(request: AiRequest): String? {
        val lists = listOf("Categories" to request.categories, "Tags" to request.tags).filter { (_, names) -> names.isNotEmpty() }
        if (lists.isEmpty()) return null
        val known = lists.map { (kind, names) -> "$kind there are already: ${names.take(MAX_KNOWN).joinToString()}" }
        return (known + "Choose from these where they fit.").joinToString("\n")
    }
}
