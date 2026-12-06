package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.Recipe
import java.util.Locale

/**
 * Replaces step text [start] until [end] with [before], the measure of [line], and [then].
 * Bracketed amounts after a noun have an empty range: [before] opens the bracket and [then] closes it.
 */
data class StepAmount(
    val start: Int,
    val end: Int,
    val ingredient: Int,
    val line: IngredientLine,
    val then: String = " ",
    val before: String = "",
)

/** [steps] is the step text as displayed; see [StepAmounts]. */
fun Recipe.stepAmounts(steps: List<String>, scale: Double, locale: Locale, system: MeasureSystem): List<List<StepAmount>> =
    StepAmounts.of(ingredients, steps, linkedIngredients(), scale, locale, system)

/**
 * Writes list amounts into steps at each food's first naming, so "Couscous kochen" reads "75 g Couscous kochen".
 * Skips a food when a step gives its own amount or uses only part of it, since a wrong amount is worse than none.
 */
object StepAmounts {
    /** [uses] holds each step's linked ingredients, or is null if there are none and any step may name any. */
    fun of(
        ingredients: List<Ingredient>,
        steps: List<String>,
        uses: List<List<Int>>?,
        scale: Double,
        locale: Locale,
        system: MeasureSystem,
    ): List<List<StepAmount>> {
        val foods = ingredients.map { Food(it, scale, locale, system) }
        val texts = steps.map(::StepText)
        val german = isGerman(texts, locale)
        val names = foods.map { it.names }
        val namings =
            texts.flatMapIndexed { step, text ->
                text.namings(step, foods, names, uses?.let { it.getOrNull(step).orEmpty() }, german)
            }
        // Group by line part, so "Ingwer" in "2 Knoblauchzehen und 2 cm Ingwer" gets its own first naming.
        val amounts = namings.groupBy { it.ingredient to it.part }.values.flatMap(::amounts)
        return steps.indices.map { step -> amounts.filter { it.first == step }.map { it.second }.sortedBy { it.start } }
    }

    /** Amounts for the first naming, none if it gives its own share or a later naming uses only part. */
    private fun amounts(namings: List<Naming>): List<Pair<Int, StepAmount>> {
        val ordered = namings.sortedWith(compareBy({ it.step }, { it.start }))
        val first = ordered.first()
        if (first.share != null || ordered.drop(1).any { it.share == Share.Part }) return emptyList()
        return first.amounts.map { first.step to it }
    }

    /** German capitalises nouns mid-sentence; with too few words, as in "Couscous kochen.", the app language decides. */
    private fun isGerman(texts: List<StepText>, locale: Locale): Boolean {
        val inside = texts.flatMap { text -> text.words.filter { it.value.length > 1 && !text.opensSentence(it) } }
        if (inside.size < EVIDENCE) return locale.language == Locale.GERMAN.language
        val capitals = inside.count { it.value.first().isUpperCase() }
        return capitals >= 2 && capitals * CAPITALS_SHARE >= inside.size
    }
}

/** A naming of a line [part] in a step; [amounts] apply only at the first naming, and not if [share] is set. */
private class Naming(
    val ingredient: Int,
    val step: Int,
    val start: Int,
    val end: Int,
    val part: Int = 0,
    val share: Share? = null,
    val amounts: List<StepAmount> = emptyList(),
)

/** What a step's own amount or share implies for the ingredient's other namings. */
private enum class Share {
    /** Half, all or none, which leaves other namings alone: "die Hälfte der Butter", "kein zusätzliches Mehl". */
    Whole,

    /** The recipe uses it in parts, so no naming gets the full amount: "2 EL Öl", "etwas Öl", "the remaining butter". */
    Part,
}

/** What precedes a naming and whether an amount may go there. */
private sealed interface Lead {
    /** The amount goes right before the naming. */
    data object Open : Lead

    /** The amount takes the place of the article at [start]. */
    data class Article(val start: Int) : Lead

    /** The step gives its own amount or share. */
    data class Gives(val share: Share) : Lead

    /** An amount would not fit the sentence here, so it follows the naming in brackets. */
    data object Closed : Lead
}

private sealed interface Follow {
    /** The sentence goes on. */
    data object Open : Follow

    /** The step gives an amount right after: "Mehl (200 g)". */
    data object Gives : Follow

