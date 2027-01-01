package app.aroma.core.format

import java.util.Locale

/**
 * Writes the list's amounts into the steps, at each food's first naming: "Couscous kochen" reads "75 g Couscous kochen".
 * Skips a food when a step gives its own amount or uses only part of it, since a wrong amount is worse than none.
 * With [linked], a step takes only the amounts of the ingredients linked to it.
 */
internal fun stepAmounts(steps: List<StepWords>, linked: List<List<Int>>?, locale: Locale): List<List<StepAmount>> {
    val german = isGerman(steps, locale)
    val namings = steps.mapIndexed { index, step -> StepNamings(step, linked?.get(index), german).all() }
    val first =
        namings
            .flatten()
            .groupBy { it.part }
            .values
            .filter { all -> all.none { it.partly } }
            .map { it.first() }
    return namings.map { step -> step.filter { it in first }.flatMap { it.amounts } }
}

/** German capitalises nouns mid-sentence; with too few words, as in "Couscous kochen.", the app language decides. */
private fun isGerman(steps: List<StepWords>, locale: Locale): Boolean {
    val inside = steps.flatMap { step -> step.words.filter { it.written.length > 1 && !step.opensSentence(it) } }
    if (inside.size < EVIDENCE) return locale.language == Locale.GERMAN.language
    val capitals = inside.count { it.isCapitalised }
    return capitals >= 2 && capitals * CAPITALS_SHARE >= inside.size
}

/**
 * A naming of a food in a step, with the [amounts] to write there if it is the recipe's first.
 * If the step takes the food only [partly], as in "2 EL Öl" or "the remaining butter", no step gets the full amount.
 */
private class Naming(val part: FoodPart, val amounts: List<StepAmount> = emptyList(), val partly: Boolean = false)

private enum class Lead {
    /** Nothing: the list's amount may stand after them. */
    Open,

    /** Nothing, but an amount does not fit there: "Add the cold butter", "zum Mehl". */
    Closed,

    /** Half, all, none or some of a kind: "die Hälfte der Butter", "1 tbsp sunflower oil". An earlier step keeps its amount. */
    Share,

    /** The step gives its own: "2 EL Öl", "etwas Öl". */
    Own,
}

private enum class Follow {
    Open,

    /** The step gives its own amount right after: "Mehl (200 g)". */
    Own,

    /** The naming is part of a longer name: "Gurken-Slaw", "lemon juice". */
    Longer,
}

private enum class Place {
    /** "75 g Couscous". */
    Before,

    /** "Zwiebel (2)". */
    After,

    /** With what the list says beyond the name: "Knoblauch (2 Zehen)". */
    AfterWithName,
}

/**
 * Where the amount goes when a step names the food by [named], or null if it does not fit.
 * A count goes before its own noun in the same number ("2 Eier" fits "Eiern"), else in brackets: "Zwiebel (2)".
 * Other names take the list's words with it: "Schalotten (2 kleine Zwiebeln)", "Knoblauch (2 Zehen)".
 */
private fun FoodPart.place(named: List<NamedFood>): Place? {
    // The first names in a row are what the amount measures: "olive oil", "stückige Tomaten", "instant dry yeast".
    val row =
        generateSequence(names.firstOrNull() ?: return null) { last ->
            words.getOrNull(words.indexOf(last) + 1)?.takeIf { next ->
                (next.namesFood || next.isAdjective) && written.text.substring(last.end, next.start).all(Joining::contains)
            }
        }
    val measured = row.filter { it.namesFood }.toList()
    val noun = measured.last()
    if (shown.amount == null || written.text.take(measured.first().start).any(::isNumber)) return null
    if (!shown.unit.isNullOrBlank()) {
        // Only a noun takes a measure, not the "tomato" of "tomato paste". An adjective may follow it: "butter cold cubed".
        val nouns = measured.filter { it == noun || words[words.indexOf(it) + 1].isAdjective }
        return Place.Before.takeIf { named.any { it.name in nouns } }
    }
    val atNoun = named.filter { it.name == noun }
    if (named.none { it.name in measured }) return null
    // The line says more than the noun ("2 garlic cloves", "1 große Dose Tomaten"), so the amount alone would say too little.
    val saysMore = words.any { it !in measured && (it.namesFood || it.isUnit) } || written.text.drop(noun.end).any(::isNumber)
    return when {
        saysMore || measured.any { word -> named.none { it.name == word } } -> {
            Place.AfterWithName
        }

        atNoun.any { it.match == Match.Broader || it.said == noun.key || (written.isPlural && it.said == noun.key + "n") } -> {
            // Doubled, "1 Zwiebel" would read "2 Zwiebel".
            if (written.isPlural == shown.isPlural) Place.Before else Place.After
        }

        // The same noun in another number: "Zwiebel (2)" for "2 Zwiebeln".
        atNoun.any { it.match == Match.Same } -> {
            Place.After
        }

        else -> {
            Place.AfterWithName
        }
    }
}

