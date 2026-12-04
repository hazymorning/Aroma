package app.aroma.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a recipe is filed into a cookbook and out of it, and which cookbooks the user sets up. */
class CookbookRuleTest {
    private val soups = Organizer("c-soup", "Suppen")
    private val baking = Organizer("c-bake", "Backen")
    private val quick = Organizer("t-quick", "Schnell")
    private val oven = Organizer("t-oven", "Ofen")
    private val known = Organizers(categories = listOf(soups, baking), tags = listOf(quick, oven))
    private val nothing = Filing(emptyList(), emptyList())

    private fun rule(vararg conditions: FilingCondition) = CookbookRule.Filed(conditions.toList())

    private fun categories(match: FilingCondition.Match, vararg ids: String) = FilingCondition(OrganizerKind.Category, match, ids.toList())

    private fun tags(match: FilingCondition.Match, vararg ids: String) = FilingCondition(OrganizerKind.Tag, match, ids.toList())

    @Test
    fun `a recipe goes into a cookbook of categories by being filed under one of them`() {
        val book = rule(categories(FilingCondition.Match.AnyOf, "c-soup", "c-bake"))

        assertFalse(book.holds(nothing))
        val filed = book.adding(nothing, known)!!
        assertEquals(listOf(soups), filed.categories)
        assertTrue(book.holds(filed))
        assertTrue("filed under another of them, it is in already", book.holds(Filing(listOf(baking), emptyList())))
    }

    @Test
    fun `a cookbook asking for all of its tags gets every one that is missing`() {
        val book = rule(tags(FilingCondition.Match.AllOf, "t-quick", "t-oven"))
        val half = Filing(emptyList(), listOf(quick))

        assertFalse(book.holds(half))
        assertEquals(listOf(quick, oven), book.adding(half, known)!!.tags)
    }

    @Test
    fun `taking a recipe out files it under the cookbook's categories no longer, and keeps the rest`() {
        val book = rule(categories(FilingCondition.Match.AnyOf, "c-soup"), tags(FilingCondition.Match.AnyOf, "t-quick"))
        val filed = Filing(listOf(soups, baking), listOf(quick, oven))

        assertTrue(book.holds(filed))
        val out = book.removing(filed)!!
        assertFalse(book.holds(out))
        assertEquals(listOf(baking), out.categories)
        assertEquals("the first condition is enough", listOf(quick, oven), out.tags)
    }

    @Test
    fun `a cookbook that asks for something to be left out cannot take a recipe in by filing`() {
        val book = rule(tags(FilingCondition.Match.NoneOf, "t-oven"))

        assertNull(book.adding(Filing(emptyList(), listOf(oven)), known))
        assertNull("nor out", book.removing(nothing))
    }

    @Test
    fun `a category that is gone cannot be filed under`() {
        assertNull(rule(categories(FilingCondition.Match.AnyOf, "gone")).adding(nothing, known))
    }

    @Test
    fun `a cookbook the user sets up holds any of its categories with any of its tags`() {
        val choice = FilingChoice(categoryIds = listOf("c-soup", "c-bake"), tagIds = listOf("t-quick"))
        val book = choice.rule()

        assertTrue(book.holds(Filing(listOf(baking), listOf(quick))))
        assertFalse("a recipe needs one of each", book.holds(Filing(listOf(soups), emptyList())))
        assertEquals(choice, FilingChoice.of(book))
        assertEquals(FilingChoice(tagIds = listOf("t-oven")), FilingChoice.of(FilingChoice(tagIds = listOf("t-oven")).rule()))
    }

    @Test
    fun `a rule the user could not have set up stays as it is`() {
        assertNull(FilingChoice.of(CookbookRule.Everything))
        assertNull(FilingChoice.of(CookbookRule.Own))
        assertNull(FilingChoice.of(rule(tags(FilingCondition.Match.AllOf, "t-quick", "t-oven"))))
        assertNull(FilingChoice.of(rule(tags(FilingCondition.Match.NoneOf, "t-oven"))))
        assertNull(FilingChoice.of(rule(tags(FilingCondition.Match.AnyOf, "t-quick"), tags(FilingCondition.Match.AnyOf, "t-oven"))))
    }
}