    /** The naming is part of a longer name ending in [word]: "Gurken-Slaw", "lemon juice". */
    data class Longer(val word: String) : Follow
}

/** What borders a position in a step. */
private sealed interface Side {
    /** The start or end of the text or of a sentence. */
    data object Edge : Side

    /** Punctuation within a sentence, such as a comma or a bracket. */
    data object Mark : Side

    /** A number, as the "2" of "2 EL Öl", or a unit ending in a dot. */
    data object Number : Side

    /** A word joined by a hyphen, as the "Slaw" of "Gurken-Slaw". */
    class Joined(val word: MatchResult) : Side

    /** A word with only spaces between. */
    class Word(val word: MatchResult) : Side
}

/** Where a [part]'s amount goes in a step that names it. */
private sealed interface Fit {
    val part: Part

    /** Before the naming, as in "75 g Couscous". */
    class Before(override val part: Part) : Fit

    /** In brackets after the naming, with the list's words if [own]: "(2 Knoblauchzehen)". */
    class After(override val part: Part, val own: Boolean) : Fit
}

/** An ingredient as the list shows it, split into the foods it names. */
private class Food(
    ingredient: Ingredient,
    scale: Double,
    locale: Locale,
    system: MeasureSystem,
) {
    private val line = IngredientFormatter.format(ingredient, scale, locale, system)

    /**
     * One per food with its own amount, as in "2 Knoblauchzehen und 2 cm Ingwer".
     * A food without one, like "Öl" in "3 EL Ghee oder Öl", stays in the part before.
     */
    val parts: List<Part> =
        run {
            val name = name(line.text)
            val joins =
                if (ingredient.isParsed) emptyList() else Joins.findAll(name).filter { owns(name.substring(it.range.last + 1)) }.toList()
            val first = name.substring(0, joins.firstOrNull()?.range?.first ?: name.length)
            val parts = mutableListOf(Part(line.copy(text = first.trim()), written(ingredient), scale, offset = 0))
            joins.forEachIndexed { index, join ->
                parts[index].joiner = " ${join.groupValues[1]} "
                val text = name.substring(join.range.last + 1, joins.getOrNull(index + 1)?.range?.first ?: name.length).trim()
                val own = IngredientFormatter.freeText(text, 0.0, scale, locale, system)
                parts += Part(own, LeadingQuantityParser.parse(text)?.value ?: 0.0, scale, offset = parts.sumOf { it.names.size })
            }
            parts
        }

    /** Name words of all parts in order, as [StepLinks] reads them. */
    val names: List<String> = parts.flatMap { it.names }

    /** Capitalisation of each word in the line, keyed by stem. */
    private val capitals: Map<String, Boolean> =
        buildMap {
            StepLinks.Word.findAll(listOfNotNull(line.text, line.note).joinToString(" ")).forEach {
                putIfAbsent(StepLinks.stem(it.value.lowercase(Locale.ROOT)), it.value.first().isUpperCase())
            }
        }

    /** Null when the line lacks [word]. */
    fun capitalised(word: String): Boolean? = capitals[StepLinks.stem(word.lowercase(Locale.ROOT))]

    /** Whether [word] before a naming belongs to the line's name, like "weiße" in "Weiße Schokolade". */
    fun describes(word: String): Boolean {
        val key = word.lowercase(Locale.ROOT)
        return key.length >= MIN_WORD && capitalised(key) != null && !isUnit(key) && key !in ARTICLES && key !in JOINERS && !gives(key)
    }

    /** Maps an index into [names] to the index of its part in [parts]. */
    fun partOf(name: Int): Int = parts.indexOfLast { it.offset <= name }

    /** How each part named by the step's words in [named] takes its amount. */
    fun fits(named: List<Pair<String, StepLinks.Mention>>): List<Fit> =
        parts.mapIndexedNotNull { index, part ->
            part.fit(
                named.filter { partOf(it.second.name) == index }.map { (word, mention) ->
                    Triple(word, mention.name - part.offset, mention.match)
                },
            )
        }

    /** The amount as the recipe gives it, before scaling. */
    private fun written(ingredient: Ingredient): Double =
        if (ingredient.isParsed) {
            ingredient.quantity
        } else {
            LeadingQuantityParser
                .parse(
                    ingredient.note
                        .withoutPictographs()
                        .trim(),
                )?.value
                ?: ingredient.quantity
        }

    private companion object {
        val Joins = Regex("""\s+(und|oder|bzw\.|and|or|&)\s+""", RegexOption.IGNORE_CASE)

        /** Text before a comma or bracket: "frische Hefe" of "frische Hefe (= ca. 21 g)". */
        fun name(text: String) =
            text
                .withoutPictographs()
                .substringBefore(',')
                .substringBefore('(')

        /** Whether [text] starts with its own amount, like "2 cm Ingwer". */
        fun owns(text: String) = LeadingQuantityParser.parse(text.trim()) != null
    }
}

