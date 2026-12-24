package app.aroma.data.local

import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.OrganizerKind
import org.junit.Assert.assertEquals
import org.junit.Test

class ConvertersTest {
    private val converters = Converters()

    @Test
    fun `cookbooks keep their rules in the form released versions wrote`() {
        val winter = FilingCondition(OrganizerKind.Tag, FilingCondition.Match.AnyOf, listOf("t1", "t2"))
        val meat = FilingCondition(OrganizerKind.Category, FilingCondition.Match.NoneOf, listOf("c1"))
        val stored =
            mapOf(
                """{"kind":"everything"}""" to CookbookRule.Everything,
                """{"kind":"own"}""" to CookbookRule.Own,
                """{"kind":"filed"}""" to CookbookRule.Filed(),
                """{"kind":"filed","conditions":[{"kind":"Tag","match":"AnyOf","ids":["t1","t2"]},""" +
                    """{"kind":"Category","match":"NoneOf","ids":["c1"]}]}""" to CookbookRule.Filed(listOf(winter, meat)),
            )

        stored.forEach { (json, rule) ->
            assertEquals(rule, converters.rule(json))
            assertEquals(json, converters.json(rule))
        }
    }

    @Test
    fun `a rule this version does not know leaves the cookbook with what Mealie listed`() {
        assertEquals(CookbookRule.Own, converters.rule("""{"kind":"rated","stars":5}"""))
    }
}
