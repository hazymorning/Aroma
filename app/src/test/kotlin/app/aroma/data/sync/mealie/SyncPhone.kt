package app.aroma.data.sync.mealie

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.aroma.core.model.Cookbook
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.ShoppingItem
import app.aroma.data.sync.SyncFailure
import app.aroma.data.sync.SyncProgress
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.io.File
import java.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class SyncPhone(name: String, folder: File, clock: Clock) : Closeable {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val work = SupervisorJob()
    private val scope = CoroutineScope(work + Dispatchers.IO)
    private val dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(folder, "$name.preferences_pb") }
    val data = LocalData(clock) { sync }
    val recipes = data.recipes
    val shopping = data.shopping
    val links = data.database.mealie()
    val connection = MealieConnection(SessionStore(dataStore, PlainCipher), "Aroma-Test", name)
    val sync: MealieSync =
        MealieSync(context, connection, dataStore, data.database, recipes, data.photos, SyncWords(context::getResources), scope, clock)
    val imports: MealieImports =
        MealieImports(
            connection,
            sync,
            dataStore,
            data.database,
            scope,
            clock,
            patience = 3.seconds,
            lookout = 60.seconds,
            checkEvery = 100.milliseconds,
        )

    val api: MealieApi get() = connection.api()

    suspend fun signIn(host: String, user: String, password: String) = connection.signIn(connection.probe(host), user, password)

    suspend fun run(full: Boolean = true): MealieSync.Outcome = sync.run(full)

    suspend fun failure(): SyncFailure? = sync.status.first().failure

    suspend fun progress(): SyncProgress? = sync.status.first().progress

    suspend fun names(): List<String> = recipes.read(RecipeQuery()).map { it.name }.sorted()

    suspend fun recipe(name: String): Recipe {
        val card = recipes.read(RecipeQuery()).single { it.name == name }
        return recipes.get(card.id)!!
    }

    suspend fun change(id: String, change: (Recipe) -> Recipe) = recipes.update(change(recipes.get(id)!!))

    suspend fun mealieId(id: String): String = links.recipeLink(id)!!.mealieId

    suspend fun cookbooks(): List<Cookbook> = data.cookbooks.cookbooks().first()

    suspend fun items(list: String): List<ShoppingItem> = shopping.list(list).first()!!.items

    override fun close() {
        runBlocking {
            connection.end()
            work.cancelAndJoin()
        }
        data.close()
    }
}