private class StepNamings(private val step: StepWords, uses: List<Int>?, private val german: Boolean) {
    private val text = step.text

    private val named =
        step.named
            .mapValues { (_, foods) -> foods.filter { uses == null || it.food.index in uses } }
            .filterValues { it.isNotEmpty() }

    /** The words that name one food, rather than something made of it: "Paneerwürfel", "Hefewasser". */
    private val sure: Map<FoodWord, ListedFood> =
        named
            .filterValues { foods -> foods.distinctBy { it.food }.size == 1 && foods.any { it.match != Match.Built } }
            .mapValues { (_, foods) -> foods.first().food }

    fun all(): List<Naming> =
        named.flatMap { (word, foods) ->
            val food = sure[word]
            when {
                food == null -> foods.distinctBy { it.food }.map { Naming(it.part) }

                // Words in a row are one naming: "olive oil", "Lemon Curd".
                food == step.wordBefore(word.start)?.let(sure::get) -> emptyList()

                else -> listOf(naming(food, word))
            }
        }

    private fun naming(food: ListedFood, word: FoodWord): Naming {
        val name = generateSequence(word) { last -> step.wordAfter(last.end)?.takeIf { sure[it] == food } }.toList()
        val foods = name.flatMap(named::getValue).filter { it.match != Match.Built }
        val places = food.parts.mapNotNull { part -> part.place(foods.filter { it.part == part })?.let { part to it } }
        val part = places.firstOrNull()?.first ?: foods.first().part
        // Line words right before the name belong to it: "Weiße Schokolade", "the melted butter".
        val first = wordsBefore(word).takeWhile { it !in named && food.describes(it) }.lastOrNull() ?: word
        val last = name.last()
        val follow = follow(last.end)
        // In "Gurken-Slaw" or "lemon juice", the word names something made of the food.
        val hyphenated = text.getOrNull(first.start - 1) in Hyphens && text.getOrNull(first.start - 2)?.isLetter() == true
        if (hyphenated || follow == Follow.Longer) return Naming(part)
        val article = step.wordBefore(first.start)?.takeIf { it.key in Articles }
        val lead = lead(article ?: first, article)
        if (lead == Lead.Own || (lead != Lead.Share && follow == Follow.Own)) return Naming(part, partly = true)
        // German capitalises its nouns: "salzen" is a verb, not the "Salz" of the list.
        val verb = german && !last.isCapitalised && food.spelling(last)?.isCapitalised == true
        if (lead == Lead.Share || verb) return Naming(part)
        // An amount replaces the article, but German adjectives inflect for it: "50 g gehackten Walnüsse" would be wrong.
        val fits = article == null || if (german) article.key != "the" && first.isCapitalised else article.key == "the"
        val said = step.words.filter { it.start >= first.start && it.end <= last.end }
        return Naming(part, amounts(food, places, (article ?: first).start.takeIf { lead == Lead.Open && fits }, said))
    }

    private fun amounts(food: ListedFood, places: List<Pair<FoodPart, Place>>, start: Int?, said: List<FoodWord>): List<StepAmount> {
        val first = said.first()
        val end = said.last().end
        val (part, place) = places.singleOrNull() ?: return inBrackets(food, places.map { it.first }, end)
        return when {
            place == Place.AfterWithName -> {
                val more = part.shown.text.beyond(said)
                listOf(StepAmount(end, end, food.index, part.shown, then = "$more)", before = " ("))
            }

            // After an adjective or a verb, the amount follows the noun: "die gehackten Walnüsse (50 g)".
            place == Place.After || start == null -> {
                listOf(StepAmount(end, end, food.index, part.shown, then = ")", before = " ("))
            }

            // A word capitalised only because it opens the sentence takes the line's spelling: "Weiße Schokolade".
            first.isCapitalised && food.spelling(first)?.isCapitalised == false && step.opensSentence(first) -> {
                listOf(StepAmount(start, start + 1, food.index, part.shown, then = " " + first.key.first()))
            }

            else -> {
                listOf(StepAmount(start, first.start, food.index, part.shown))
            }
        }
    }