/** One food of a line; its name words start at [offset] among the line's, and [written] is its unscaled amount. */
private class Part(
    val line: IngredientLine,
    written: Double,
    scale: Double,
    val offset: Int,
) {
    /** What joins it to the next part of the line, as " oder ". */
    var joiner: String = ""

    /** The name after the amount, such as "passierte Tomaten". */
    val text: String = line.text
    private val words: List<MatchResult> = StepLinks.Word.findAll(text).toList()
    private val keys: List<String> = words.map { it.value.lowercase(Locale.ROOT) }
    private val nameAt: List<Int> = keys.indices.filter { index -> StepLinks.names(keys[index]) }

    val names: List<String> = nameAt.map { index -> keys[index] }

    /** The first consecutive name words, which name what the amount measures: "olive oil", "stückige Tomaten". */
    private val run: IntRange? =
        nameAt.firstOrNull()?.let { first ->
            var last = first
            while (last + 1 in nameAt &&
                text.substring(words[last].range.last + 1, words[last + 1].range.first).all { it in JOINING }
            ) {
                last++
            }
            first..last
        }

    /** A unitless count, as in "2 Eier". */
    private val counts = line.unit.isNullOrBlank()

    /** Whether scaling keeps singular or plural, since "1 Zwiebel" doubled would read "2 Zwiebel". */
    private val keepsNumber = (written > 1) == (written * scale > 1)

    /**
     * A count goes before its own noun in the same number ("2 Eier" fits "Eiern"), else in brackets: "Zwiebel (2)".
     * Other names take the list's words: "Knoblauch (2 Knoblauchzehen)". Null where the amount does not fit.
     */
    fun fit(named: List<Triple<String, Int, StepLinks.Match>>): Fit? {
        val run = run ?: return null
        if (named.isEmpty() || line.amount == null || text.substring(0, words[run.first].range.first).any(::isNumber)) return null
        val covered = named.map { nameAt[it.second] }.toSet()
        if (!counts) return if (run.last in covered) Fit.Before(this) else null
        val alone =
            (run.last + 1 until words.size).none { StepLinks.names(keys[it]) || isUnit(keys[it]) } &&
                text.substring(words[run.last].range.last + 1).none(::isNumber)
        val noun = keys[run.last]
        val atNoun = named.filter { nameAt[it.second] == run.last }
        return when {
            !run.all { it in covered } -> {
                if (covered.any { it in run }) Fit.After(this, own = true) else null
            }

            // The line goes on ("2 garlic cloves"), so the amount alone would say too little.
            !alone -> {
                Fit.After(this, own = true)
            }

            atNoun.any { (word, _, match) -> match == StepLinks.Match.Broader || word == noun || word == noun + "n" } -> {
                if (keepsNumber) Fit.Before(this) else Fit.After(this, own = false)
            }

            // The same noun in another number: "Zwiebel (2)" for "2 Zwiebeln".
            atNoun.any { (word, _, match) ->
                match == StepLinks.Match.Same && StepLinks.stem(word) == StepLinks.stem(noun)
            } -> {
                Fit.After(this, own = false)
            }

            else -> {
                Fit.After(this, own = true)
            }
        }
    }
}

private class StepText(val text: String) {
    val words = StepLinks.Word.findAll(text).toList()
    private val startingAt = words.indices.associateBy { words[it].range.first }
    private val endingAt = words.indices.associateBy { words[it].range.last + 1 }
    private val durations = DurationDetector.detect(text)

    val stems = words.map { StepLinks.stem(it.value.lowercase(Locale.ROOT)) }.toSet()

