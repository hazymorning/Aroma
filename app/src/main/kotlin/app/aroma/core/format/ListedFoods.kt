package app.aroma.core.format

import app.aroma.core.model.Ingredient
import java.util.Locale

internal class ListedFoods(
    ingredients: List<Ingredient>,
    scale: Double,
    measures: MeasureSystem,
    locale: Locale,
) {
    private val parts = ingredients.flatMapIndexed { index, it -> ListedFood(index, it, scale, measures, locale).parts }
    private val exact = parts.flatMap { it.names }.mapTo(mutableSetOf()) { it.stem }
    private val found = mutableMapOf<String, List<NamedFood>>()

    /**
     * The foods a step's [word] names, whatever its ending ("Zwiebeln") and inside German compounds ("Knoblauchzehe").
     * When in doubt it names none, as no link is better than a wrong one.
     */
    fun namedBy(word: FoodWord): List<NamedFood> =
        found.getOrPut(word.key) {
            parts.flatMap { part -> part.names.mapNotNull { name -> match(word, name)?.let { NamedFood(word.key, name, part, it) } } }
        }

    private fun match(word: FoodWord, name: FoodWord): Match? =
        when {
            word.stem == name.stem -> Match.Same

            FoodWords.isPiece(name.key, of = word.key, stem = word.stem) -> Match.Whole

            // An exact name of one ingredient is not read as part of another's compound.
            word.stem in exact -> null

            // A German compound's last part names the food, even a short one like "Mehl" of "Weizenmehl".
            word.key.length >= MIN_HEAD && name.key.length >= MIN_COMPOUND && name.key.endsWith(word.key) -> Match.Broader

            minOf(word.key.length, name.key.length) < MIN_COMPOUND -> null

            word.key.startsWith(name.key) || word.key.endsWith(name.key) -> Match.Built

            else -> null
        }

    private companion object {
        /** Shorter words turn up in others by chance. */
        const val MIN_COMPOUND = 5

        /** Short enough for "Mehl" and "Reis" at the end of a compound. */
        const val MIN_HEAD = 4
    }
}

internal enum class Match {
    /** The same word, whatever its ending: "Zwiebeln" for "Zwiebel". */
    Same,

    /** A broader word the ingredient's ends with: "Spinat" for "Blattspinat". */
    Broader,

    /** A compound built on the ingredient's word, for a part, product or kind of it: "Knoblauchzehen", "Hefewasser". */
    Built,

    /** The whole food of an ingredient counted in pieces: "Knoblauch" for "Knoblauchzehen". */
    Whole,
}

internal class NamedFood(
    val said: String,
    val name: FoodWord,
    val part: FoodPart,
    val match: Match,
) {
    val food get() = part.food

    /** Whether it does not name the food alone: "until golden brown" means no brown sugar. */
    val isAttribute get() = name.stem in FoodWords.Attributes && name != part.words.last()
}

internal class ListedFood(
    val index: Int,
    source: Ingredient,
    scale: Double,
    measures: MeasureSystem,
    private val locale: Locale,
) {
    private val written = IngredientFormatter.format(source, 1.0, locale)
    private val text = listOfNotNull(written.text, written.note).joinToString(" ")
    private val words = FoodWords.of(text)

    /**
     * One per food with an amount of its own, as in "2 Knoblauchzehen und 2 cm Ingwer".
     * A food without one, like "Öl" in "3 EL Ghee oder Öl", stays in the part before.
     */
    val parts: List<FoodPart> =
        split(written, 1.0, MeasureSystem.AsWritten)
            .zip(split(IngredientFormatter.format(source, scale, locale, measures), scale, measures)) { one, other ->
                FoodPart(this, written = one, shown = other)
            }

    val joiners by lazy {
        FoodWords.NextFood
            .findAll(FoodWords.food(written.naming))
            .map { it.value }
            .toList()
    }

    val wholeName = FoodWords.stem(parts.flatMap { it.names }.joinToString("") { it.key })

    /** Such as "Butter für die Form". */
    val hasPurpose get() = FoodWords.Purpose.containsMatchIn(text)

    fun spelling(word: FoodWord): FoodWord? = words.firstOrNull { it.stem == word.stem }

    private fun split(line: IngredientLine, scale: Double, measures: MeasureSystem): List<IngredientLine> {
        val foods = FoodWords.food(line.naming).split(FoodWords.NextFood)
        return listOf(line.copy(text = foods.first())) +
            foods.drop(1).map { IngredientFormatter.freeText(it, 0.0, scale, locale, measures) }
    }
}

internal class FoodPart(val food: ListedFood, val written: IngredientLine, val shown: IngredientLine) {
    val words = FoodWords.of(written.text)
    val names = words.filter { it.namesFood }
}
