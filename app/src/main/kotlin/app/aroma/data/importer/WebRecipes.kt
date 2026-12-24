package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.onOneLine
import app.aroma.core.format.recipeTime
import app.aroma.core.format.toNumberOrNull
import app.aroma.core.format.webLinkOrNull
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
 * Reads the recipe a page describes for search engines (schema.org), written as JSON-LD or Microdata.
 * Nearly every recipe site has it, which is what importing without AI relies on.
 */
internal object WebRecipes {
    fun find(page: WebPage): FoundRecipe? = find(parse(page))

    /** The recipe as [find] has it, if any, and for the AI the visible text without navigation and scripts. */
    fun findWithText(page: WebPage): Pair<FoundRecipe?, String> {
        val document = parse(page)
        val found = find(document)
        document.select("script, style, noscript, nav, header, footer, aside, form, svg, iframe").remove()
        return found to linesOf(document.selectFirst("article, main, [role=main]") ?: document.body())
    }

    private fun parse(page: WebPage): Document = Jsoup.parse(ByteArrayInputStream(page.bytes), page.serverCharset?.name(), page.address)

    private fun find(document: Document): FoundRecipe? = jsonLd(document) ?: microdata(document)

    /** Data that can't be read is passed over. */
    private fun jsonLd(document: Document): FoundRecipe? =
        document.select("script[type=application/ld+json]").firstNotNullOfOrNull { script ->
            runCatching {
                recipesIn(Lenient.parseToJsonElement(script.data().trim())).firstNotNullOfOrNull { fromJson(it, document) }
            }.getOrNull()
        }

    private fun recipesIn(element: JsonElement?): List<JsonObject> =
        when (element) {
            is JsonArray -> element.flatMap(::recipesIn)
            is JsonObject -> listOf(element).filter { isA(RECIPE, it) } + RecipeHolders.flatMap { recipesIn(element[it]) }
            else -> emptyList()
        }

    private fun fromJson(json: JsonObject, document: Document): FoundRecipe? {
        val name = text(json["name"]) ?: return null
        val ingredients = grouped(strings(json["recipeIngredient"] ?: json["ingredients"]).mapNotNull(::plainLine), document)
        val steps = steps(json["recipeInstructions"])
        if (ingredients.isEmpty() && steps.isEmpty()) return null
        val (servings, yieldText) = yieldOf(strings(json["recipeYield"] ?: json["yield"]))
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
                categories = organizers(strings(json["recipeCategory"])),
                tags = organizers(strings(json["keywords"]) + strings(json["recipeCuisine"])),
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
                .map { card -> card.select(".wprm-recipe-ingredient-group").map(::IngredientGroup).filter { it.items.isNotEmpty() } }
                .firstOrNull { groups -> groups.sumOf { it.items.size } == ingredients.size }
        if (groups == null || groups.size < 2 || groups.all { it.title.isEmpty() }) return ingredients
        var next = 0
        return groups.flatMap { group ->
            val own = ingredients.subList(next, next + group.items.size)
            next += own.size
            if (firstWord(group.items.first()) != firstWord(own.first())) return ingredients
            if (group.title.isEmpty()) own else listOf(IngredientLines.SECTION_PREFIX + group.title) + own
        }
    }

    private class IngredientGroup(group: Element) {
        val title = group.select(".wprm-recipe-group-name").text().trimEnd(':', ' ')
        val items = group.select(".wprm-recipe-ingredient").map { it.text() }
    }

    private fun firstWord(text: String): String? = Word.find(text)?.value?.lowercase()

    private fun steps(element: JsonElement?): List<Step> =
        when (element) {
            is JsonArray -> {
                val (empty, read) = element.map(::part).partition { it.isEmptySection }
                read.flatMap { it.steps }.ifEmpty { empty.flatMap { it.steps } }
            }

            is JsonObject -> {
                part(element).steps
            }

            else -> {
                strings(element).flatMap(::splitSteps).mapNotNull(::step)
            }
        }

