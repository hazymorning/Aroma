package app.aroma.data.sync.mealie

import app.aroma.data.local.ClaimKind
import app.aroma.data.local.MealieClaim
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which of Mealie's recipes is the one the phone asked for. Aroma deletes that one if the import is stopped. */
class ClaimedTest {
    private val asked = claim("claim", source = "https://example.com/soup", name = null)

    private fun claim(id: String, source: String? = null, name: String? = null, askedAt: Long = 0) =
        MealieClaim(id, ClaimKind.Import, newest = "2026-11-23T10:00:00Z", source, name, askedAt, heldUntil = Long.MAX_VALUE)

    private fun recipe(
        id: String,
        name: String = "Soup",
        source: String? = "http://www.example.com/soup/?utm_source=app",
        user: String = "me",
        created: String = "2026-11-23T10:01:00Z",
    ) = RecipeDto(id, slug = "", userId = user, name = name, orgURL = source, createdAt = created)

    private fun claims(claims: List<MealieClaim>, vararg recipes: RecipeDto) =
        claimed(claims, recipes.toList(), userId = "me").mapValues { it.value.id }

    @Test
    fun `it is the first new one of this user from the page`() {
        val recipes =
            arrayOf(
                recipe("before", created = "2026-11-23T09:59:00Z"),
                recipe("later", created = "2026-11-23T10:02:00Z"),
                recipe("ours"),
                recipe("another cook's", user = "you", created = "2026-11-23T10:00:30Z"),
                recipe("another page", source = "https://example.com/bread", created = "2026-11-23T10:00:30Z"),
                recipe("another video", source = "https://example.com/soup?v=2", created = "2026-11-23T10:00:30Z"),
                recipe("typed in", source = null, created = "2026-11-23T10:00:30Z"),
            )

        assertEquals(mapOf("ours" to "claim"), claims(listOf(asked), *recipes))
    }

    @Test
    fun `a name counts with and without the number Mealie puts after it`() {
        val second = recipe("ours", name = "Soup (2)", source = null)
        val another = recipe("another", name = "Soup of the day", source = null)

        assertEquals(mapOf("ours" to "claim"), claims(listOf(claim("claim", name = "Soup")), another, second))
        assertEquals(mapOf("ours" to "claim"), claims(listOf(claim("claim", name = "Soup (2)")), another, second))
    }

    @Test
    fun `asked twice for one page, each gets its own recipe`() {
        val twice = listOf(claim("second", asked.source, askedAt = 2), claim("first", asked.source, askedAt = 1))

        assertEquals(mapOf("a" to "first", "b" to "second"), claims(twice, recipe("b", created = "2026-11-23T10:02:00Z"), recipe("a")))
    }

    @Test
    fun `a stopped request, whose recipe is deleted, gets neither what was asked for again nor what someone has worked on`() {
        val stopped = asked.copy(kind = ClaimKind.Stopped)

        assertEquals(mapOf("ours" to "claim"), claims(listOf(stopped), recipe("ours")))
        assertEquals(mapOf("ours" to "again"), claims(listOf(stopped, claim("again", asked.source, askedAt = 1)), recipe("ours")))
        assertEquals(emptyMap<String, String>(), claims(listOf(stopped), recipe("ours").copy(updatedAt = "2026-11-23T10:05:00Z")))
    }
}
