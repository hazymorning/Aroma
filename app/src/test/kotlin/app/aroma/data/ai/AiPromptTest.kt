package app.aroma.data.ai

import app.aroma.core.model.Recipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** What an AI is told: in the language the app speaks, with what the request holds and nothing it does not. */
class AiPromptTest {
    @Test
    fun `German is told in German, any other language in English`() {
        assertSame(AiPrompt.German, AiPrompt.of(Locale.GERMANY))
        assertSame(AiPrompt.German, AiPrompt.of(Locale.forLanguageTag("de-AT")))
        assertSame(AiPrompt.English, AiPrompt.of(Locale.UK))
        assertSame(AiPrompt.English, AiPrompt.of(Locale.FRENCH))
        assertTrue(AiPrompt.German.system.startsWith("Du liest Rezepte"))
        assertTrue(AiPrompt.English.system.startsWith("You read recipes"))
    }

    @Test
    fun `a text goes as it is, after the language to write in, the source and the organizers there are`() {
        val asked =
            AiPrompt.German.user(
                AiRequest(
                    text = "Linsensuppe\n200 g Linsen",
                    source = "https://example.com/suppe",
                    language = "en-GB",
                    categories = listOf("Suppe", "Hauptgericht"),
                    tags = listOf("vegan"),
                ),
            )

        assertEquals(
            """
            Schreibe das Rezept auf Englisch.

            Quelle: https://example.com/suppe

            Vorhandene Kategorien: Suppe, Hauptgericht
            Vorhandene Tags: vegan
            Nimm diese, wo sie passen.

            Linsensuppe
            200 g Linsen
            """.trimIndent(),
            asked,
        )
    }

    @Test
    fun `without a language, a source or organizers, nothing is said of them`() {
        assertEquals("Linsensuppe", AiPrompt.English.user(AiRequest(text = "Linsensuppe")))
        assertEquals("The recipe is in the photos.", AiPrompt.English.user(AiRequest(photos = listOf(byteArrayOf(1)))))
    }

    @Test
    fun `a recipe to rework goes as JSON, and a page's words after it are what it is from`() {
        val asked = AiPrompt.English.user(AiRequest(text = "Tips: serve hot.", recipe = Recipe(id = "1", name = "Soup")))

        assertTrue(asked.startsWith("Rework this recipe"))
        assertTrue(asked.contains(""""name":"Soup""""))
        assertTrue(asked.indexOf("The page the recipe is from follows.") < asked.indexOf("Tips: serve hot."))
    }

    @Test
    fun `a long page goes only as far as any recipe needs, and a long list of organizers is cut short`() {
        val asked = AiPrompt.English.user(AiRequest(text = "x".repeat(AiPrompt.MAX_TEXT + 500), tags = (1..400).map { "tag$it" }))

        assertTrue(asked.endsWith("x".repeat(AiPrompt.MAX_TEXT)))
        assertFalse(asked.contains("x".repeat(AiPrompt.MAX_TEXT + 1)))
        assertTrue(asked.contains("tag150,") || asked.contains("tag150\n"))
        assertFalse(asked.contains("tag151"))
    }

    @Test
    fun `a service without a schema is told the shape of the answer in words`() {
        assertTrue(AiPrompt.German.shape().endsWith(AiRecipe.Schema.toString()))
    }
}