    private fun part(element: JsonElement): MethodPart {
        if (element !is JsonObject) return MethodPart(steps(element))
        val text = text(element["text"])
        val name = text(element["name"])
        val isSection = isA(SECTION, element)
        val steps = steps(element["itemListElement"])
        if (steps.isNotEmpty() && (text == null || isSection)) return MethodPart(titled(steps, name))
        return MethodPart(listOfNotNull((text ?: name)?.let(::step)), isEmptySection = isSection && text == null)
    }

    /** Some sites name a section that has no steps. The name is a step only if there is nothing else. */
    private class MethodPart(val steps: List<Step>, val isEmptySection: Boolean = false)

    /** The name of a section is the title of its first step. */
    private fun titled(steps: List<Step>, section: String?): List<Step> =
        steps.take(1).map { it.copy(title = it.title ?: section) } + steps.drop(1)

    /** One step per line, without the numbers that count them. */
    private fun splitSteps(html: String): List<String> = plainLines(html).lines().map { it.replace(StepNumber, "") }

    /** Some sites encode their texts twice, so what was decoded before is decoded again. */
    private fun step(html: String): Step? = plainLines(html).ifEmpty { null }?.let { Step(id = UUID.randomUUID().toString(), text = it) }

    private fun microdata(document: Document): FoundRecipe? {
        val scope = document.select("[itemscope][itemtype]").firstOrNull { isRecipeType(it.attr("itemtype")) } ?: return null

        fun props(name: String): List<Element> = scope.select(property(name)).filter { owner(it) == scope }

        fun first(name: String): String? = props(name).firstOrNull()?.let(::valueOf)

        val name = first("name")?.let(::plainLine) ?: return null
        val ingredients = (props("recipeIngredient") + props("ingredients")).map(::valueOf).mapNotNull(::plainLine)
        val steps = props("recipeInstructions").flatMap(::stepTexts).mapNotNull(::step)
        if (ingredients.isEmpty() && steps.isEmpty()) return null
        val (servings, yieldText) = yieldOf(listOfNotNull(first("recipeYield")))
        val recipe =
            Recipe(
                id = "",
                name = name,
                description = first("description")?.let(::plainLines).orEmpty(),
                prepTime = recipeTime(first("prepTime")),
                cookTime = recipeTime(first("cookTime")),
                totalTime = recipeTime(first("totalTime")),
                servings = servings,
                yieldText = yieldText,
                categories = organizers(props("recipeCategory").map(::valueOf)),
                sourceUrl = document.location(),
                ingredients = IngredientLines.read(ingredients),
                steps = steps,
            )
        return FoundRecipe(recipe, first("image")?.webLinkOrNull() ?: sharedPhoto(document))
    }

    private fun property(name: String): String = "[itemprop~=(^|\\s)$name(\\s|$)]"

    private fun stepTexts(method: Element): List<String> {
        val texts = method.select(property("text"))
        return if (texts.isNotEmpty()) texts.map(::valueOf) else splitSteps(valueOf(method))
    }

    /** A property belongs to the thing it stands in, so the name of a recipe's author is not the recipe's. */
    private fun owner(property: Element): Element? = property.parents().firstOrNull { it.hasAttr("itemscope") }

    private fun valueOf(property: Element): String =
        when {
            property.tagName() == "img" -> property.absUrl("src")
            property.hasAttr("content") -> property.attr("content")
            property.hasAttr("datetime") -> property.attr("datetime")
            else -> linesOf(property)
        }

    /** The count that a yield starts with, and the first yield that says more than a number. */
    private fun yieldOf(written: List<String>): Pair<Double, String?> {
        val yields = written.mapNotNull(::plainLine)
        val servings = yields.firstNotNullOfOrNull { CountAtStart.find(it)?.groupValues?.get(1) }?.toNumberOrNull() ?: 0.0
        val text = yields.firstOrNull { !NumberOnly.matches(it) } ?: yields.firstOrNull().takeIf { servings <= 0 }
        return servings to text
    }

