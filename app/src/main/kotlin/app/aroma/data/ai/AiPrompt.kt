package app.aroma.data.ai

import java.util.Locale

/**
 * What an AI is told, in the language the app speaks: how to read a recipe, and the user's part of a
 * request. The answer's fields keep their English names in either language, as the schema has them.
 */
internal class AiPrompt private constructor(
    /** The instructions every request carries, the same for every provider. */
    val system: String,
    private val language: Locale,
    private val words: Words,
) {
    /** The user's part of the request, the photos aside. */
    fun user(request: AiRequest): String =
        buildString {
            request.language?.let { append(words.writeIn.format(Locale.forLanguageTag(it).getDisplayLanguage(language))).append("\n\n") }
            request.source?.let { append(words.source).append(' ').append(it).append("\n\n") }
            if (request.categories.isNotEmpty() || request.tags.isNotEmpty()) {
                if (request.categories.isNotEmpty()) append(words.categories).append(' ').append(listed(request.categories)).append('\n')
                if (request.tags.isNotEmpty()) append(words.tags).append(' ').append(listed(request.tags)).append('\n')
                append(words.preferKnown).append("\n\n")
            }
            request.recipe?.let { recipe ->
                append(words.rework).append("\n\n")
                append(AiRecipe.Writer.encodeToString(AiRecipe.serializer(), AiRecipe.of(recipe, language))).append("\n\n")
                if (request.text.isNotBlank()) append(words.pageText).append("\n\n")
            }
            if (request.text.isNotBlank()) append(request.text.take(MAX_TEXT))
            if (request.photos.isNotEmpty()) append("\n\n").append(words.inPhotos)
        }.trim()

    /** The shape of the answer in words, for a service that is asked for JSON without a schema. */
    fun shape(): String = words.shape + "\n" + AiRecipe.Schema.toString()

    /** The names of categories or tags there are, as many as are worth the words. */
    private fun listed(names: List<String>): String = names.take(MAX_KNOWN).joinToString(", ")

    /** The words of the user's part of a request in one language. */
    private class Words(
        val writeIn: String,
        val source: String,
        val categories: String,
        val tags: String,
        val preferKnown: String,
        val rework: String,
        val pageText: String,
        val inPhotos: String,
        val shape: String,
    )

    companion object {
        /** As much of a page or a text as goes along: enough for any recipe, not enough to cost much. */
        const val MAX_TEXT = 60_000

        /** As many of the categories or tags there are as help the AI choose: a long list says little more. */
        private const val MAX_KNOWN = 150

        /** The prompt in [language] where Aroma speaks it, in English otherwise. */
        fun of(language: Locale): AiPrompt = if (language.language == Locale.GERMAN.language) German else English

        val English =
            AiPrompt(
                system =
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
                    """.trimIndent(),
                language = Locale.ENGLISH,
                words =
                    Words(
                        writeIn = "Write the recipe in %s.",
                        source = "Source:",
                        categories = "Categories there are already:",
                        tags = "Tags there are already:",
                        preferKnown = "Choose from these where they fit.",
                        rework =
                            "Rework this recipe, which comes as JSON in the schema of the answer: put its ingredients and their " +
                                "sections in order, read each ingredient into amount, unit and food, link each step to the " +
                                "ingredients it uses, and suggest categories and tags. Keep everything else as it is.",
                        pageText = "The page the recipe is from follows. Take from it what the recipe leaves out, such as tips.",
                        inPhotos = "The recipe is in the photos.",
                        shape = "Answer with one JSON object that keeps to this JSON Schema:",
                    ),
            )

        val German =
            AiPrompt(
                system =
                    """
                    Du liest Rezepte für eine Koch-App. Aus dem, was du bekommst, dem Text eines Rezepts, den Worten einer
                    Webseite, Fotos einer Kochbuchseite oder Rezeptkarte oder einem Rezept zum Überarbeiten, gibst du das
                    eine Rezept darin als JSON nach dem vorgegebenen Schema zurück, und sonst nichts.

                    - Ist kein Rezept darin, setze "found" auf false und lass den Rest leer.
                    - Nimm alles aus der Quelle. Erfinde nichts: keine Mengen, Zeiten oder Schritte, die dort nicht stehen.
                    - Behalte die Sprache des Rezepts, außer dir wird eine Sprache genannt, in der du schreiben sollst;
                      dann übersetze jeden Text.
                    - Zutaten: eine Zeile pro Zutat, in ihrer Reihenfolge. "text" ist die Zeile, wie ein Mensch sie liest.
                      Hat die Zeile eine Menge, setze "quantity" als Zahl (0.5 für „½“), "unit" wie geschrieben („g“, „EL“,
                      „cups“) und "food" als das Lebensmittel allein („Mehl“), den Rest, etwa „gesiebt“, in "note". Eine
                      Zeile unter einer Zwischenüberschrift der Zutaten hat diese als "section", die anderen haben keine.
                    - Schritte: einer pro Arbeitsschritt, in ihrer Reihenfolge, ohne Nummern. "ingredients" nennt die
                      Zutaten, die ein Schritt verwendet, über ihre Stelle in "ingredients", von 0 an gezählt.
                    - Zeiten in ganzen Minuten. "servings" nur, wo das Rezept sagt, für wie viele Personen es ist; eine
                      Menge wie „1 Blech“ gehört in "yieldText".
                    - "categories": höchstens drei Arten von Gericht, etwa „Hauptgericht“ oder „Dessert“, in der Sprache
                      des Rezepts. "tags": höchstens fünf kurze Wörter, mit denen man das Rezept wiederfindet. Lass weg,
                      was unklar ist.
                    """.trimIndent(),
                language = Locale.GERMAN,
                words =
                    Words(
                        writeIn = "Schreibe das Rezept auf %s.",
                        source = "Quelle:",
                        categories = "Vorhandene Kategorien:",
                        tags = "Vorhandene Tags:",
                        preferKnown = "Nimm diese, wo sie passen.",
                        rework =
                            "Überarbeite dieses Rezept, das als JSON im Schema der Antwort kommt: Bring die Zutaten und ihre " +
                                "Abschnitte in Ordnung, lies jede Zutat in Menge, Einheit und Lebensmittel, ordne jedem Schritt " +
                                "die Zutaten zu, die er verwendet, und schlage Kategorien und Tags vor. Alles andere bleibt, wie es ist.",
                        pageText = "Es folgt die Seite, von der das Rezept stammt. Nimm daraus, was dem Rezept fehlt, etwa Tipps.",
                        inPhotos = "Das Rezept steht auf den Fotos.",
                        shape = "Antworte mit einem JSON-Objekt, das sich an dieses JSON-Schema hält:",
                    ),
            )
    }
}