    /** Namings of [foods] in this step, limited to [uses] unless null. */
    fun namings(
        step: Int,
        foods: List<Food>,
        names: List<List<String>>,
        uses: List<Int>?,
        german: Boolean,
    ): List<Naming> {
        val byWord =
            StepLinks
                .mentions(names, text)
                .filter { uses == null || it.ingredient in uses }
                .groupBy { startingAt.getValue(it.range.first) }
        val namings = mutableListOf<Naming>()
        val own = sortedMapOf<Int, MutableList<Int>>()
        byWord.forEach { (index, mentions) ->
            val ingredients = mentions.map { it.ingredient }.distinct()
            val word = words[index]
            if (ingredients.size > 1) {
                // An ambiguous word gets no amount but counts as a use of both ingredients.
                mentions.distinctBy { it.ingredient }.forEach {
                    namings += Naming(it.ingredient, step, word.range.first, word.range.last + 1, foods[it.ingredient].partOf(it.name))
                }
            } else {
                own.getOrPut(ingredients.single()) { mutableListOf() } += index
            }
        }
        own.forEach { (ingredient, indexes) -> namings += namingsOf(ingredient, step, indexes.sorted(), byWord, foods[ingredient], german) }
        return namings
    }

    private fun namingsOf(
        ingredient: Int,
        step: Int,
        indexes: List<Int>,
        byWord: Map<Int, List<StepLinks.Mention>>,
        food: Food,
        german: Boolean,
    ): List<Naming> {
        val plain = indexes.filter { index -> byWord.getValue(index).any { it.match != StepLinks.Match.Built } }
        // Built words name something made of the food: "Paneerwürfel", "Hefewasser".
        val built =
            (indexes - plain.toSet()).map { index ->
                val word = words[index]
                Naming(ingredient, step, word.range.first, word.range.last + 1, food.partOf(byWord.getValue(index).first().name))
            }
        // Consecutive name words are one naming: "olive oil", "Lemon Curd".
        val runs = mutableListOf<IntRange>()
        plain.forEach { index ->
            val last = runs.lastOrNull()
            if (last != null && last.last == index - 1 &&
                spaced(index - 1)
            ) {
                runs[runs.lastIndex] = last.first..index
            } else {
                runs += index..index
            }
        }
        return built + runs.map { naming(ingredient, step, it, byWord, food, german) }
    }

    private fun naming(
        ingredient: Int,
        step: Int,
        run: IntRange,
        byWord: Map<Int, List<StepLinks.Mention>>,
        food: Food,
        german: Boolean,
    ): Naming {
        var first = run.first
        // Line words right before the name belong to it: "Weiße Schokolade", "the melted butter".
        while (first > 0 && first - 1 !in byWord && spaced(first - 1) && food.describes(words[first - 1].value)) first--
        val start = words[first].range.first
        val end = words[run.last].range.last + 1
        val named =
            run.flatMap { index ->
                byWord.getValue(index).filter { it.match != StepLinks.Match.Built }.map { words[index].value.lowercase(Locale.ROOT) to it }
            }
        val fits = food.fits(named)
        val part = fits.firstOrNull()?.let { food.parts.indexOf(it.part) } ?: food.partOf(named.first().second.name)
        val before = before(start)
        val follow = follow(end, german)
        // Inside a longer name ("Gurken-Slaw", "lemon juice"), the word names something made of the food.
        if (before is Side.Joined || follow is Follow.Longer) return Naming(ingredient, step, start, end, part)
        val lead = lead(before, words[first], german)
        val share = (lead as? Lead.Gives)?.share ?: Share.Part.takeIf { follow == Follow.Gives }
        val head = words[run.last].value
        // German capitalises its nouns: "salzen" is a verb, not the "Salz" of the list.
        val verb = german && head.first().isLowerCase() && food.capitalised(head) == true
        val amounts = if (share != null || verb) emptyList() else amountsAt(lead, start, end, words[first], ingredient, food, fits)
        return Naming(ingredient, step, start, end, part, share, amounts)
    }

