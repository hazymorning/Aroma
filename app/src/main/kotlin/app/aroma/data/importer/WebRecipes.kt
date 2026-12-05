package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.recipeTime
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor
import java.io.ByteArrayInputStream
import java.util.UUID

/**
 * Extracts the schema.org Recipe from JSON-LD (alone, in a list or a @graph) or Microdata.
 * Nearly every recipe site publishes it, which is what importing without AI relies on.
 */
internal object WebRecipes {
    private val Lenient = Json { isLenient = true }

    fun find(page: WebPage): FoundRecipe? {
        val document = parse(page)
        return jsonLd(document) ?: microdata(document)
    }

    /** Visible text without navigation and scripts, as input for the AI. */
    fun text(page: WebPage): String {
        val document = parse(page)
        document.select("script, style, noscript, nav, header, footer, aside, form, svg, iframe").remove()
        return lines(document.selectFirst("article, main, [role=main]") ?: document.body())
    }

    /** One line per block element, as a browser lays it out, without blank lines. */
    private fun lines(element: Element): String {
        val text = StringBuilder()
        NodeTraversor.traverse(
            object : NodeVisitor {
                override fun head(node: Node, depth: Int) {
                    when {
                        node is TextNode -> text.append(node.text())
                        node is Element && (node.isBlock || node.normalName() == "br") -> text.append('\n')
                    }
                }

                override fun tail(node: Node, depth: Int) {
                    if (node is Element && node.isBlock) text.append('\n')
                }
            },
            element,
        )
        return text
            .lines()
            .map { it.replace(Spaces, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    /** Uses the server's charset, else the page's own declaration. */
    private fun parse(page: WebPage): Document = Jsoup.parse(ByteArrayInputStream(page.bytes), page.charset?.name(), page.address)

    private fun jsonLd(document: Document): FoundRecipe? =
        document
            .select("script[type=application/ld+json]")
            .asSequence()
            .mapNotNull { script -> runCatching { Lenient.parseToJsonElement(script.data().trim()) }.getOrNull() }
            .flatMap { recipesIn(it) }
            .mapNotNull { fromJson(it, document) }
            .firstOrNull()

    /** Recipe objects in [element], searching arrays, @graph and main entities recursively. */
    private fun recipesIn(element: JsonElement): Sequence<JsonObject> =
        when (element) {
            is JsonArray -> {
                element.asSequence().flatMap { recipesIn(it) }
            }

            is JsonObject -> {
                val nested = listOfNotNull(element["@graph"], element["mainEntity"], element["mainEntityOfPage"] as? JsonObject)
                (if (isRecipe(element)) sequenceOf(element) else emptySequence()) + nested.asSequence().flatMap { recipesIn(it) }
            }

            else -> {
                emptySequence()
            }
        }

    private fun isRecipe(json: JsonObject): Boolean = strings(json["@type"]).any { typeName(it) == RECIPE }

    private fun fromJson(json: JsonObject, document: Document): FoundRecipe? {
        val name = text(json["name"]) ?: return null
        val ingredients = grouped(strings(json["recipeIngredient"] ?: json["ingredients"]).mapNotNull(::clean), document)
        val steps = steps(json["recipeInstructions"])
        if (ingredients.isEmpty() && steps.isEmpty()) return null
        val (servings, yieldText) = yieldOf(json["recipeYield"] ?: json["yield"])
        val recipe =
            Recipe(
                id = "",
                name = name,
                description = text(json["description"]).orEmpty(),
                prepTime = recipeTime(text(json["prepTime"])),
                cookTime = recipeTime(text(json["cookTime"]) ?: text(json["performTime"])),
                totalTime = recipeTime(text(json["totalTime"])),
                servings = servings,
                yieldText = yieldText,
                categories = strings(json["recipeCategory"]).flatMap(::listed).map(Organizer::new),
                tags = tags(json),
                sourceUrl = document.location(),
                ingredients = IngredientLines.read(ingredients),
                steps = steps,
                nutrition = nutrition(json["nutrition"] as? JsonObject),
            )
        return FoundRecipe(recipe, image(json["image"]) ?: sharedPhoto(document))
    }

    /**
     * Adds group titles such as "Für den Teig" from a WP Recipe Maker card, which the data lacks. Only when
     * the card's groups line up with the data, so another recipe's card never lends its titles.
     */
    private fun grouped(ingredients: List<String>, document: Document): List<String> {
        val groups =
            document
                .select(".wprm-recipe-ingredients-container")
                .map { card -> card.select(".wprm-recipe-ingredient-group").map(::ingredientGroup).filter { it.items.isNotEmpty() } }
                .firstOrNull { groups -> groups.sumOf { it.items.size } == ingredients.size }
        if (groups == null || groups.size < 2 || groups.all { it.title == null }) return ingredients
        val lines = mutableListOf<String>()
        var next = 0
        for (group in groups) {
            val own = ingredients.subList(next, next + group.items.size)
            if (firstWord(group.items.first()) != firstWord(own.first())) return ingredients
            group.title?.let { lines += IngredientLines.SECTION_PREFIX + it }
            lines += own
            next += group.items.size
        }
        return lines
    }

    private fun ingredientGroup(group: Element): IngredientGroup =
        IngredientGroup(
            title =
                group
                    .selectFirst(".wprm-recipe-group-name")
                    ?.text()
                    ?.let(::clean)
                    ?.trimEnd(':', ' ')
                    ?.ifEmpty { null },
            items = group.select(".wprm-recipe-ingredient").map { it.text() },
        )

    private class IngredientGroup(val title: String?, val items: List<String>)

    private fun firstWord(text: String): String? = Word.find(text)?.value?.lowercase()

    /** Keywords and cuisines become tags, capped at [MAX_TAGS]. */
    private fun tags(json: JsonObject): List<Organizer> =
        (strings(json["keywords"]) + strings(json["recipeCuisine"]))
            .flatMap(::listed)
            .distinctBy { it.lowercase() }
            .take(MAX_TAGS)
            .map(Organizer::new)

    /** Accepts text, lists, HowToSteps and HowToSections; a section's name titles its first step. */
    private fun steps(element: JsonElement?): List<Step> {
        val steps = mutableListOf<Step>()

        fun add(text: String?, title: String?) {
            val clean = text?.let(::paragraph) ?: return
            if (clean.isNotEmpty()) steps += Step(id = UUID.randomUUID().toString(), title = title, text = clean)
        }

        fun walk(element: JsonElement?, section: String?) {
            when (element) {
                is JsonArray -> {
                    var title = section
                    element.forEach { item ->
                        walk(item, title)
                        if (steps.isNotEmpty()) title = null
                    }
                }

                is JsonObject -> {
                    val type = strings(element["@type"])
                    when {
                        "HowToSection" in type -> walk(element["itemListElement"], text(element["name"]))
                        else -> add(text(element["text"]) ?: text(element["name"]), section)
                    }
                }

                is JsonPrimitive -> {
                    element.contentOrNull?.let { written ->
                        splitSteps(written).forEachIndexed { index, step ->
                            add(
                                step,
                                section.takeIf {
                                    index ==
                                        0
                                },
                            )
                        }
                    }
                }

                else -> {}
            }
        }
        walk(element, null)
        return steps
    }

    private fun microdata(document: Document): FoundRecipe? {
        val scope = document.select("[itemscope][itemtype]").firstOrNull { isRecipeType(it.attr("itemtype")) } ?: return null

        fun props(name: String): List<Element> = scope.select("[itemprop~=(^|\\s)$name(\\s|$)]").filter { owner(it) == scope }

        fun value(element: Element): String =
            when {
                element.hasAttr("content") -> element.attr("content")
                element.hasAttr("datetime") -> element.attr("datetime")
                element.tagName() == "img" -> element.absUrl("src")
                element.tagName() == "meta" -> element.attr("content")
                else -> lines(element)
            }
        val name = props("name").firstOrNull()?.let(::value)?.let(::clean) ?: return null
        val ingredients = (props("recipeIngredient") + props("ingredients")).map(::value).mapNotNull(::clean)
        val steps =
            props("recipeInstructions")
                .flatMap { element ->
                    val nested = element.select("[itemprop~=(^|\\s)text(\\s|$)]")
                    if (nested.isNotEmpty()) nested.map(::value) else splitSteps(value(element))
                }.mapNotNull(::paragraphOrNull)
                .map { Step(id = UUID.randomUUID().toString(), text = it) }
        if (ingredients.isEmpty() && steps.isEmpty()) return null
        val (servings, yieldText) = yieldOf(props("recipeYield").firstOrNull()?.let { JsonPrimitive(value(it)) })
        val recipe =
            Recipe(
                id = "",
                name = name,
                description =
                    props("description")
                        .firstOrNull()
                        ?.let(::value)
                        ?.let(::paragraph)
                        .orEmpty(),
                prepTime = recipeTime(props("prepTime").firstOrNull()?.let(::value)),
                cookTime = recipeTime(props("cookTime").firstOrNull()?.let(::value)),
                totalTime = recipeTime(props("totalTime").firstOrNull()?.let(::value)),
                servings = servings,
                yieldText = yieldText,
                categories = props("recipeCategory").map(::value).flatMap(::listed).map(Organizer::new),
                sourceUrl = document.location(),
                ingredients = IngredientLines.read(ingredients),
                steps = steps,
            )
        val photo =
            props("image")
                .firstOrNull()
                ?.let {
                    if (it.tagName() ==
                        "img"
                    ) {
                        it.absUrl("src")
                    } else {
                        value(it)
                    }
                }?.takeIf { it.startsWith("http") }
        return FoundRecipe(recipe, photo ?: sharedPhoto(document))
    }

    /** The nearest enclosing itemscope, which owns the property. */
    private fun owner(element: Element): Element? = element.parents().firstOrNull { it.hasAttr("itemscope") }

    private fun isRecipeType(type: String): Boolean = type.split(' ').any { typeName(it.trimEnd('/')) == RECIPE }

    /** "http://schema.org/Recipe" and "schema:Recipe" both give "Recipe". */
    private fun typeName(type: String): String = type.substringAfterLast('/').substringAfterLast(':')

    private fun yieldOf(element: JsonElement?): Pair<Double, String?> {
        val written = strings(element).mapNotNull(::clean)
        val count =
            written.firstNotNullOfOrNull {
                CountAtStart
                    .find(it)
                    ?.groupValues
                    ?.get(1)
                    ?.replace(',', '.')
                    ?.toDoubleOrNull()
            } ?: 0.0
        val text =
            written.firstOrNull { !it.all { char -> char.isDigit() || char == '.' || char == ',' } }
                ?: written.firstOrNull()?.takeIf { count <= 0 }
        return count to text
    }

    private fun nutrition(json: JsonObject?): List<NutritionValue> {
        json ?: return emptyList()
        val fields =
            mapOf(
                NutritionKind.Calories to "calories",
                NutritionKind.Protein to "proteinContent",
                NutritionKind.Fat to "fatContent",
                NutritionKind.SaturatedFat to "saturatedFatContent",
                NutritionKind.Carbohydrates to "carbohydrateContent",
                NutritionKind.Sugar to "sugarContent",
                NutritionKind.Fiber to "fiberContent",
                NutritionKind.Sodium to "sodiumContent",
                NutritionKind.Cholesterol to "cholesterolContent",
            )
        // Some sites write zeros for unknown values.
        return fields.mapNotNull { (kind, field) -> text(json[field])?.takeUnless(Nought::matches)?.let { NutritionValue(kind, it) } }
    }

    /** The first image URL, also from a list or an ImageObject; http(s) only. */
    private fun image(element: JsonElement?): String? =
        when (element) {
            is JsonPrimitive -> element.contentOrNull
            is JsonArray -> element.firstNotNullOfOrNull { image(it) }
            is JsonObject -> text(element["url"]) ?: text(element["contentUrl"])
            else -> null
        }?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    /** The og:image, for recipes whose data has no photo. */
    private fun sharedPhoto(document: Document): String? =
        document.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    /** First text value with markup and entities decoded and whitespace collapsed; null if none. */
    private fun text(element: JsonElement?): String? =
        when (element) {
            is JsonPrimitive -> element.contentOrNull?.let(::clean)
            is JsonArray -> element.firstNotNullOfOrNull { text(it) }
            is JsonObject -> text(element["@value"] ?: element["name"] ?: element["text"])
            JsonNull, null -> null
        }

    private fun strings(element: JsonElement?): List<String> =
        when (element) {
            is JsonPrimitive -> listOfNotNull(element.contentOrNull)
            is JsonArray -> element.flatMap { strings(it) }
            is JsonObject -> listOfNotNull(text(element["name"]) ?: text(element["text"]))
            JsonNull, null -> emptyList()
        }

    /** Splits "Pasta, Italienisch" into values, dropping any too long for a tag. */
    private fun listed(text: String): List<String> = text.split(',', ';').mapNotNull(::clean).filter { it.length <= MAX_TAG_LENGTH }

    /** One step per line, leading numbers removed. */
    private fun splitSteps(text: String): List<String> =
        paragraph(text).split(Lines).map { it.replace(Numbered, "").trim() }.filter { it.isNotEmpty() }

    /** Decodes markup and entities onto one line; null if empty. */
    private fun clean(text: String): String? =
        Jsoup
            .parse(text)
            .text()
            .replace(Spaces, " ")
            .trim()
            .takeIf { it.isNotEmpty() }

    /** Decodes markup and entities, keeping line breaks. */
    private fun paragraph(text: String): String {
        val read = Jsoup.parse(text.replace(Breaks, "\n")).wholeText()
        return read
            .lines()
            .map { it.replace(Spaces, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun paragraphOrNull(text: String): String? = paragraph(text).takeIf { it.isNotEmpty() }

    private val Spaces = Regex("""\s+""")
    private val Word = Regex("""[\p{L}\p{N}]+""")
    private val Lines = Regex("""\n+""")
    private val Breaks = Regex("""<br\s*/?>|</p>""", RegexOption.IGNORE_CASE)
    private val Numbered = Regex("""^\d+[.)]\s*""")
    private val Nought = Regex("""0+([.,]0+)?\s*\p{L}*""")
    private val CountAtStart = Regex("""^\D{0,12}?(\d+(?:[.,]\d+)?)""")
    private const val RECIPE = "Recipe"
    private const val MAX_TAGS = 10
    private const val MAX_TAG_LENGTH = 40
}