    /** A word naming both foods of "2 Tomaten oder 100 g passierte Tomaten" lists both. */
    private fun inBrackets(food: ListedFood, parts: List<FoodPart>, end: Int): List<StepAmount> {
        val at = parts.map(food.parts::indexOf)
        if (at.zipWithNext().any { (one, next) -> next != one + 1 }) return emptyList()
        return at.map { index ->
            val line = food.parts[index].shown
            val then = " " + line.text + if (index == at.last()) ")" else food.joiners[index]
            StepAmount(end, end, food.index, line, then, before = if (index == at.first()) " (" else "")
        }
    }

    private fun lead(first: FoodWord, article: FoodWord?): Lead {
        val before = step.lastSignBefore(first.start) ?: return Lead.Open
        val word =
            step.wordBefore(first.start)
                ?: return if (isNumber(text[before]) || step.endsUnit(before)) Lead.Own else Lead.Open
        return when {
            // A duration belongs to the step: "Nach 10 Minuten die Sahne zugeben".
            step.durations.any { it.end == word.end } -> Lead.Open

            text.getOrNull(word.start - 1)?.isDigit() == true || (word.isUnit && !isVerb(word, article)) -> Lead.Own

            word.givesAmount -> share(word)

            word.key in Contracted -> Lead.Closed

            article?.key == "the" || word.key in FoodWords.Joiners -> Lead.Open

            // English steps open with a verb ("Add flour"); a word mid-sentence may be an adjective.
            article == null && !german -> if (step.opensSentence(word) && !word.mayDescribe) Lead.Open else afterAdjective(word)

            !word.isCapitalised || step.opensSentence(word) -> if (word.isInflected) afterAdjective(word) else Lead.Open

            // Mid-sentence German nouns are measures ("einen Schuss Milch") unless they end a place ("In einer Schüssel Mehl").
            endsPlace(word) -> Lead.Open

            else -> share(word)
        }
    }

    /** After an [adjective] no amount fits, nor is one needed if the step has its own: "3 EL kaltes Wasser", "1 tbsp sunflower oil". */
    private fun afterAdjective(adjective: FoodWord): Lead {
        val before = step.wordBefore(adjective.start)
        val mayMeasure = before == null || before.isUnit || before.givesAmount || before.mayDescribe
        return if (mayMeasure && lead(adjective, null) in setOf(Lead.Own, Lead.Share)) Lead.Share else Lead.Closed
    }

    private fun follow(end: Int): Follow {
        if (text.getOrNull(end) in Hyphens && text.getOrNull(end + 1)?.isLetter() == true) return Follow.Longer
        val next = step.firstSignFrom(end) ?: return Follow.Open
        val word = step.wordAfter(end)
        return when {
            // A German noun right after another makes one name with it: "Tomaten Mozzarella".
            word != null && german -> if (word.isCapitalised) Follow.Longer else Follow.Open

            word != null -> if (word.key in Followers || word.isAdverb) Follow.Open else Follow.Longer

            // "Zwiebeln 5 Minuten dünsten" names a time. Any other number gives an amount.
            isNumber(text[next]) -> if (step.durations.any { it.start == next }) Follow.Open else Follow.Own

            text[next] == '(' && step.firstSignFrom(next + 1)?.let { isNumber(text[it]) } == true -> Follow.Own

            else -> Follow.Open
        }
    }

    /** English units are verbs too: "Slice the onions", "Pound chicken breasts". */
    private fun isVerb(unit: FoodWord, article: FoodWord?) = article?.key == "the" || (!german && step.opensSentence(unit))

    /** Whether [noun] ends a place, like "Schüssel" in "In einer Schüssel Mehl und Zucker mischen". */
    private fun endsPlace(noun: FoodWord): Boolean {
        // Adjectives may stand between, as in "In einer zweiten Schüssel".
        val word = wordsBefore(noun).firstOrNull { it.key in Contracted || it.isDeterminer || it.isCapitalised } ?: return false
        return word.key in Contracted || (word.isDeterminer && step.wordBefore(word.start)?.key in Places)
    }