    private fun amountsAt(
        lead: Lead,
        start: Int,
        end: Int,
        first: MatchResult,
        ingredient: Int,
        food: Food,
        fits: List<Fit>,
    ): List<StepAmount> {
        val fit = fits.singleOrNull() ?: return alternatives(end, ingredient, food, fits)
        val line = fit.part.line
        val amount =
            when {
                fit is Fit.After -> {
                    StepAmount(end, end, ingredient, line, then = (if (fit.own) " " + fit.part.text else "") + ")", before = " (")
                }

                lead is Lead.Article -> {
                    StepAmount(lead.start, start, ingredient, line)
                }

                lead == Lead.Open -> {
                    // A word capitalised only because it opens the sentence takes the line's spelling: "Weiße Schokolade".
                    val initial = first.value.first()
                    if (initial.isUpperCase() && food.capitalised(first.value) == false && opensSentence(first)) {
                        StepAmount(start, start + 1, ingredient, line, " " + initial.lowercase())
                    } else {
                        StepAmount(start, start, ingredient, line)
                    }
                }

                // After an adjective or a verb, the amount follows the noun: "die gehackten Walnüsse (50 g)".
                else -> {
                    StepAmount(end, end, ingredient, line, then = ")", before = " (")
                }
            }
        return listOf(amount)
    }

    /** A word naming both foods of "2 Tomaten oder 100 g passierte Tomaten" lists both in brackets. */
    private fun alternatives(end: Int, ingredient: Int, food: Food, fits: List<Fit>): List<StepAmount> {
        val at = fits.map { food.parts.indexOf(it.part) }
        if (at.isEmpty() || at.zipWithNext().any { (one, next) -> next != one + 1 }) return emptyList()
        return fits.mapIndexed { index, fit ->
            val last = index == fits.lastIndex
            val then = " " + fit.part.text + if (last) ")" else fit.part.joiner
            StepAmount(end, end, ingredient, fit.part.line, then = then, before = if (index == 0) " (" else "")
        }
    }

    private fun lead(before: Side, first: MatchResult, german: Boolean): Lead =
        when (before) {
            Side.Edge, Side.Mark -> {
                Lead.Open
            }

            Side.Number -> {
                Lead.Gives(Share.Part)
            }

            is Side.Joined -> {
                Lead.Closed
            }

            is Side.Word -> {
                if (before.word.value.lowercase(Locale.ROOT) in
                    ARTICLES
                ) {
                    article(before.word, first, german)
                } else {
                    afterWord(before.word, german, Lead.Open)
                }
            }
        }

    /** [open] is the lead to use where an amount reads well after [word]. */
    private fun afterWord(word: MatchResult, german: Boolean, open: Lead): Lead {
        val key = word.value.lowercase(Locale.ROOT)
        return when {
            isUnit(key) || text.getOrNull(word.range.first - 1)?.isDigit() == true -> Lead.Gives(Share.Part)

            gives(key) -> Lead.Gives(share(word))

            key in JOINERS || durations.any { it.end == word.range.last + 1 } -> open

            // Mid-sentence German nouns are measures ("einen Schuss Milch") unless they end a place ("In einer Schüssel Mehl").
            german && word.value.first().isUpperCase() && !opensSentence(word) -> if (endsPlace(word)) open else Lead.Gives(share(word))

            german -> if (inflected(key)) Lead.Closed else open

            // English steps open with a verb ("Add flour"); a word mid-sentence may be an adjective.
            opensSentence(word) && !describing(key) -> open

            else -> Lead.Closed
        }
    }

    /** Whether the amount may replace [article] before the naming. */
    private fun article(article: MatchResult, first: MatchResult, german: Boolean): Lead {
        val english = article.value.equals("the", ignoreCase = true)
        // German adjectives inflect for the article: "die gehackten Walnüsse" cannot become "50 g gehackten Walnüsse".
        val fits = english != german && !(german && first.value.first().isLowerCase())
        val replace = if (fits) Lead.Article(article.range.first) else Lead.Closed
        return when (val before = before(article.range.first)) {
            Side.Edge, Side.Mark -> {
                replace
            }

            Side.Number -> {
                Lead.Gives(Share.Part)
            }

            is Side.Joined -> {
                Lead.Closed
            }

            is Side.Word -> {
                val key = before.word.value.lowercase(Locale.ROOT)
                when {
                    !english -> afterWord(before.word, german = true, replace)
                    isUnit(key) -> Lead.Gives(Share.Part)
                    gives(key) -> Lead.Gives(share(before.word))
                    else -> replace
                }
            }
        }
    }

