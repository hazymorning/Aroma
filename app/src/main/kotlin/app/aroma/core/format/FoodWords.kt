package app.aroma.core.format

import java.util.Locale

internal class FoodWord(val written: String, val start: Int) {
    val end = start + written.length
    val key = written.lowercase(Locale.ROOT)
    val stem = FoodWords.stem(key)
    val isCapitalised get() = written.first().isUpperCase()
    val isUnit get() = Measures.isUnit(key)

    val isAdjective get() = stem in FoodWords.Adjectives

    /** "melted" or "cooked", but not "flaxseed". */
    val isParticiple get() = key.length > 5 && key.endsWith("ed") && !key.endsWith("eed")
    val namesFood
        get() = key in FoodWords.Short || (key.length >= FoodWords.MIN_NAME && !isUnit && !isAdjective && stem !in FoodWords.Fillers)
}

/** The text of a line, with its note if only that names a food: Mealie may split "boneless, skinless chicken" at the comma. */
internal val IngredientLine.naming: String
    get() = if (FoodWords.of(text).any { it.namesFood }) text else listOfNotNull(text, note).joinToString(", ")

internal object FoodWords {
    const val MIN_NAME = 3
    private const val MIN_STEM = 3

    private val Word = Regex("""\p{L}+""")

    /** Names no food: "(400 g)", or the "bone-in, skin-on" of chicken thighs. */
    private val Aside = Regex("""(?:(?<!\s)\s+)?\([^)]*\)?|\p{L}+-(?:in|on)(?!\p{L}),?\s*""")

    /** Joins two foods of one line that each have an amount: "2 Knoblauchzehen und 2 cm Ingwer". */
    val NextFood = Regex("""(?<!\s)\s+(?:und|oder|bzw\.|and|or|&)\s+(?=\p{N})""", RegexOption.IGNORE_CASE)

    /** What the food is for or comes from: "zum Braten", "aus der Mühle", "(for frying)". */
    val Purpose =
        Regex(
            """(?<=\S)\s+\(?(?:zum|zur|für|nach|aus|vom|mit|ohne|for|to|with|without)\s.*?(?=${NextFood.pattern}|,|$)""",
            RegexOption.IGNORE_CASE,
        )

    private val Endings = listOf("es", "en", "er", "e", "s", "n")

    val Short = setOf("ei", "öl")

    fun of(text: String): List<FoodWord> = Word.findAll(text).map { FoodWord(it.value, it.range.first) }.toList()

    /**
     * The food of a line that starts after its amount: "Öl" of "Öl für die Form", "Butter" of "Butter, geschmolzen", "flour" of
     * "(250 g) flour". A comma ends it only after a food, so "TL, gestr. Salz" and "cooked, shredded chicken" stay whole.
     */
    fun food(text: String): String {
        val food = text.replace(Aside, "").replace(Purpose, "")
        val named = of(food).firstOrNull { it.namesFood && !it.isParticiple }?.end ?: 0
        return (food.take(named) + food.drop(named).substringBefore(',')).trim()
    }

    /** Strips up to two plural or inflection endings, so "Zwiebeln" meets "Zwiebel" and "geriebener" "gerieben". */
    fun stem(word: String): String {
        if (word.endsWith("ies") && word.length - 3 >= MIN_STEM) return word.dropLast(3) + "y"
        var stem = word
        repeat(2) {
            // Four letters stay before an "n", so "rein" is no "Reis" and "corn" no "core".
            val ending =
                Endings.firstOrNull { stem.endsWith(it) && stem.length - it.length >= (if (it == "n") MIN_STEM + 1 else MIN_STEM) }
                    ?: return stem
            stem = stem.dropLast(ending.length)
        }
        return stem
    }

    fun stems(list: String): Set<String> = words(list).mapTo(mutableSetOf(), ::stem)

    /** Whether [name] counts pieces [of] a food, like "knoblauchzehen" of "knoblauch", unlike "tomatenmark". */
    fun isPiece(name: String, of: String, stem: String): Boolean = pieces(name, of, stem) != null

    /** The pieces that [name] counts [of] a food, like the "zehen" of "knoblauchzehen". */
    fun pieces(name: String, of: String, stem: String): String? {
        val whole = if (name.startsWith(of)) of else stem
        if (whole.length <= MIN_NAME || !name.startsWith(whole)) return null
        val rest = name.substring(whole.length)
        return rest.takeIf { Pieces.any(stem(rest)::endsWith) }
    }

    /** Whether [rest] is made of pieces only, like the "brustfilets" of a chicken, unlike the "erfilets" of "Rinderfilets". */
    fun isPieces(rest: String): Boolean = stem(rest) in Pieces || Pieces.any { rest.startsWith(it) && isPieces(rest.drop(it.length)) }

    /** What foods are counted in, as in "3 Stiele Petersilie" and "6 leaves basil". German compounds end with it: "Knoblauchzehen". */
    private val Pieces =
        stems(
            """
            zehe schote stange stängel stiel zweig blatt blätter scheibe würfel ring filet stück knolle kolben staude keule schenkel
            brust brüste kopf köpfe stalk rib leaf leaves sheet fillet ear knob block link
            """,
        )

    val Adjectives =
        stems(
            """
            fresh freshly dried dry chopped finely roughly sliced diced minced grated ground peeled large medium small whole soft
            hard cold warm hot low thick thin sharp salted unsalted mixed round red green yellow white black ripe raw boneless
            skinless
            frisch gehackt fein grob gerieben gewürfelt geschält gepresst gemahlen getrocknet trocken gestrichen gestr gehäuft
            gemischt klein groß mittelgroß dick dünn weich kalt warm lauwarm heiß zimmerwarm rot grün gelb weiß schwarz reif roh bio
            """,
        )

    val Fillers =
        stems(
            """
            and or of the for with into without about some few plus more extra optional room temperature taste serving frying piece
            inch all
            und oder mit ohne für aus von zum zur vom der die das den dem des ein einem etwa etwas einige wenig bis gut knapp nach
            geschmack
            """,
        )

    /** Words between foods or after them: "Salz und Pfeffer", "Butter in die Pfanne geben". */
    val Joiners = words("und oder sowie mit in auf aus über unter zu für and or plus with into onto on over to for")

    /** Words that tell foods apart but often mean something else: "brown sugar", "vegetable oil", "baking powder". */
    val Attributes = stems("baking brown cooking cut dark golden heavy light vegetable braun dunkle hell")
}