    private fun share(word: FoodWord): Lead =
        if ((sequenceOf(word) + wordsBefore(word)).take(SHARE_WORDS).any { it.stem in WholeWords }) Lead.Share else Lead.Own

    private fun wordsBefore(word: FoodWord): Sequence<FoodWord> =
        generateSequence(step.wordBefore(word.start)) { step.wordBefore(it.start) }
}

/**
 * What these words of the list say after an amount beyond the ones the step has just [said]: the "cloves" of "garlic cloves",
 * the "Zehen" of "Knoblauchzehen".
 */
private fun String.beyond(said: List<FoodWord>): String {
    val more =
        Word.replace(this) { match ->
            val word = match.value.lowercase(Locale.ROOT)
            if (said.any { it.stem == FoodWords.stem(word) }) return@replace ""
            val pieces = said.firstNotNullOfOrNull { FoodWords.pieces(word, it.key, it.stem) }?.removePrefix("n")
            pieces?.takeIf(FoodWords::isPieces)?.replaceFirstChar(Char::titlecase) ?: match.value
        }
    // Without its noun, "1 red bell pepper" would read "1 red bell". The "2 stalks" of "2 stalks celery" need none.
    val noun = FoodWords.of(this).lastOrNull()?.stem
    val last = FoodWords.of(more).lastOrNull()
    if (last?.namesFood == true && !FoodWords.isPieces(last.key) && said.any { it.stem == noun }) return " $this"
    val words = more.split(' ').filter { it.isNotEmpty() }.dropLastWhile { it == "of" }
    return words.joinToString("") { if (it.first() == ',') it else " $it" }
}

private val Word = Regex("""\p{L}[\p{L}\p{M}-]*""")

private fun StepWords.opensSentence(word: FoodWord): Boolean {
    val before = lastSignBefore(word.start) ?: return true
    return text[before] in SentenceEnds && !endsUnit(before)
}

/** The dot of "1 Teel. Salz" ends a unit, not a sentence. */
private fun StepWords.endsUnit(dot: Int) = text[dot] == '.' && words.any { it.end == dot && it.isUnit }

private fun ListedFood.describes(word: FoodWord): Boolean =
    word.key.length >= FoodWords.MIN_NAME &&
        spelling(word) != null &&
        !word.isUnit &&
        word.key !in Articles &&
        word.key !in FoodWords.Joiners &&
        !word.givesAmount

private val FoodWord.givesAmount get() = key in DurationDetector.NumberWords || stem in GivingWords

private val FoodWord.isDeterminer get() = key in Articles || key in DurationDetector.NumberWords || key == "einem"

/** Whether it may be an adjective: "fresh", "melted" or "boiling", but not "bring" or "shred". */
private val FoodWord.mayDescribe get() = isAdjective || isParticiple || (key.length > 5 && key.endsWith("ing"))
private val FoodWord.isAdverb get() = key.length > 3 && key.endsWith("ly")
private val FoodWord.isInflected get() = key.length > 3 && listOf("e", "en", "er", "es", "em").any(key::endsWith)

private fun isNumber(char: Char) = char.isDigit() || char in GlyphValues

private const val SHARE_WORDS = 3

/** Steps are German if at least one in this many words mid-sentence is capitalised. */
private const val CAPITALS_SHARE = 6
private const val EVIDENCE = 8

private val Hyphens = setOf('-', '‐', '‑')
private val Joining = Spaces + Hyphens + ','
private val SentenceEnds = setOf('.', '!', '?', ':', ';', '\n', '\r', '•')

/** Articles an amount may replace: "den Zucker" reads "240 g Zucker". */
private val Articles = words("the der die das den dem")

/** After a food, these go on with the sentence rather than form a longer name like "lemon juice". */
private val Followers = FoodWords.Joiners + words("until till then as while if so but together before after at from by")
private val Places = setOf("in", "auf")

/** Prepositions that hold the article, so no amount fits after them: "zum Mehl (500 g)", not "zum 500 g Mehl". */
private val Contracted = words("am ans aufs beim fürs im ins übers unters zum zur")

private val GivingWords =
    FoodWords.stems(
        """
        einem eines kein ohne etwas wenig viel mehr noch halb restlich übrig weitere zusätzlich alle von vom des
        no without some more less little bit enough half remaining leftover reserved another additional extra all any of
        """,
    )

private val WholeWords =
    FoodWords.stems("kein ohne hälfte drittel viertel alle ganze gesamte no none without half third quarter all whole entire")
