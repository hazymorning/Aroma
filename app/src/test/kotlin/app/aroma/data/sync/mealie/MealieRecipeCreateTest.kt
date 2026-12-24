package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.data.sync.SyncPause
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class MealieRecipeCreateTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a lost create response is reconciled before sending any other create`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val clock = SteppingClock(Instant.parse("2026-11-23T18:30:00Z"))
        try {
            FakeMealie().use { mealie ->
                SyncPhone("phone", folder.root, scope, clock).use { phone ->
                    phone.signIn(mealie.url, mealie.email, mealie.password)
                    assertEquals("3.33.0", phone.connection.session.value?.serverVersion)
                    val name = "Tomato soup"
                    val description = "Serve with bread."
                    val localId = runBlocking { phone.data.recipes.add(Recipe(id = "", name = name, description = description)) }
                    val links = phone.data.database.mealie()
                    mealie.loseAnswers("/api/recipes", method = "POST")

                    assertEquals(MealieSync.Outcome.TryAgain, phone.run())
                    val interrupted = runBlocking { phone.sync.status.first() }
                    assertTrue(interrupted.failure != null || interrupted.progress?.pause == SyncPause.Network)
                    assertEquals(1, mealie.requests("POST", "/api/recipes").size)
                    val made = requireNotNull(mealie.recipeNamed(name))
                    val serverId = requireNotNull(made.text("id"))
                    val pending = requireNotNull(runBlocking { links.syncPass() })
                    assertEquals(localId, pending.createLocalId)
                    assertEquals(name, pending.createName)
                    assertNotNull(pending.createSince)
                    assertNull(runBlocking { links.recipeLink(localId) })

                    assertEquals(MealieSync.Outcome.Done, phone.run())
                    val recovered = runBlocking { phone.sync.status.first() }
                    assertNull(recovered.failure)
                    assertNull(recovered.progress?.pause)
                    assertNull(runBlocking { links.syncPass()?.createLocalId })
                    assertEquals(serverId, runBlocking { links.recipeLink(localId)?.mealieId })
                    assertEquals(description, mealie.recipe(serverId)?.text("description"))
                    assertEquals(listOf(name), mealie.recipeNames)
                    assertEquals(listOf(localId), runBlocking { phone.data.recipes.read(RecipeQuery()).map { it.id } })
                    assertEquals(1, mealie.requests("POST", "/api/recipes").size)

                    val otherName = "Carrot soup"
                    val otherId = runBlocking { phone.data.recipes.add(Recipe(id = "", name = otherName)) }
                    assertEquals(MealieSync.Outcome.TryAgain, phone.run())
                    assertNotNull(mealie.recipeNamed(otherName))
                    val competingId = mealie.addRecipe(otherName)
                    assertEquals("$otherName (1)", mealie.recipe(competingId)?.text("name"))
                    phone.run()
                    val ambiguous = runBlocking { phone.sync.status.first() }
                    assertEquals(recovered.lastSynced, ambiguous.lastSynced)
                    assertTrue(ambiguous.failure != null || ambiguous.progress?.pause == SyncPause.AmbiguousCreate)
                    assertEquals(2, mealie.requests("POST", "/api/recipes").size)
                    assertEquals(otherId, runBlocking { links.syncPass()?.createLocalId })
                    assertNull(runBlocking { links.recipeLink(otherId) })
                    assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
                }
            }
        } finally {
            scope.cancel()
        }
    }
}
