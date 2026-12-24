package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.RecipeQuery
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.data.sync.SyncProgress
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MealieLargeCatalogAcceptanceTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a fresh large catalog resumes after the last saved card`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            FakeMealie(FakeMealie.Version.Latest).use { mealie ->
                val ids = mealie.addRecipes(CATALOG_SIZE).map { it.first }.sorted().take(21)
                val (first, second, third) = ids
                val firstPath = "$RECIPES/$first"
                val secondPath = "$RECIPES/$second"
                val thirdPath = "$RECIPES/$third"
                listOf(first, second).forEach { mealie.change(it, "description" to "Full card $it") }
                mealie.fail(secondPath, 503, method = "GET")

                SyncPhone("phone", folder.root, scope, SteppingClock()).use { phone ->
                    val sync: ServerSync = phone.sync
                    val dao = phone.data.database.mealie()
                    val recipes = phone.data.recipes
                    assertTrue(dao.recipeLinks().isEmpty())
                    assertTrue(recipes.read(RecipeQuery()).isEmpty())

                    val recipesPath = Regex("""/api/recipes(?:/[^/]+)?""")
                    fun recipeReads() = mealie.requests.filter { it.method == "GET" && recipesPath.matches(it.path) }.map { it.path }

                    suspend fun checkpoint(vararg confirmed: String): MealieSyncPass {
                        val pass = checkNotNull(dao.syncPass())
                        val count = confirmed.size
                        assertTrue(pass.full)
                        assertNull(pass.completedAt)
                        assertEquals(SyncPhase.Incoming.name, pass.phase)
                        assertEquals(SyncPause.Retry.name, pass.pause)
                        assertEquals(confirmed.last(), pass.position)
                        assertEquals(CATALOG_SIZE, pass.listed)
                        assertEquals(CATALOG_SIZE, dao.catalogCount(pass.id))
                        assertEquals(count, pass.processed)
                        assertEquals(count, pass.saved)
                        assertEquals(
                            SyncProgress(SyncPhase.Incoming, CATALOG_SIZE, count, count, pass.estimated, SyncPause.Retry, added = count),
                            sync.status.first().progress,
                        )
                        val links = dao.recipeLinks()
                        assertEquals(count, links.size)
                        assertEquals(confirmed.toSet(), links.map { it.mealieId }.toSet())
                        assertEquals(count, links.map { it.localId }.toSet().size)
                        assertEquals(count, recipes.read(RecipeQuery()).size)
                        for (link in links) {
                            assertTrue(link.complete)
                            val recipe = checkNotNull(recipes.get(link.localId))
                            assertEquals("Full card ${link.mealieId}", recipe.description)
                            assertNull(recipe.photo)
                        }
                        return pass
                    }

                    sync.connect(sync.find(mealie.url), mealie.email, mealie.password)
                    assertEquals(MealieSync.Outcome.TryAgain, phone.sync.run(full = true))
                    val interrupted = checkpoint(first)
                    val firstLink = dao.recipeLinkOf(first)
                    val firstReads = recipeReads()
                    assertEquals(List(210) { RECIPES }, firstReads.take(210))
                    val attempted = firstReads.drop(210)
                    assertTrue(attempted.containsAll(listOf(firstPath, secondPath)))
                    assertTrue(attempted.size <= 20 && attempted.all { it.substringAfterLast('/') in ids.take(20) })

                    mealie.fail(thirdPath, 503, method = "GET")
                    mealie.recover(secondPath)
                    assertEquals(MealieSync.Outcome.TryAgain, phone.sync.run(full = true))
                    assertEquals(interrupted.id, checkpoint(first, second).id)
                    assertEquals(firstLink, dao.recipeLinkOf(first))
                    val retried = recipeReads().drop(firstReads.size)
                    assertTrue(retried.containsAll(listOf(secondPath, thirdPath)))
                    assertTrue(retried.size <= 20 && retried.all { it.substringAfterLast('/') in ids.drop(1) })
                    assertTrue(mealie.requests.none { it.path.startsWith("/api/media/recipes/") })
                    assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
                }
            }
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        const val CATALOG_SIZE = 20_807
        const val RECIPES = "/api/recipes"
    }
}
