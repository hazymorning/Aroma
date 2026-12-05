package app.aroma.testing

import app.aroma.data.ai.RecipeAi
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.SocialPosts
import app.aroma.data.importer.WebPages
import okhttp3.OkHttpClient

/** The browser a test's requests name themselves after. */
internal const val TEST_BROWSER = "Test browser"

/** The importer of [this] data: it reaches the web through [client], and reads with [ai] where a test gives one. */
internal fun LocalData.importer(client: OkHttpClient = OkHttpClient(), ai: RecipeAi? = null): RecipeImporter =
    RecipeImporter(
        recipes,
        organizers,
        photos,
        pages = WebPages(client) { TEST_BROWSER },
        posts = SocialPosts(client) { TEST_BROWSER },
        ai = { ai },
        untitled = { "Rezept" },
    )
