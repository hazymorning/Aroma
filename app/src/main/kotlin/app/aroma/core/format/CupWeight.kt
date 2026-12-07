package app.aroma.core.format

import java.util.Locale

/**
 * Grams per level US cup. Oils and syrups are in, but thin liquids like milk or stock are left out (metric recipes use ml for
 * them too), as are foods whose weight varies, like kosher salt.
 * Dry goods follow King Arthur's ingredient weight chart, fats, syrups and dairy USDA FoodData Central (SR Legacy).
 */
internal enum class CupWeight(val grams: Double, private vararg val names: String) {
    Flour(120.0, "flour", "all-purpose flour", "plain flour", "bread flour", "cake flour", "Mehl", "Weizenmehl"),
    WholeWheatFlour(113.0, "whole wheat flour", "wholemeal flour", "Vollkornmehl", "Weizenvollkornmehl"),
    Sugar(198.0, "sugar", "caster sugar", "superfine sugar", "Zucker", "Kristallzucker", "Feinzucker"),
    BrownSugar(213.0, "brown sugar", "brauner Zucker"),
    PowderedSugar(113.0, "powdered sugar", "confectioners' sugar", "icing sugar", "Puderzucker"),
    Rice(198.0, "rice", "long-grain rice", "basmati rice", "jasmine rice", "Reis", "Langkornreis", "Basmatireis", "Jasminreis"),
    Oats(89.0, "oats", "Haferflocken"),
    Cocoa(84.0, "cocoa", "cocoa powder", "Kakao", "Kakaopulver", "Backkakao"),
    Salt(288.0, "salt", "table salt", "Salz", "Speisesalz", "Jodsalz"),
    BakingPowder(192.0, "baking powder", "Backpulver"),
    BakingSoda(288.0, "baking soda", "bicarbonate of soda", "Natron", "Speisenatron"),
    ChoppedNuts(
        113.0,
        "chopped nuts",
        "chopped walnuts",
        "chopped pecans",
        "gehackte Nüsse",
        "gehackte Walnüsse",
        "gehackte Walnusskerne",
    ),
    Almonds(142.0, "almonds", "whole almonds", "Mandeln", "ganze Mandeln"),
    SlicedAlmonds(86.0, "sliced almonds", "flaked almonds", "Mandelblättchen", "gehobelte Mandeln"),
    SliveredAlmonds(114.0, "slivered almonds", "Mandelstifte"),
    GratedCheese(
        113.0,
        "grated cheese",
        "grated cheddar",
        "grated cheddar cheese",
        "grated mozzarella",
        "grated mozzarella cheese",
        "grated swiss cheese",
        "grated monterey jack",
        "grated monterey jack cheese",
        "geriebener Käse",
        "Reibekäse",
        "geriebener Gouda",
        "geriebener Emmentaler",
        "geriebener Mozzarella",
    ),
    Parmesan(
        100.0,
        "parmesan",
        "parmesan cheese",
        "parmigiano reggiano",
        "grated parmesan",
        "grated parmesan cheese",
        "grated parmigiano reggiano",
        "geriebener Parmesan",
    ),
    ChocolateChips(170.0, "chocolate chips", "milk chocolate chips", "Schokotropfen", "Schokodrops", "Schokoladentropfen"),
    Cornstarch(112.0, "cornstarch", "corn starch", "cornflour", "Speisestärke", "Maisstärke"),
    Breadcrumbs(112.0, "breadcrumbs", "bread crumbs", "Semmelbrösel", "Paniermehl"),
    Panko(50.0, "panko", "panko breadcrumbs", "panko bread crumbs"),
    Butter(227.0, "butter"),
    Oil(218.0, "oil", "vegetable oil", "canola oil", "sunflower oil", "rapeseed oil", "Öl", "Pflanzenöl", "Rapsöl", "Sonnenblumenöl"),
    OliveOil(216.0, "olive oil", "Olivenöl"),
    Honey(339.0, "honey", "Honig"),
    MapleSyrup(315.0, "maple syrup", "Ahornsirup"),
    PeanutButter(258.0, "peanut butter", "Erdnussbutter"),
    Yogurt(245.0, "yogurt", "yoghurt", "Joghurt", "Naturjoghurt"),
    SourCream(230.0, "sour cream", "saure Sahne", "Sauerrahm", "Schmand"),
    CreamCheese(232.0, "cream cheese", "Frischkäse"),
    ;

    companion object {
        /** Cut words that change the weight per cup; other words after a comma or in a note are prep. */
        private val Forms = listOf("chopped", "sliced", "slivered", "grated", "ground", "gehackt", "gehobelt", "gerieben", "gemahlen")

        private val Neutral =
            setOf(
                "packed",
                "firmly",
                "lightly",
                "loosely",
                "unsifted",
                "soft",
                "softened",
                "melted",
                "cold",
                "chilled",
                "room",
                "temperature",
                "unsalted",
                "salted",
                "sweet",
                "semi",
                "semisweet",
                "bittersweet",
                "mini",
                "dark",
                "light",
                "white",
                "fine",
                "finely",
                "coarsely",
                "freshly",
                "plain",
                "pure",
                "natural",
                "organic",
                "raw",
                "uncooked",
                "dry",
                "dried",
                "toasted",
                "blanched",
                "unsweetened",
                "dutch",
                "process",
                "processed",
                "extra",
                "virgin",
                "neutral",
                "granulated",
                "unbleached",
                "bleached",
                "enriched",
                "old",
                "fashioned",
                "rolled",
                "quick",
                "cooking",
                "instant",
                "creamy",
                "smooth",
                "crunchy",
                "runny",
                "sharp",
                "type",
                "typ",
                "weiche",
                "kalte",
                "zimmerwarme",
                "geschmolzene",
                "zerlassene",
                "flüssige",
                "flüssiger",
                "weißer",
                "feiner",
                "feines",
                "ungesalzene",
                "gesalzene",
                "ungesüßtes",
                "ungesüßter",
                "zarte",
                "kernige",
                "natives",
                "neutrales",
                "blanchierte",
            )

        private val Parentheses = Regex("""\([^)]*\)""")
        private val NonLetters = Regex("""\P{L}+""")

        private val ByWords: Map<Set<String>, CupWeight> = entries.flatMap { weight -> weight.names.map { words(it) to weight } }.toMap()

        /** Text after a comma and [note] only add the cut, as for Mealie's food "walnuts" with note "chopped". */
        fun of(food: String, note: String = ""): CupWeight? {
            val main = food.replace(Parentheses, " ").substringBefore(',')
            val cut = words("${food.substringAfter(',', "")} $note").filter { it in Forms }
            return (words(main) + cut).takeIf { it.isNotEmpty() }?.let { ByWords[it] }
        }

        private fun words(text: String): Set<String> =
            text
                .lowercase(Locale.ROOT)
                .replace("'", "")
                .replace("’", "")
                .split(NonLetters)
                .filter { it.isNotEmpty() && it !in Neutral }
                .mapTo(mutableSetOf(), ::canonical)

        /** Folds "shredded" into "grated" and German inflections into their stem, "geriebener" into "gerieben". */
        private fun canonical(word: String) = if (word == "shredded") "grated" else Forms.firstOrNull { word.startsWith(it) } ?: word
    }
}
