package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Recipe
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class MealieOrganizerSafetyTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `an omitted items field preserves the organizer and its recipe filing`() = rejectsList("{}")

    @Test
    fun `a truncated list preserves the organizer and its recipe filing`() =
        rejectsList(page("[]", total = 2, pages = 2))

    @Test
    fun `an empty list without pagination metadata preserves recipe filing`() = rejectsList("""{"items":[]}""")

    @Test
    fun `an entry with a blank name does not prove that an organizer is gone`() =
        rejectsList(page("""[{"id":"$Id","name":" ","slug":"dinner","groupId":"{group}"}]""", total = 1))

    @Test
    fun `a duplicate id makes the list unusable before any row is applied`() =
        rejectsList(
            page(
                """[{"id":"$Id","name":"Changed","slug":"changed","groupId":"{group}"},""" +
                    """{"id":"$Id","name":"Conflicting","slug":"conflicting","groupId":"{group}"}]""",
                total = 2,
            ),
        )

    @Test
    fun `a list from another group preserves the organizer and its recipe filing`() =
        rejectsList(page("""[{"id":"$OtherId","name":"Unrelated","slug":"unrelated","groupId":"$OtherId"}]""", total = 1))

    @Test
    fun `a complete empty list contradicting the detail response preserves recipe filing`() = withPhone { phone, mealie ->
        val filed = phone.fileRecipe(mealie)
        mealie.replyWithObject(Categories, MealieJson.parseToJsonElement(page("[]", total = 0)) as JsonObject)
        val pass = phone.newPass()
        phone.portion(pass)

        phone.assertFiled(filed)
        assertEquals(1, mealie.requests("GET", "$Categories/$Id").size)
    }

    @Test
    fun `a complete empty list and a scoped detail 404 remove the organizer and its filing only`() = withPhone { phone, mealie ->
        val filed = phone.fileRecipe(mealie)
        mealie.removeOrganizerFromServer("categories", Id)
        mealie.replyWithObject(Categories, MealieJson.parseToJsonElement(page("[]", total = 0, perPage = 0)) as JsonObject)
        val pass = phone.newPass()
        phone.portion(pass)

        assertNull(phone.data.database.mealie().link(MealieKind.Category, filed.organizer.id))
        assertNull(phone.data.database.organizers().get(filed.organizer.id))
        assertEquals(emptyList<Organizer>(), phone.data.recipes.get(filed.recipe)?.categories)
        assertEquals(1, mealie.requests("GET", "$Categories/$Id").size)
    }

    @Test
    fun `a group change during the list request preserves recipe filing even after a detail 404`() = withPhone { phone, mealie ->
        val filed = phone.fileRecipe(mealie)
        val detail = "$Categories/$Id"
        mealie.removeOrganizerFromServer("categories", Id)
        val hold = mealie.hold(Categories, method = "GET")
        val pass = phone.newPass()
        val result = async { phone.portion(pass) }
        try {
            withTimeout(5_000) { while (hold.waiting == 0) delay(10) }
            mealie.replyWithObject(
                User,
                buildJsonObject {
                    put("id", mealie.userId)
                    put("username", mealie.email)
                    put("groupId", OtherId)
                },
            )
        } finally {
            hold.release()
        }
        result.await()

        phone.assertFiled(filed)
        assertEquals(SyncPause.ScopeChanged.name, phone.data.database.mealie().syncPass()?.pause)
    }

    @Test
    fun `scope confirmation and deletion wait for the next portion when the budget runs out`() = withPhone { phone, mealie ->
        val filed = phone.fileRecipe(mealie)
        mealie.removeOrganizerFromServer("categories", Id)
        for (index in 1..96) mealie.addOrganizer("categories", "Filing $index", orderedId(index))
        val pass = phone.newPass()
        val before = mealie.requests.size
        phone.portion(pass)

        phone.assertFiled(filed)
        val checkpoint = checkNotNull(phone.data.database.mealie().syncPass())
        assertEquals(pass.portion + 1, checkpoint.portion)
        assertEquals(listOf(User, Categories, "$Categories/$Id"), mealie.requests.drop(before).map { it.path })
        phone.portion(checkpoint)
        assertNull(phone.data.database.mealie().link(MealieKind.Category, filed.organizer.id))
    }

    @Test
    fun `a linked name can move to another linked organizer without merging their identities`() = withPhone { phone, mealie ->
        val first = phone.fileRecipe(mealie)
        mealie.addOrganizer("categories", "Lunch", OtherId)
        phone.portion(phone.newPass("seed-lunch"))
        val links = phone.data.database.mealie()
        val second = checkNotNull(links.linkOf(MealieKind.Category, OtherId))
        val recipe = phone.data.recipes.add(
            Recipe(id = "", name = "Lunch recipe", categories = listOf(Organizer(second.localId, "Lunch"))),
        )
        val api = phone.connection.api()
        for ((id, name) in listOf(OtherId to "Supper", Id to "Lunch")) {
            val body = buildJsonObject {
                put("id", id)
                put("name", name)
            }
            api.updateOrganizer("categories", id, body)
        }
        val pass = phone.newPass()
        phone.portion(pass)

        assertEquals(listOf(Organizer(first.organizer.id, "Lunch")), phone.data.recipes.get(first.recipe)?.categories)
        assertEquals(listOf(Organizer(second.localId, "Supper")), phone.data.recipes.get(recipe)?.categories)
        assertEquals(first.organizer.id, links.linkOf(MealieKind.Category, Id)?.localId)
        assertEquals(second.localId, links.linkOf(MealieKind.Category, OtherId)?.localId)
        assertEquals(setOf("Lunch", "Supper"), mealie.organizerNames("categories").toSet())
        assertTrue(mealie.requests("DELETE", "$Categories/$OtherId").isEmpty())
    }

    @Test
    fun `a slow deletion resumes at the candidate without listing again before the detail`() = withPhone { phone, mealie ->
        val filed = phone.fileRecipe(mealie)
        mealie.removeOrganizerFromServer("categories", Id)
        val pass = phone.newPass()
        val holds = listOf(User, Categories, "$Categories/$Id").map { mealie.hold(it, method = "GET") }
        val running = async { phone.portion(pass) }
        try {
            for (hold in holds) {
                withTimeout(5_000) { while (hold.waiting == 0) delay(10) }
                ShadowSystemClock.advanceBy(Duration.ofSeconds(16))
                hold.release()
            }
        } finally {
            holds.forEach { it.release() }
        }
        running.await()
        phone.assertFiled(filed)

        val before = mealie.requests.size
        phone.portion(checkNotNull(phone.data.database.mealie().syncPass()))
        assertEquals(listOf(User, "$Categories/$Id", User), mealie.requests.drop(before).take(3).map { it.path })
        assertNull(phone.data.database.mealie().link(MealieKind.Category, filed.organizer.id))
    }

    @Test
    fun `a failed creation logs the original request time after the successful lookup`() = withPhone { phone, mealie ->
        phone.data.organizers.create(OrganizerKind.Category, "Refused")
        val pass = phone.newPass().copy(page = 3)
        phone.data.database.mealie().saveSyncPass(pass)
        mealie.fail(Categories, 409, method = "POST")
        val hold = mealie.hold(Categories, method = "GET")
        val running = async { phone.portion(pass) }
        try {
            withTimeout(5_000) { while (hold.waiting == 0) delay(10) }
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        } finally {
            hold.release()
        }
        running.await()

        val log = ShadowLog.getLogsForTag("AromaMealieSync").single { "pass=${pass.id} " in it.msg }.msg
        assertTrue(log, "stage=request http=409" in log)
        assertTrue(log, log.substringAfter("ms=").substringBefore(' ').toLong() < 10_000)
    }

    @Test
    fun `a deferred conflict cannot use the new local name to merge into another organizer`() = withPhone { phone, mealie ->
        val (organizer, pending) = phone.deferConflict(mealie)
        val recipe = phone.data.recipes.add(Recipe(id = "", name = "Local recipe", categories = listOf(organizer)))
        phone.data.organizers.rename(organizer.id, "Different Name")
        phone.portion(pending)

        assertEquals("Different Name", phone.data.database.organizers().get(organizer.id)?.name)
        assertEquals(organizer.id, phone.data.recipes.get(recipe)?.categories?.single()?.id)
        assertNull(phone.data.database.mealie().link(MealieKind.Category, organizer.id))
        assertEquals(1, mealie.requests("POST", Categories).size)
    }

    @Test
    fun `a deferred conflict cannot merge an organizer whose version changed with the same name`() = withPhone { phone, mealie ->
        val (organizer, pending) = phone.deferConflict(mealie)
        phone.data.organizers.rename(organizer.id, "One Pot")
        phone.portion(pending)

        assertNotNull(phone.data.database.organizers().get(organizer.id))
        assertNull(phone.data.database.mealie().link(MealieKind.Category, organizer.id))
        assertEquals(1, mealie.requests("POST", Categories).size)
    }

    private suspend fun SyncPhone.deferConflict(mealie: FakeMealie): Pair<Organizer, MealieSyncPass> {
        for (index in 1..94) mealie.addOrganizer("categories", "Category $index", orderedId(index))
        mealie.addOrganizer("categories", "One-Pot", orderedId(95))
        mealie.addOrganizer("categories", "Different-Name", orderedId(96))
        data.organizers.create(OrganizerKind.Category, "One Pot")
        val organizer = data.organizers.organizers().first().categories.single { it.name == "One Pot" }
        val pass = newPass()
        portion(pass)
        val pending = checkNotNull(data.database.mealie().syncPass())
        assertEquals(pass.portion + 1, pending.portion)
        assertNotNull(pending.boundary)
        assertEquals(1, mealie.requests("POST", Categories).size)
        return organizer to pending
    }

    private fun rejectsList(body: String) = withPhone { phone, mealie ->
        val filed = phone.fileRecipe(mealie)
        val group = checkNotNull(phone.connection.session.value?.groupId)
        mealie.replyWithObject(Categories, MealieJson.parseToJsonElement(body.replace("{group}", group)) as JsonObject)
        phone.portion(phone.newPass())

        phone.assertFiled(filed)
        val sync: ServerSync = phone.sync
        val status = withTimeout(5_000) { sync.status.first { it.progress?.pause != null } }
        assertEquals(SyncPause.InvalidResponse, status.progress?.pause)
    }

    private data class Filing(val organizer: Organizer, val recipe: String, val link: MealieLink)

    private suspend fun SyncPhone.fileRecipe(mealie: FakeMealie): Filing {
        mealie.addOrganizer("categories", Name, Id)
        portion(newPass("seed"))
        val link = checkNotNull(data.database.mealie().linkOf(MealieKind.Category, Id))
        val organizer = Organizer(link.localId, Name)
        val recipe = data.recipes.add(Recipe(id = "", name = "Filed recipe", categories = listOf(organizer)))
        return Filing(organizer, recipe, link)
    }

    private suspend fun SyncPhone.assertFiled(filing: Filing) {
        assertEquals(filing.link, data.database.mealie().link(MealieKind.Category, filing.organizer.id))
        assertEquals(filing.organizer.name, data.database.organizers().get(filing.organizer.id)?.name)
        assertEquals(listOf(filing.organizer), data.recipes.get(filing.recipe)?.categories)
    }

    private suspend fun SyncPhone.newPass(id: String = "organizer-safety"): MealieSyncPass {
        val session = checkNotNull(connection.session.value)
        return MealieSyncPass(
            id = id,
            connectionId = session.connectionId ?: session.catalogConnectionId,
            full = true,
            phase = SyncPhase.Organizers.name,
        ).also { data.database.mealie().saveSyncPass(it) }
    }

    private suspend fun SyncPhone.portion(pass: MealieSyncPass) = sync.runScheduled(pass.connectionId, pass.id, pass.portion, false, false)

    private fun withPhone(test: suspend CoroutineScope.(SyncPhone, FakeMealie) -> Unit) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            FakeMealie().use { mealie ->
                SyncPhone("phone", folder.root, scope, SteppingClock()).use { phone ->
                    phone.signIn(mealie.url, mealie.email, mealie.password)
                    test(phone, mealie)
                    assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
                }
            }
        } finally {
            scope.cancel()
        }
    }

    private fun orderedId(index: Int) = "00000000-0000-0000-0000-${index.toString().padStart(12, '0')}"

    private fun page(items: String, total: Int, pages: Int = if (total == 0) 0 else 1, perPage: Int = -1) =
        """{"page":1,"per_page":$perPage,"total":$total,"total_pages":$pages,"items":$items}"""

    private companion object {
        const val Categories = "/api/organizers/categories"
        const val User = "/api/users/self"
        const val Id = "10000000-0000-0000-0000-000000000001"
        const val OtherId = "20000000-0000-0000-0000-000000000001"
        const val Name = "Dinner"
    }
}
