package app.aroma.data.sync.mealie

import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.OrganizerKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** How a cookbook's rule in Mealie becomes the rule of the cookbook on the phone. */
class CookbookRuleReadingTest {
    /** The phone's categories and tags, by Mealie's id, slug and name of each. */
    private val phone =
        RuleOrganizers { kind, key, value ->
            val known =
                when (kind) {
                    OrganizerKind.Category -> mapOf("c-soup" to "soups", "suppen" to "soups", "Suppen" to "soups", "backen" to "baking")
                    OrganizerKind.Tag -> mapOf("t-quick" to "quick", "t-oven" to "oven")
                }
            known[value]?.takeIf { key in listOf("id", "slug", "name") }
        }

    private fun rule(vararg parts: RulePart) = cookbookRule(parts.toList(), written = "set", phone)

    private fun part(attribute: String, operator: String, vararg values: String, joinedBy: String? = null) =
        RulePart(attribute, operator, values.toList(), joinedBy)

    @Test
    fun `a cookbook without a rule holds every recipe, one with a rule Mealie could not read is Mealie's alone`() {
        assertEquals(CookbookRule.Everything, cookbookRule(emptyList(), written = "", phone))
        assertEquals(CookbookRule.Own, cookbookRule(emptyList(), written = "rating >= 4", phone))
    }

    @Test
    fun `a rule about anything but categories and tags, or one condition or another, is Mealie's alone`() {
        assertEquals(CookbookRule.Own, rule(part("rating", ">=", "4")))
        assertEquals(CookbookRule.Own, rule(part("tools.id", "IN", "x")))
        assertEquals(
            CookbookRule.Own,
            rule(part("recipe_category.id", "IN", "c-soup"), part("last_made", ">", "\$NOW-30d", joinedBy = "AND")),
        )
        assertEquals(CookbookRule.Own, rule(part("recipe_category.id", "IN", "c-soup"), part("tags.id", "IN", "t-quick", joinedBy = "OR")))
    }

    @Test
    fun `categories named by Mealie's ids, names or slugs become the phone's, and one the phone lacks leaves the rule to Mealie`() {
        val expected = CookbookRule.Filed(listOf(FilingCondition(OrganizerKind.Category, FilingCondition.Match.AnyOf, listOf("soups"))))

        assertEquals(expected, rule(part("recipe_category.id", "IN", "c-soup")))
        assertEquals(expected, rule(part("recipe_category.name", "IN", "Suppen")))
        assertEquals(expected, rule(part("recipeCategory.slug", "IS", "suppen")))
        assertEquals(CookbookRule.Own, rule(part("recipe_category.id", "IN", "gone")))
    }

    @Test
    fun `Mealie's reading of a cookbook's filter becomes the cookbook's rule`() {
        val book =
            MealieJson.decodeFromString(
                CookbookDto.serializer(),
                """
                {"id":"b1","name":"Suppen","slug":"suppen","queryFilterString":"recipe_category.id IN [\"c-soup\"] AND tags.id CONTAINS ALL [\"t-quick\"]",
                 "queryFilter":{"parts":[
                   {"leftParenthesis":null,"rightParenthesis":null,"logicalOperator":null,"attributeName":"recipe_category.id","relationalOperator":"IN","value":["c-soup"]},
                   {"logicalOperator":"AND","attributeName":"tags.id","relationalOperator":"CONTAINS ALL","value":["t-quick"]}
                 ]}}
                """.trimIndent(),
            )

        val expected =
            CookbookRule.Filed(
                listOf(
                    FilingCondition(OrganizerKind.Category, FilingCondition.Match.AnyOf, listOf("soups")),
                    FilingCondition(OrganizerKind.Tag, FilingCondition.Match.AllOf, listOf("quick")),
                ),
            )
        assertEquals(expected, cookbookRule(book.queryFilter!!.parts.map { it.toPart() }, book.queryFilterString, phone))
    }
}
