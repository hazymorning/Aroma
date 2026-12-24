package app.aroma.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeLayoutTest {
    private fun kinds(blocks: List<HomeBlock>) = blocks.map { it.kind }

    @Test
    fun `Home starts with the day, then suggestions, and the settings of earlier versions keep the sections they showed`() {
        assertEquals(
            listOf(HomeKind.Today, HomeKind.Week, HomeKind.Pantry, HomeKind.Rating, HomeKind.Ideas, HomeKind.Quick, HomeKind.Newest),
            kinds(HomeLayout.DEFAULT),
        )
        assertEquals("the shopping list was hidden unless chosen", HomeLayout.DEFAULT, HomeLayout.legacy(null, null))
        assertEquals(
            listOf(HomeKind.Today, HomeKind.Shopping, HomeKind.Pantry, HomeKind.Rating, HomeKind.Ideas, HomeKind.Newest),
            kinds(HomeLayout.legacy(hidden = setOf("Week", "Quick"), shown = null)),
        )
        // Up to 1.0 the shown sections were stored, and the pantry was not yet one of them.
        assertEquals(
            listOf(HomeKind.Today, HomeKind.Pantry, HomeKind.Rating, HomeKind.Ideas),
            kinds(HomeLayout.legacy(hidden = null, shown = setOf("Today", "Ideas"))),
        )
        assertEquals(listOf("Shopping"), HomeLayout.hidden(HomeLayout.DEFAULT))
    }

    @Test
    fun `a layout reads back as written, names, looks, orders, hand-set orders and pinned recipes included`() {
        val home =
            HomeLayout.DEFAULT
                .adding(HomeKind.Cookbook, "soups")
                .adding(HomeKind.Shopping, "weekly")
                .addingList("Leckereien", listOf("tiramisu", "brownies"))
                .addingList("Für Gäste", first = true)
                .let { blocks -> blocks.togglingRecipe(blocks.first { it.title == "Für Gäste" }.id, "lasagne") }
                .changing("quick") { it.copy(title = "Unter der Woche", look = HomeLook.Grid) }
                .let { blocks ->
                    val soups = blocks.first { it.kind == HomeKind.Cookbook }.id
                    blocks.changing(soups) { it.copy(order = HomeOrder.Own, arranged = listOf("b", "a")) }
                }

        assertEquals(home, HomeLayout.read(HomeLayout.write(home)))
        val lists = home.filter { it.kind == HomeKind.Pinned }
        assertEquals("a list made while pinning stands after the day's boxes", HomeKind.Pinned, home[4].kind)
        assertEquals(listOf(listOf("lasagne"), listOf("tiramisu", "brownies")), lists.map { it.arranged })
    }

    @Test
    fun `what a later version adds is left out, and so are repeats, sections without their source and looks they cannot have`() {
        val text =
            """
            [
              {"id": "today", "kind": "Today", "look": "Compact"},
              {"id": "x", "kind": "Weather"},
              {"id": "today2", "kind": "Today"},
              {"id": "book", "kind": "Cookbook"},
              {"id": "week", "kind": "Week", "look": "Grid", "later": true},
              {"id": "week", "kind": "Quick"},
              {"id": "sweet", "kind": "Pinned", "title": "Leckereien", "arranged": ["a"]},
              {"id": "guests", "kind": "Pinned", "title": "Für Gäste"}
            ]
            """.trimIndent()

        val blocks = HomeLayout.read(text)!!

        assertEquals(
            "lists of their own are never repeats of one another",
            listOf(HomeKind.Today, HomeKind.Week, HomeKind.Quick, HomeKind.Pinned, HomeKind.Pinned),
            kinds(blocks),
        )
        assertEquals(HomeLook.Compact, blocks[0].look)
        assertEquals("a look the section cannot have falls back to its own", HomeLook.Strip, blocks[1].look)
        assertNotEquals("a repeated id is replaced", "week", blocks[2].id)
        assertNull(HomeLayout.read("not a layout"))
    }

    @Test
    fun `an added section has an id of its own, also where a damaged backup gave its usual one to another section`() {
        val home = listOf(HomeBlock(id = "random", kind = HomeKind.Cookbook, source = "soups")).adding(HomeKind.Random)

        assertEquals(listOf(HomeKind.Cookbook, HomeKind.Random), kinds(home))
        assertNotEquals("random", home[1].id)
    }

    @Test
    fun `a shopping section is not offered a list another one shows`() {
        val home =
            HomeLayout.DEFAULT
                .adding(HomeKind.Shopping)
                .adding(HomeKind.Shopping, "weekly")
                .adding(HomeKind.Shopping, "deleted")
        val (current, weekly, deleted) = home.filter { it.kind == HomeKind.Shopping }
        val lists = setOf("weekly", "party")

        assertEquals(listOf(null, "party"), home.listsFor(current, lists))
        assertEquals(listOf("weekly", "party"), home.listsFor(weekly, lists))
        assertEquals("the current list in place of one deleted", listOf(null, "party"), home.listsFor(deleted, lists))
    }
}