    private fun follow(end: Int, german: Boolean): Follow =
        when (val after = after(end)) {
            Side.Number -> {
                Follow.Gives
            }

            is Side.Joined -> {
                Follow.Longer(after.word.value)
            }

            is Side.Word -> {
                val word = after.word.value
                val key = word.lowercase(Locale.ROOT)
                when {
                    // A German noun right after another makes one name with it: "Tomaten Mozzarella".
                    german -> if (word.first().isUpperCase()) Follow.Longer(word) else Follow.Open

                    key in FOLLOWERS || (key.length > MIN_WORD && key.endsWith("ly")) -> Follow.Open

                    else -> Follow.Longer(word)
                }
            }

            else -> {
                Follow.Open
            }
        }

    /** Whether [noun] ends a place, like "Schüssel" in "In einer Schüssel Mehl und Zucker mischen". */
    private fun endsPlace(noun: MatchResult): Boolean {
        var index = startingAt.getValue(noun.range.first) - 1
        while (index >= 0 && spaced(index)) {
            val key = words[index].value.lowercase(Locale.ROOT)
            when {
                key in PLACED -> {
                    return true
                }

                key in ARTICLES || key in DurationDetector.numberWords || key == "einem" -> {
                    return index > 0 && spaced(index - 1) && words[index - 1].value.lowercase(Locale.ROOT) in PLACES
                }

                // An adjective between, as in "In einer zweiten Schüssel".
                words[index].value.first().isLowerCase() -> {
                    index--
                }

                else -> {
                    return false
                }
            }
        }
        return false
    }

    /** Looks back up to [SHARE_WORDS] words from [word] for a [WHOLE] word; anything else is a [Share.Part]. */
    private fun share(word: MatchResult): Share {
        var index = startingAt.getValue(word.range.first)
        repeat(SHARE_WORDS) {
            if (StepLinks.stem(words[index].value.lowercase(Locale.ROOT)) in WHOLE) return Share.Whole
            if (index == 0 || !spaced(index - 1)) return Share.Part
            index--
        }
        return Share.Part
    }

    fun opensSentence(word: MatchResult): Boolean = before(word.range.first) == Side.Edge

    /** Whether only spaces separate word [index] from the next. */
    private fun spaced(index: Int): Boolean {
        val gap = text.substring(words[index].range.last + 1, words[index + 1].range.first)
        return gap.isNotEmpty() && gap.all { it in SPACES }
    }

    private fun before(position: Int): Side {
        if (text.getOrNull(position - 1).isAny(HYPHENS) && text.getOrNull(position - 2)?.isLetter() == true) {
            return Side.Joined(words[endingAt.getValue(position - 1)])
        }
        var index = position - 1
        while (index >= 0 && text[index] in SPACES) index--
        val char = text.getOrNull(index) ?: return Side.Edge
        return when {
            char.isLetter() -> Side.Word(words[endingAt.getValue(index + 1)])

            isNumber(char) -> Side.Number

            // The dot of "1 Teel. Salz" ends a unit, not a sentence.
            char == '.' && text.getOrNull(index - 1)?.isLetter() == true &&
                isUnit(words[endingAt.getValue(index)].value.lowercase(Locale.ROOT)) -> Side.Number

            char in SENTENCE_ENDS -> Side.Edge

            else -> Side.Mark
        }
    }

    private fun after(position: Int): Side {
        if (text.getOrNull(position).isAny(HYPHENS) && text.getOrNull(position + 1)?.isLetter() == true) {
            return Side.Joined(words[startingAt.getValue(position + 1)])
        }
        var index = position
        while (index < text.length && text[index] in SPACES) index++
        val char = text.getOrNull(index) ?: return Side.Edge
        return when {
            char.isLetter() -> Side.Word(words[startingAt.getValue(index)])

            // A duration belongs to the step ("Zwiebeln 5 Minuten dünsten"); other numbers give an amount.
            isNumber(char) -> if (durations.any { it.start == index }) Side.Mark else Side.Number

            char == '(' && text
                .substring(index + 1)
                .trimStart()
                .firstOrNull()
                ?.let(::isNumber) == true -> Side.Number

            char in SENTENCE_ENDS -> Side.Edge

            else -> Side.Mark
        }
    }
}

