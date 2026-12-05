package app.aroma.data.ai

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** The AI's answer is not trusted: only what is within reason becomes the recipe. */
class AiRecipeTest {
    private fun answer(
        name: String = "Linsensuppe",
        ingredients: String = """[{"section":null,"quantity":200,"unit":"g","food":"Linsen","note":"rot","text":"200 g rote Linsen"}]""",
        steps: String = """[{"title":null,"text":"Kochen.","ingredients":[0]}]""",
        more: String = "",
    ) = """{"found":true,"name":"$name","ingredients":$ingredients,"steps":$steps$more}"""

    @Test
    fun `an answer becomes the recipe it describes, steps linked to the ingredients they use`() {
        val recipe =
            AiRecipe.read(
                answer(
                    ingredients =
                        """[{"section":"Suppe","quantity":200,"unit":"g","food":"Linsen","note":"rot","text":"200 g rote Linsen"},""" +
                            """{"section":null,"quantity":null,"unit":null,"food":null,"note":null,"text":"Salz nach Geschmack"}]""",
                    steps = """[{"title":"Kochen","text":"Linsen garen.\nSalzen.","ingredients":[0,1,1,7]}]""",
                    more =
                        ""","description":"Wärmt.","servings":4,"yieldText":"1 Topf",""" +
                            """"prepMinutes":10,"cookMinutes":25,"totalMinutes":35,""" +
                            """"notes":["Hält sich drei Tage."],"categories":["Suppe"],"tags":["vegan","schnell"]""",
                ),
            )!!

        assertEquals("Linsensuppe", recipe.name)
        assertEquals("Wärmt.", recipe.description)
        val (lentils, salt) = recipe.ingredients
        assertEquals("Suppe", lentils.section)
        assertEquals(200.0, lentils.quantity, 0.0)
        assertEquals(IngredientUnit("g"), lentils.unit)
        assertEquals(IngredientFood("Linsen"), lentils.food)
        assertEquals("rot", lentils.note)
        assertEquals("a line without a food is kept as written", "Salz nach Geschmack", salt.note)
        assertEquals(null, salt.food)
        val step = recipe.steps.single()
        assertEquals("Kochen", step.title)
        assertEquals("Linsen garen.\nSalzen.", step.text)
        assertEquals("each one once, and none that is not there", listOf(lentils.id, salt.id), step.ingredientIds)
        assertEquals(4.0, recipe.servings, 0.0)
        assertEquals("1 Topf", recipe.yieldText)
        assertEquals(RecipeTime(minutes = 10), recipe.prepTime)
        assertEquals(RecipeTime(minutes = 25), recipe.cookTime)
        assertEquals(RecipeTime(minutes = 35), recipe.totalTime)
        assertEquals(listOf(RecipeNote("", "Hält sich drei Tage.")), recipe.notes)
        assertEquals(listOf("Suppe"), recipe.categories.map { it.name })
        assertEquals(listOf("vegan", "schnell"), recipe.tags.map { it.name })
    }

    @Test
    fun `an answer in a fence of Markdown is read all the same`() {
        assertEquals("Linsensuppe", AiRecipe.read("```json\n${answer()}\n```")?.name)
    }

    @Test
    fun `an answer that found nothing, or has no name, ingredients and steps, is no recipe`() {
        assertNull(AiRecipe.read(answer().replace(""""found":true""", """"found":false""")))
        assertNull(AiRecipe.read(answer(name = " ")))
        assertNull(AiRecipe.read(answer(ingredients = "[]", steps = "[]")))
    }

    @Test
    fun `an answer that is no JSON in the shape asked for says so`() {
        listOf("Hier ist dein Rezept!", """{"found":true,"name":["Liste"]}""", "").forEach { written ->
            val failure = assertThrows(AromaError.AiFailed::class.java) { AiRecipe.read(written) }
            assertEquals(written, AromaError.AiFailed.Reason.Unreadable, failure.reason)
        }
    }

    @Test
    fun `values beyond reason are left out, not believed`() {
        assertNull("a name no recipe has makes the answer none", AiRecipe.read(answer(name = "Brot ".repeat(50))))

        val wild =
            AiRecipe.read(
                answer(
                    ingredients =
                        """[{"section":null,"quantity":-3,"unit":"kg","food":"Mehl","note":null,"text":"Mehl"},""" +
                            """{"section":null,"quantity":1000000,"unit":"g","food":"Salz","note":null,"text":"Salz"}]""",
                    more = ""","servings":5000,"prepMinutes":-5,"cookMinutes":20000,"totalMinutes":0""",
                ),
            )!!
        assertTrue(wild.ingredients.all { it.quantity == 0.0 })
        assertEquals(0.0, wild.servings, 0.0)
        assertNull(wild.prepTime)
        assertNull(wild.cookTime)
        assertNull(wild.totalTime)
    }

    @Test
    fun `a recipe gives the AI as many lines and words as are worth reading, no more`() {
        val lines =
            (1..200).joinToString(
                ",",
            ) { """{"section":null,"quantity":1,"unit":null,"food":"Zutat $it","note":null,"text":"Zutat $it"}""" }
        val tags = (1..30).joinToString(",") { "\"Tag $it\"" }

        val recipe = AiRecipe.read(answer(ingredients = "[$lines]", more = ""","tags":[$tags]"""))!!

        assertEquals(150, recipe.ingredients.size)
        assertEquals(10, recipe.tags.size)
    }

    @Test
    fun `the schema asks for every field and nothing else, at every level`() {
        fun check(schema: JsonObject) {
            when (schema["type"]?.jsonPrimitive?.content) {
                "object" -> {
                    val properties = schema["properties"]!!.jsonObject
                    assertEquals(properties.keys, schema["required"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
                    assertEquals("false", schema["additionalProperties"]!!.jsonPrimitive.content)
                    properties.values.forEach { check(it.jsonObject) }
                }

                "array" -> {
                    check(schema["items"]!!.jsonObject)
                }

                null -> {
                    (schema["anyOf"] as JsonArray).forEach { check(it.jsonObject) }
                }
            }
        }
        check(AiRecipe.Schema)
    }

    @Test
    fun `a recipe to rework is written in the answer's own shape, and read back as it was`() {
        val eggs = Ingredient("e", section = "Teig", quantity = 2.0, food = IngredientFood("Eier"), note = "verquirlt")
        val flour = Ingredient("f", note = "200 g Mehl")
        val recipe =
            Recipe(
                id = "1",
                name = "Pfannkuchen",
                description = "Dünn.",
                servings = 2.0,
                prepTime = RecipeTime(minutes = 5),
                ingredients = listOf(eggs, flour),
                steps = listOf(Step("s", text = "Verrühren.", ingredientIds = listOf("f", "e"))),
                notes = listOf(RecipeNote("Tipp", "Mit Zucker.")),
                categories = listOf(Organizer("c", "Frühstück")),
            )

        val written = AiRecipe.of(recipe, Locale.GERMAN)
        val back = AiRecipe.read(AiRecipe.Writer.encodeToString(AiRecipe.serializer(), written))!!

        assertEquals("200 g Mehl", written.ingredients[1].text)
        assertEquals(listOf(1, 0), written.steps.single().ingredients)
        assertEquals(listOf("Tipp\nMit Zucker."), written.notes)
        assertEquals("Pfannkuchen", back.name)
        assertEquals("Teig", back.ingredients.first().section)
        assertEquals(listOf(back.ingredients[1].id, back.ingredients[0].id), back.steps.single().ingredientIds)
        assertEquals(listOf("Frühstück"), back.categories.map { it.name })
    }
}