    /** "Pasta, Italienisch" gives two. Whole sentences are left out, and long lists of keywords cut. */
    private fun organizers(texts: List<String>): List<Organizer> =
        texts
            .flatMap { it.split(',', ';') }
            .mapNotNull(::plainLine)
            .filter { it.length <= MAX_NAME }
            .distinctBy { it.lowercase() }
            .take(MAX_ORGANIZERS)
            .map(Organizer::new)

    /** Some sites write zeros for values they don't know. */
    private fun nutrition(json: JsonObject?): List<NutritionValue> =
        NutritionKind.entries.mapNotNull { kind ->
            text(json?.get(kind.schemaName))?.takeUnless(Nought::matches)?.let { NutritionValue(kind, it) }
        }

    private fun image(element: JsonElement?): String? =
        when (element) {
            is JsonPrimitive -> element.contentOrNull
            is JsonArray -> element.firstNotNullOfOrNull(::image)
            is JsonObject -> text(element["url"]) ?: text(element["contentUrl"])
            null -> null
        }?.webLinkOrNull()

    /** The photo a page shows when its link is shared, for recipes whose data has none. */
    private fun sharedPhoto(document: Document): String? =
        document.selectFirst("meta[property=og:image]")?.absUrl("content")?.webLinkOrNull()

    private fun isA(type: String, json: JsonObject): Boolean = strings(json["@type"]).any { typeName(it) == type }

    private fun isRecipeType(types: String): Boolean = types.split(' ').any { typeName(it) == RECIPE }

    /** "http://schema.org/Recipe" and "schema:Recipe" both give "Recipe". */
    private fun typeName(type: String): String = type.trimEnd('/').substringAfterLast('/').substringAfterLast(':')

    private fun text(element: JsonElement?): String? =
        when (element) {
            is JsonPrimitive -> element.contentOrNull?.let(::plainLine)
            is JsonArray -> element.firstNotNullOfOrNull(::text)
            is JsonObject -> listOf("@value", "name", "text").firstNotNullOfOrNull { text(element[it]) }
            null -> null
        }

    private fun strings(element: JsonElement?): List<String> =
        when (element) {
            is JsonPrimitive -> listOfNotNull(element.contentOrNull)
            is JsonArray -> element.flatMap(::strings)
            is JsonObject -> listOfNotNull(text(element))
            null -> emptyList()
        }

    /** The lines a reader of the page sees. */
    private fun linesOf(element: Element): String {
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
        return withoutBlankLines(text.toString())
    }

    private fun plainLines(html: String): String = withoutBlankLines(Jsoup.parse(html.replace(LineEnd, "\n")).wholeText())

    private fun withoutBlankLines(text: String): String =
        text
            .lines()
            .map(String::onOneLine)
            .filter(String::isNotEmpty)
            .joinToString("\n")

    private fun plainLine(html: String): String? =
        Jsoup
            .parse(html)
            .text()
            .onOneLine()
            .ifEmpty { null }

    private val Lenient = Json { isLenient = true }
    private val RecipeHolders = listOf("@graph", "mainEntity", "mainEntityOfPage")
    private const val RECIPE = "Recipe"
    private const val SECTION = "HowToSection"

    private val Word = Regex("""[\p{L}\p{N}]+""")
    private val LineEnd = Regex("""<br\s*/?>|</(?:p|li|div|h\d)>""", RegexOption.IGNORE_CASE)

    /** "1. Kochen", "2) Backen" and "3.) Servieren", but not "1.5 l Wasser aufkochen". */
    private val StepNumber = Regex("""^\d+(?:\.?\)|\.(?!\d))\s*""")
    private val Nought = Regex("""0+([.,]0+)?\s*\p{L}*""")
    private val NumberOnly = Regex("""[\d.,]+""")
    private val CountAtStart = Regex("""^\D{0,12}?(\d+(?:[.,]\d+)?)""")

    private const val MAX_ORGANIZERS = 10
    private const val MAX_NAME = 40
}