/** Whether [key] gives an amount or share: a number word, "etwas", "remaining", "ohne". */
private fun gives(key: String) = key in DurationDetector.numberWords || StepLinks.stem(key) in GIVES

private fun isUnit(key: String) = key.trimEnd('.') in IngredientFormatter.KNOWN_UNITS || Measures.named(key, null) != null

/** Whether an English word describes rather than acts, like "fresh", "melted" or "boiling". */
private fun describing(key: String) = StepLinks.describes(key) || (key.length > LONG_WORD && (key.endsWith("ed") || key.endsWith("ing")))

/** German adjective or pronoun endings before a noun: "kalte", "gehackten", "diese". */
private fun inflected(key: String) = key.length > MIN_WORD && (key.endsWith("e") || (key.dropLast(1).endsWith("e") && key.last() in "nrsm"))

private fun isNumber(char: Char) = char.isDigit() || char in GLYPH_VALUES

private fun Char?.isAny(chars: Set<Char>) = this != null && this in chars

private const val MIN_WORD = 3

/** Words to look back for a [WHOLE] word, enough for "kein zusätzliches Mehl". */
private const val SHARE_WORDS = 3

/** Longer than "Bring" or "Shred", so "-ed" and "-ing" words like "melted" or "boiling" read as descriptive. */
private const val LONG_WORD = 5

/** Steps are German if at least one in this many mid-sentence words is capitalised. */
private const val CAPITALS_SHARE = 6

/** Minimum mid-sentence words for the capitalisation test. */
private const val EVIDENCE = 8

private val SPACES = setOf(' ', '\t', ' ', ' ')
private val HYPHENS = setOf('-', '‐', '‑')

/** What may stand between the words of one name: "olive oil", "Low-Carb-Tortillas". */
private val JOINING = SPACES + HYPHENS
private val SENTENCE_ENDS = setOf('.', '!', '?', ':', ';', '\n', '\r', '•')

/** Articles an amount may replace: "den Zucker" reads "240 g Zucker". */
private val ARTICLES = setOf("the", "der", "die", "das", "den", "dem")

/** An amount reads naturally after these: "und 2 EL Öl", "mit 100 ml Sahne", "with 2 eggs". */
private val JOINERS =
    setOf(
        "und",
        "oder",
        "sowie",
        "mit",
        "in",
        "auf",
        "aus",
        "über",
        "unter",
        "zu",
        "für",
        "and",
        "or",
        "plus",
        "with",
        "into",
        "onto",
        "on",
        "over",
        "to",
        "for",
    )

/** After a food, these continue the sentence rather than form a longer name like "lemon juice". */
private val FOLLOWERS =
    JOINERS + setOf("until", "till", "then", "as", "while", "if", "so", "but", "together", "before", "after", "at", "from", "by")

/** Place prepositions an amount may follow ("In einer Schüssel Mehl"); [PLACED] have the article merged in. */
private val PLACES = setOf("in", "auf")
private val PLACED = setOf("im", "ins", "aufs")

/** Stems of non-number words that give an amount or share. */
private val GIVES =
    listOf(
        "einem",
        "eines",
        "kein",
        "ohne",
        "etwas",
        "wenig",
        "viel",
        "mehr",
        "noch",
        "halb",
        "restlich",
        "übrig",
        "weitere",
        "zusätzlich",
        "alle",
        "von",
        "vom",
        "des",
        "no",
        "without",
        "some",
        "more",
        "less",
        "little",
        "bit",
        "enough",
        "half",
        "remaining",
        "leftover",
        "reserved",
        "another",
        "additional",
        "extra",
        "all",
        "any",
        "of",
    ).map(StepLinks::stem).toSet()

/** Stems of words for a share of the whole, or none: "die Hälfte", "kein", "all the". */
private val WHOLE =
    listOf(
        "kein",
        "keine",
        "keinen",
        "ohne",
        "hälfte",
        "drittel",
        "viertel",
        "alle",
        "ganze",
        "gesamte",
        "no",
        "none",
        "without",
        "half",
        "third",
        "quarter",
        "all",
        "whole",
        "entire",
    ).map(StepLinks::stem).toSet()
