package app.aroma.core.format

import app.aroma.core.model.Fit
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.Staple
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PantryTest {
    private fun text(line: String) = Ingredient(null, null, 0.0, null, null, line, line, null)

    private fun parsed(
        quantity: Double,
        food: String,
        plural: String? = null,
        unit: IngredientUnit? = null,
        note: String = "",
    ) = Ingredient(null, null, quantity, unit, IngredientFood(null, food, plural), note, "", null)

    private val teaspoon = IngredientUnit(null, "Teelöffel", null, "TL", null, useAbbreviation = true, useFraction = true)

    private fun summary(name: String) =
        RecipeSummary(
            id = "id-$name",
            slug = name.lowercase(),
            name = name,
            description = "",
            image = null,
            totalTime = null,
            prepTime = null,
            cookTime = null,
            servings = 4.0,
            rating = null,
            categories = emptyList(),
            tags = emptyList(),
        )

    private fun recipe(name: String, vararg lines: String) = PantryRecipe(summary(name), lines.flatMap { Pantry.needs(text(it)) })

    /** Whether having [pick] covers the one food [line] asks for. */
    private fun covers(pick: String, line: String): Boolean = covers(pick, text(line))

    private fun covers(pick: String, ingredient: Ingredient): Boolean =
        Pantry
            .needs(ingredient)
            .single()
            .options
            .any { Pantry.covers(Pantry.Pick(pick), it) }

    private fun staples(line: String): Set<Staple> =
        Pantry
            .needs(text(line))
            .single()
            .options
            .flatMap { it.staples }
            .toSet()

    @Test
    fun `a line asks for the food it names, without its amount, unit, note and purpose`() {
        assertEquals(listOf("Zwiebeln"), Pantry.needs(text("2 Zwiebeln, fein gehackt")).map { it.label })
        assertEquals(listOf("Knoblauch"), Pantry.needs(text("3 Zehen Knoblauch")).map { it.label })
        assertEquals(listOf("Mehl"), Pantry.needs(text("Mehl zum Bestäuben")).map { it.label })
        assertEquals(listOf("Pfeffer"), Pantry.needs(text("Pfeffer aus der Mühle")).map { it.label })
        assertEquals(
            listOf("ei"),
            Pantry
                .needs(text("1 Ei"))
                .single()
                .options
                .single()
                .words,
        )
    }

    @Test
    fun `a line as Mealie keeps it, its amount taken apart, reads the same`() {
        val lentils = Ingredient(null, null, 200.0, null, null, "g rote Linsen", "200 g rote Linsen", null)
        val paprika = Ingredient(null, null, 1.0, null, null, "TL Paprika", "1 TL Paprika", null)

        assertEquals(listOf("rote Linsen"), Pantry.needs(lentils).map { it.label })
        assertEquals(
            setOf(Staple.Spices),
            Pantry
                .needs(paprika)
                .single()
                .options
                .flatMap { it.staples }
                .toSet(),
        )
    }

    @Test
    fun `und asks for two foods, oder for either, a heading for none`() {
        assertEquals(listOf("Salz", "Pfeffer"), Pantry.needs(text("Salz und Pfeffer")).map { it.label })
        val either = Pantry.needs(text("50 g Butter oder Margarine")).single()
        assertEquals(listOf("Butter", "Margarine"), either.options.map { it.label })
        assertTrue(Pantry.needs(text("Für die Soße:")).isEmpty())
        val instead = Pantry.needs(parsed(50.0, "Butter", note = "oder Margarine")).single()
        assertEquals(listOf("Butter", "Margarine"), instead.options.map { it.label })
    }

    @Test
    fun `what a line is only for, such as a garnish, is optional`() {
        assertTrue(Pantry.needs(text("Petersilie zum Garnieren")).single().optional)
        assertTrue(Pantry.needs(text("Chili nach Belieben")).single().optional)
        assertTrue(Pantry.needs(text("Sriracha, to taste")).single().optional)
        assertFalse(Pantry.needs(text("1 Bund Petersilie")).single().optional)
    }

    @Test
    fun `a food covers its plural, its pieces and the same word written without accents`() {
        assertTrue(covers("Zwiebeln", "1 Zwiebel, gewürfelt"))
        assertTrue(covers("Knoblauch", "2 Knoblauchzehen"))
        assertTrue(covers("Knoblauchzehen", "1 Knolle Knoblauch"))
        assertTrue(covers("Apfel", "2 Äpfel"))
        assertTrue(covers("Creme fraiche", "200 g Crème fraîche"))
        assertTrue(covers("Eier", "1 Ei"))
        assertTrue(covers("Kartoffeln", "500 g festkochende Kartoffeln"))
        assertTrue(covers("Zucchini", parsed(2.0, "Zucchini", "Zucchini")))
        assertTrue(covers("garlic", "2 cloves garlic"))
        assertTrue(covers("egg", "3 eggs"))
        assertTrue(covers("chicken", "2 chicken breasts"))
    }

    @Test
    fun `a food covers no other food built on its name`() {
        assertFalse(covers("Milch", "400 ml Kokosmilch"))
        assertFalse(covers("Butter", "2 EL Erdnussbutter"))
        assertFalse(covers("Tomaten", "2 EL Tomatenmark"))
        assertFalse(covers("Tomaten", "250 g Kirschtomaten"))
        assertFalse(covers("Tomaten", "500 g passierte Tomaten"))
        assertFalse(covers("milk", "1 can coconut milk"))
        assertFalse(covers("potatoes", "2 sweet potatoes"))
        assertFalse(covers("onions", "3 spring onions"))
    }

    @Test
    fun `salt, pepper, oil and water count as staples in either language`() {
        assertEquals(setOf(Staple.Salt), staples("1 Prise Salz"))
        assertEquals(setOf(Staple.Oil), staples("2 EL Olivenöl"))
        assertEquals(setOf(Staple.Oil), staples("2 tbsp olive oil"))
        assertEquals(setOf(Staple.Oil), staples("Öl zum Braten"))
        assertEquals(setOf(Staple.Water), staples("500 ml Wasser"))
        assertEquals(setOf(Staple.Pepper), staples("schwarzer Pfeffer"))
        assertEquals(
            listOf(setOf(Staple.Salt), setOf(Staple.Pepper)),
            Pantry.needs(text("Salt and pepper to taste")).map { need ->
                need.options.flatMap { it.staples }.toSet()
            },
        )
    }

    @Test
    fun `what a kitchen does not always have is no staple`() {
        assertEquals(emptySet<Staple>(), staples("1 EL Sesamöl"))
        assertEquals(emptySet<Staple>(), staples("1 TL Rosenwasser"))
        assertEquals(emptySet<Staple>(), staples("2 Pfefferschoten"))
        assertEquals(emptySet<Staple>(), staples("1 red pepper, diced"))
        assertEquals(emptySet<Staple>(), staples("2 peppers"))
        assertEquals(emptySet<Staple>(), staples("50 g Puderzucker"))
        assertEquals(emptySet<Staple>(), staples("1 Päckchen Backpulver"))
        assertEquals(setOf(Staple.Sugar), staples("100 g brauner Zucker"))
    }

    @Test
    fun `spices count by name, herbs only where the line says they are dried`() {
        assertEquals(setOf(Staple.Spices), staples("1 TL Kreuzkümmel"))
        assertEquals(setOf(Staple.Spices), staples("1 TL Paprika"))
        assertEquals(setOf(Staple.Spices), staples("1 TL Paprikapulver, edelsüß"))
        assertEquals(setOf(Staple.Spices), staples("1 TL getrockneter Thymian"))
        assertEquals(setOf(Staple.Spices), staples("1 tsp chili flakes"))
        assertEquals(setOf(Staple.Spices), staples("2 bay leaves"))
        assertEquals(
            setOf(Staple.Spices),
            Pantry
                .needs(parsed(1.0, "Paprika", unit = teaspoon))
                .single()
                .options
                .flatMap { it.staples }
                .toSet(),
        )
        assertEquals(emptySet<Staple>(), staples("2 Paprika"))
        assertEquals(emptySet<Staple>(), staples("1 Bund Petersilie"))
        assertEquals(emptySet<Staple>(), staples("2 Zweige Thymian"))
        assertEquals(emptySet<Staple>(), staples("1 TL frisch geriebener Ingwer"))
    }

    private val frittata = recipe("Frittata", "4 Eier", "1 Zucchini", "100 g Feta", "Salz und Pfeffer", "2 EL Olivenöl")
    private val fritters = recipe("Puffer", "2 Zucchini", "1 Ei", "3 EL Mehl", "Salz")
    private val soup = recipe("Zucchinisuppe", "2 Zucchini", "2 Kartoffeln", "1 l Gemüsebrühe", "200 g Sahne", "Petersilie zum Garnieren")
    private val lentils = recipe("Linsensuppe", "200 g rote Linsen", "1 Zwiebel")
    private val brine = recipe("Salzwasser", "1 l Wasser", "2 EL Salz")
    private val all = listOf(lentils, soup, fritters, brine, frittata)

    @Test
    fun `what misses least comes first, and what uses none of it or only staples not at all`() {
        val matches = Pantry.matches(all, listOf("Zucchini", "Eier", "Feta"), Staple.DEFAULT, locale = Locale.GERMAN)

        assertEquals(listOf("Frittata", "Puffer", "Zucchinisuppe"), matches.map { it.recipe.name })
        assertEquals(listOf(Fit.Ready, Fit.Almost, Fit.Partly), matches.map { it.fit })
        assertEquals(listOf(emptyList(), listOf("Mehl"), listOf("Kartoffeln", "Gemüsebrühe", "Sahne")), matches.map { it.missing })
    }

    @Test
    fun `a staple chosen is missing nowhere`() {
        val matches = Pantry.matches(all, listOf("Zucchini", "Eier"), Staple.DEFAULT + Staple.Flour, locale = Locale.GERMAN)

        assertEquals(Fit.Ready, matches.single { it.recipe.name == "Puffer" }.fit)
    }

    @Test
    fun `equal matches stand saved first, then by name, so they keep their places`() {
        val a = recipe("Apfelkuchen", "4 Äpfel", "200 g Mehl")
        val b = recipe("Bratapfel", "4 Äpfel", "50 g Rosinen")
        val c = recipe("Crumble", "4 Äpfel", "100 g Haferflocken")

        assertEquals(
            listOf("Apfelkuchen", "Bratapfel", "Crumble"),
            Pantry.matches(listOf(c, b, a), listOf("Apfel"), Staple.DEFAULT).map {
                it.recipe.name
            },
        )
        assertEquals(
            listOf("Crumble", "Apfelkuchen", "Bratapfel"),
            Pantry.matches(listOf(a, b, c), listOf("Apfel"), Staple.DEFAULT, saved = setOf(c.summary.id)).map { it.recipe.name },
        )
    }

    @Test
    fun `the vocabulary holds every food but the staples, the most used first`() {
        val words = Pantry.vocabulary(all, Staple.DEFAULT, Locale.GERMAN)

        assertEquals("Zucchini", words.first().name)
        assertEquals(3, words.first().recipes)
        assertTrue(words.none { it.name in setOf("Salz", "Pfeffer", "Olivenöl", "Wasser") })
        assertEquals(1, words.count { it.name == "Eier" || it.name == "Ei" })
        assertTrue(words.any { it.name == "Linsen" })
    }

    @Test
    fun `typing offers what starts so, what holds it and what it misses by a letter`() {
        val words = Pantry.vocabulary(all + recipe("Salat", "250 g Kirschtomaten", "1 TL Zucker"), Staple.DEFAULT, Locale.GERMAN)

        assertEquals(listOf("Zucchini", "Zucker"), Pantry.suggestions(words, "zuc", emptyList(), 8).map { it.name })
        assertEquals(listOf("Zucchini"), Pantry.suggestions(words, "Zuchini", emptyList(), 8).map { it.name })
        assertEquals(listOf("Kirschtomaten"), Pantry.suggestions(words, "tomat", emptyList(), 8).map { it.name })
        assertEquals(listOf("Zucker"), Pantry.suggestions(words, "zuc", listOf("Zucchini"), 8).map { it.name })
        assertEquals(listOf("Zucchini", "Eier"), Pantry.suggestions(words, "", emptyList(), 2).map { it.name })
    }

    @Test
    fun `several foods typed at once part at commas, und and spaces between foods`() {
        val words = Pantry.vocabulary(all + recipe("Dip", "200 g Crème fraîche"), Staple.DEFAULT, Locale.GERMAN)

        assertEquals(listOf("Zucchini", "Feta", "Sahne"), Pantry.parse("zucchini, Feta und sahne", words))
        assertEquals(listOf("Zucchini", "Feta"), Pantry.parse("Zucchini Feta", words))
        assertEquals(listOf("Crème fraîche"), Pantry.parse("creme fraiche", words))
        assertEquals(listOf("Quinoa"), Pantry.parse("quinoa", words))
    }

    @Test
    fun `a line is to buy unless the staples or what is at hand answer every food it names`() {
        val staples = Staple.DEFAULT
        assertTrue(Pantry.atHand(text("Salz und Pfeffer"), emptyList(), staples))
        assertTrue(Pantry.atHand(text("2 EL Olivenöl"), emptyList(), staples))
        assertFalse(Pantry.atHand(text("200 g Feta"), emptyList(), staples))
        assertTrue(Pantry.atHand(text("200 g Feta"), listOf("Feta"), staples))
        assertTrue(Pantry.atHand(parsed(2.0, "Zucchini"), listOf("Zucchini"), staples))
        // Each food of the line has to be there, and a heading names none to have.
        assertFalse(Pantry.atHand(text("Feta und Oliven"), listOf("Feta"), staples))
        assertFalse(Pantry.atHand(text("Für die Soße:"), emptyList(), staples))
        assertFalse(Pantry.atHand(text("4 Eier"), emptyList(), staples))
    }
}
