package app.aroma.testing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.HttpUrl
import java.io.Closeable
import java.net.URLDecoder
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * A Mealie in memory, as the sync meets it. It answers in the JSON the real Mealie 2.0 or the newest
 * one wrote, as [version] says, recorded in test/resources/mealie, and keeps what it is sent as Mealie
 * keeps it, with what each version does its own way:
 *
 * - a recipe's name is one recipe's only: a new one of a taken name gets " (1)", a rename to one is refused;
 * - Mealie 2.0 keeps a recipe's slug when a patch renames it, and cannot change that recipe after;
 * - a unit or food must be one Mealie has, by its id, and a line's reference a random UUID;
 * - a recipe's photo is sent by its slug; only the newest Mealie takes a photo away;
 * - Mealie 2.0 keeps when a recipe was last made in the recipe, the newest one apart from it;
 * - a shopping item may bring its own id, and joins an open item of the same words;
 * - a listing writes a time otherwise than a recipe does;
 * - only the newest Mealie tells each step of an import, and has an AI to import with.
 *
 * A test can hold requests to a path, fail them, lose their answers, or have the server stop answering.
 */
class FakeMealie(val version: Version = Version.Latest) : Closeable {
    enum class Version(val folder: String) { V2("v2"), Latest("latest") }

    private val server = MockWebServer()
    private val log = CopyOnWriteArrayList<Request>()
    private val holds = CopyOnWriteArrayList<Hold>()
    private val failures = mutableMapOf<String, Int>()
    private val quiet = CountDownLatch(1)
    private val recorded = Recorded(version.folder)

    /** What Aroma sent, in order. */
    val requests: List<Request> get() = log

    /** Requests the fake could not make sense of; a test that leaves any fails, as the fake would only have guessed. */
    val problems = CopyOnWriteArrayList<String>()

    /** Takes every request and answers none, as a server the phone's network no longer reaches. */
    @Volatile var silent = false

    /** Drops every connection at once, as a server that is down. */
    @Volatile var refusing = false

    private val user: JsonObject = recorded.load("user")
    val userId: String = user.string("id")
    val email: String = user.string("email")
    private val tokens = mutableSetOf<String>()
    private val apiTokens = mutableMapOf<Int, String>()
    private var serial = 0
    private var clock = Instant.parse("2026-11-23T17:30:00Z")

    private val recipes = mutableListOf<JsonObject>()

    /** A recipe Mealie 2.0 renamed by a patch: its slug in the database, which no longer fits its name. */
    private val keptSlugs = mutableMapOf<String, String>()
    private val images = mutableMapOf<String, ByteArray>()
    private val ratings = mutableMapOf<String, Pair<Double?, Boolean>>()
    private val lastMade = mutableMapOf<String, String>()
    private val events = mutableListOf<JsonObject>()
    private val organizers = mapOf("categories" to mutableListOf<JsonObject>(), "tags" to mutableListOf(), "tools" to mutableListOf())
    private val labels = mutableListOf<JsonObject>()
    private val cookbooks = mutableListOf<JsonObject>()
    private val plan = mutableListOf<JsonObject>()
    private val lists = mutableListOf<ShoppingList>()
    private val pages = mutableMapOf<String, Made>()
    private val lostAnswers = mutableSetOf<String>()

    /** What Mealie's AI makes of what it is sent, where the group has one; null where it finds no recipe. */
    @Volatile var ai: ((AiInput) -> Made?)? = null

    /** Whether the group's AI reads photos too. */
    @Volatile var aiReadsPhotos = true

    init {
        server.dispatcher = Answering()
        server.start()
    }

    val url: String = server.url("/").toString().trimEnd('/')

    /** The password the fake takes. */
    val password = PASSWORD

    /** A recipe Mealie makes as it imports one: its name, and [fields] as Mealie keeps them. */
    class Made(val name: String, vararg val fields: Pair<String, Any?>)

    /** What Mealie's AI was sent: the words, the link, the language to translate into, and how many photos. */
    data class AiInput(
        val content: String?,
        val url: String?,
        val translateLanguage: String?,
        val photos: Int,
    )

    class ShoppingList(var json: JsonObject) {
        val id: String get() = json.string("id")
        val items = mutableListOf<JsonObject>()
    }

    /** One request as Aroma sent it; [token] is the one it was signed with. */
    class Request(
        val method: String,
        val url: HttpUrl,
        val token: String?,
        val body: String,
    ) {
        val path: String get() = url.encodedPath

        override fun toString() = "$method ${url.encodedPath}${url.encodedQuery?.let { "?$it" }.orEmpty()}"
    }

    fun requests(method: String, path: String): List<Request> = log.filter { it.method == method && it.path == path }

    // What tests set up and look at, as one does in Mealie's own pages.

    /** Makes a recipe as Mealie's editor does, with [fields] as Mealie keeps them; its id. */
    fun addRecipe(name: String, vararg fields: Pair<String, Any?>, id: String = UUID.randomUUID().toString()): String =
        synchronized(this) {
            val made = newRecipe(name).with("id" to id)
            recipes += made
            if (fields.isNotEmpty()) change(made.string("id"), *fields)
            made.string("id")
        }

    /** Changes the recipe [id] as Mealie's editor does, which marks it changed. */
    fun change(id: String, vararg fields: Pair<String, Any?>) = synchronized(this) { save(recipeById(id)!!.with(*fields)) }

    fun recipe(id: String): JsonObject? = synchronized(this) { recipeById(id)?.let(::recipeJson) }

    fun recipeNamed(name: String): JsonObject? = synchronized(this) { recipes.firstOrNull { it.string("name") == name }?.let(::recipeJson) }

    val recipeNames: List<String> get() = synchronized(this) { recipes.map { it.string("name") } }

    fun removeRecipe(id: String) = synchronized(this) { drop(id) }

    fun photo(id: String): ByteArray? = synchronized(this) { images[id] }

    fun setPhoto(id: String, bytes: ByteArray) = synchronized(this) { putImage(recipeById(id)!!, bytes) }

    fun rate(id: String, rating: Double?, favorite: Boolean) = synchronized(this) { ratings[id] = rating to favorite }

    fun ratingOf(id: String): Pair<Double?, Boolean>? = synchronized(this) { ratings[id] }

    /** Notes the recipe [id] made at [timestamp], as Mealie's "I made this" does. */
    fun made(id: String, timestamp: String): String =
        synchronized(this) {
            val event = newEvent(id, "Someone made this", "comment", timestamp)
            events += event
            event.string("id")
        }

    val timeline: List<JsonObject> get() = synchronized(this) { events.toList() }

    fun lastMadeOf(id: String): String? =
        synchronized(this) { if (version == Version.V2) recipeById(id)?.stringOrNull("lastMade") else lastMade[id] }

    fun addOrganizer(kind: String, name: String, id: String = UUID.randomUUID().toString()): String =
        synchronized(this) { newOrganizer(kind, name, id).string("id") }

    fun organizerNames(kind: String): List<String> = synchronized(this) { organizers.getValue(kind).map { it.string("name") } }

    fun renameOrganizer(kind: String, id: String, name: String) =
        synchronized(this) {
            val known = organizers.getValue(kind)
            replace(known, id, known.first { it.string("id") == id }.with("name" to name, "slug" to slugOf(name)))
        }

    fun addLabel(name: String, id: String = UUID.randomUUID().toString()): String = synchronized(this) { newLabel(name, id).string("id") }

    val labelNames: List<String> get() = synchronized(this) { labels.map { it.string("name") } }

    fun renameLabel(id: String, name: String) = synchronized(this) { updateLabel(id, obj("name" to name)) }

    fun addCookbook(name: String, filter: String): String =
        synchronized(this) { newCookbook(name, filter, cookbooks.size + 1).string("id") }

    val cookbookNames: List<String> get() = synchronized(this) { cookbooks.map { it.string("name") } }

    fun cookbook(name: String): JsonObject? = synchronized(this) { cookbooks.firstOrNull { it.string("name") == name } }

    fun plan(
        date: String,
        entryType: String,
        recipeId: String? = null,
        title: String = "",
        text: String = "",
        id: Int? = null,
    ): Int = synchronized(this) { newMeal(date, entryType, title, text, recipeId, id).string("id").toInt() }

    val planned: List<JsonObject> get() = synchronized(this) { plan.toList() }

    /** A shopping list holding [notes], each an item of its own; its id. */
    fun addList(name: String, vararg notes: String): String =
        addList(
            name,
            UUID.randomUUID().toString(),
            notes.map {
                UUID.randomUUID().toString() to
                    it
            },
        )

    /** A shopping list [id] holding [items], each by its id and words, filed under the label of [labelOf] its id. */
    fun addList(name: String, id: String, items: List<Pair<String, String>>, labelOf: Map<String, String> = emptyMap()): String =
        synchronized(this) {
            val list = newList(name, id)
            items.forEach { (itemId, note) -> list.items += newItem(list, obj("note" to note, "labelId" to labelOf[itemId]), itemId) }
            list.id
        }

    fun items(listId: String): List<JsonObject> = synchronized(this) { lists.first { it.id == listId }.items.toList() }

    fun listNamed(name: String): String? = synchronized(this) { lists.firstOrNull { it.json.string("name") == name }?.id }

    val listNames: List<String> get() = synchronized(this) { lists.map { it.json.string("name") } }

    /** Gives the item of [note] the words [to], as one does in Mealie's list. */
    fun changeItem(listId: String, note: String, to: String) =
        synchronized(this) {
            val list = lists.first { it.id == listId }
            val index = list.items.indexOfFirst { it.stringOrNull("note") == note }
            list.items[index] = list.items[index].with("note" to to, "display" to to, "updatedAt" to tick())
        }

    fun checkItem(listId: String, note: String) =
        synchronized(this) {
            val list = lists.first { it.id == listId }
            val index = list.items.indexOfFirst { it.stringOrNull("note") == note }
            list.items[index] = list.items[index].with("checked" to true, "updatedAt" to tick())
        }

    /** What Mealie's importer finds at [url]: the recipe [made]. A link it was not told of holds no recipe. */
    fun page(url: String, made: Made) = synchronized(this) { pages[url] = made }

    /** Requests to [path] are done, but their answers never reach the phone, as when the connection drops while Mealie works. */
    fun loseAnswers(path: String) = synchronized(this) { lostAnswers += path }

    /** Requests to [path] wait for [Hold.release]; with [method], only those. */
    fun hold(path: String, method: String? = null): Hold = Hold(path) { method == null || it == method }.also { holds += it }

    /** Requests to [path] get Mealie's error [code]. */
    fun fail(path: String, code: Int) = synchronized(this) { failures[path] = code }

    /** Requests to [path] are answered again. */
    fun recover(path: String) = synchronized(this) { failures.remove(path) }

    /** Answers requests to its path once released. */
    class Hold internal constructor(private val path: String, private val method: (String) -> Boolean) {
        private val gate = CountDownLatch(1)
        private val arrived = AtomicInteger()

        /** How many requests came to it so far. */
        val waiting: Int get() = arrived.get()

        internal fun matches(request: Request) = request.path == path && method(request.method)

        internal fun await() {
            arrived.incrementAndGet()
            gate.await()
        }

        fun release() = gate.countDown()
    }

    override fun close() {
        quiet.countDown()
        holds.forEach { it.release() }
        server.close()
    }

    private inner class Answering : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val token = request.headers["Authorization"]?.removePrefix("Bearer ")
            val call = Request(request.method, request.url, token, request.body?.utf8().orEmpty())
            log += call
            if (refusing) return dropped()
            if (silent) {
                quiet.await()
                return dropped()
            }
            holds.filter { it.matches(call) }.forEach { it.await() }
            return synchronized(this@FakeMealie) {
                val answer =
                    failures[call.path]?.let { errorAnswer(it) } ?: try {
                        answer(call, request)
                    } catch (refusal: Refusal) {
                        json(refusal.body, refusal.code)
                    }
                if (call.path in lostAnswers) dropped() else answer
            }
        }
    }

    /** Mealie's answer to [call]. */
    private fun answer(call: Request, request: RecordedRequest): MockResponse {
        val method = call.method
        // Only Mealie's API answers; any other address is no Mealie.
        if (!call.path.startsWith("/api/")) return notFound()
        val path = call.path.removePrefix("/api/")
        val parts = path.split('/')
        return when {
            method == "GET" && path == "app/about" -> {
                json(recorded.load("about"))
            }

            method == "POST" && path == "auth/token" -> {
                signIn(call.body)
            }

            parts.matches("media", "recipes", "*", "images", "*") -> {
                images[parts[2]]?.let(::bytes) ?: errorAnswer(NOT_FOUND)
            }

            call.token !in tokens -> {
                errorAnswer(UNAUTHORIZED)
            }

            method == "GET" && path == "users/self" -> {
                json(user)
            }

            method == "POST" && path == "users/api-tokens" -> {
                newApiToken(call.json())
            }

            method == "DELETE" && parts.matches("users", "api-tokens", "*") -> {
                deleted {
                    apiTokens.remove(parts[2].toInt())?.let {
                        tokens -=
                            it
                    }
                }
            }

            method == "GET" && path == "users/self/ratings" -> {
                json(
                    obj("ratings" to JsonArray(ratings.map { (id, rating) -> ratingJson(id, rating) })),
                )
            }

            method == "POST" && parts.matches("users", "*", "ratings", "*") -> {
                rate(parts[3], call.json())
            }

            method == "GET" && path == "groups/self" -> {
                json(group())
            }

            method == "POST" && path == "recipes/create/url" -> {
                importPage(call.json(), stream = false)
            }

            // Mealie 2.0 has neither the steps of an import nor an AI to import with.
            method == "POST" && path.startsWith("recipes/create/") && version == Version.V2 -> {
                json(obj("detail" to "Not Found"), NOT_FOUND)
            }

            method == "POST" && path == "recipes/create/url/stream" -> {
                importPage(call.json(), stream = true)
            }

            method == "POST" && path == "recipes/create/ai" -> {
                importWithAi(request, stream = false)
            }

            method == "POST" && path == "recipes/create/ai/stream" -> {
                importWithAi(request, stream = true)
            }

            method == "GET" && path == "recipes" -> {
                recipesPage(call.url)
            }

            method == "POST" && path == "recipes" -> {
                created(JsonPrimitive(createRecipe(call.json().string("name")).string("slug")))
            }

            method == "GET" && parts.matches("recipes", "*") -> {
                recipeBy(parts[1])?.let { json(recipeJson(it)) } ?: notFound()
            }

            method == "PATCH" && parts.matches("recipes", "*") -> {
                json(patchRecipe(parts[1], call.json()))
            }

            method == "PUT" && parts.matches("recipes", "*") -> {
                json(putRecipe(parts[1], call.json()))
            }

            method == "DELETE" && parts.matches("recipes", "*") -> {
                recipeBy(parts[1])?.let { json(it.also { gone -> drop(gone.string("id")) }) }
                    ?: notFound()
            }

            method == "PUT" && parts.matches("recipes", "*", "image") -> {
                uploadImage(parts[1], request)
            }

            method == "DELETE" && parts.matches("recipes", "*", "image") -> {
                deleteImage(parts[1])
            }

            method == "PATCH" && parts.matches("recipes", "*", "last-made") -> {
                markMade(parts[1], call.json())
            }

            method == "GET" && path == "recipes/timeline/events" -> {
                eventsPage(call.url)
            }

            method == "POST" && path == "recipes/timeline/events" -> {
                createEvent(call.json())
            }

            method == "DELETE" && parts.matches("recipes", "timeline", "events", "*") -> {
                deleted { events.removeAll { it.id == parts[3] } }
            }

            parts.size >= 2 && parts[0] == "organizers" -> {
                organizerCall(method, parts, call)
            }

            method == "GET" && path == "groups/labels" -> {
                json(page(labels))
            }

            method == "POST" && path == "groups/labels" -> {
                json(newLabel(call.json().string("name")))
            }

            method == "PUT" && parts.matches("groups", "labels", "*") -> {
                json(updateLabel(parts[2], call.json()))
            }

            method == "DELETE" && parts.matches("groups", "labels", "*") -> {
                deleted { deleteLabel(parts[2]) }
            }

            method == "GET" && path == "households/cookbooks" -> {
                json(page(cookbooks))
            }

            method == "POST" && path == "households/cookbooks" -> {
                val body = call.json()
                val filter = body.stringOrNull("queryFilterString").orEmpty()
                json(newCookbook(body.string("name"), filter, cookbooks.size + 1, body.stringOrNull("description").orEmpty()))
            }

            method == "PUT" && parts.matches("households", "cookbooks", "*") -> {
                json(updateCookbook(parts[2], call.json()))
            }

            method == "DELETE" && parts.matches("households", "cookbooks", "*") -> {
                deleted { cookbooks.removeAll { it.id == parts[2] } }
            }

            method == "GET" && path == "households/mealplans" -> {
                mealPlans(call.url)
            }

            method == "POST" && path == "households/mealplans" -> {
                val body = call.json()
                val words = body.stringOrNull("title").orEmpty() to body.stringOrNull("text").orEmpty()
                created(newMeal(body.string("date"), body.string("entryType"), words.first, words.second, body.stringOrNull("recipeId")))
            }

            method == "PUT" && parts.matches("households", "mealplans", "*") -> {
                json(updateMeal(parts[2], call.json()))
            }

            method == "DELETE" && parts.matches("households", "mealplans", "*") -> {
                deleted { plan.removeAll { it.id == parts[2] } }
            }

            method == "GET" && path == "households/shopping/lists" -> {
                json(page(lists.map { it.json }))
            }

            method == "POST" && path == "households/shopping/lists" -> {
                created(newList(call.json().string("name")).json)
            }

            method == "GET" && parts.matches("households", "shopping", "lists", "*") -> {
                listAnswer(parts[3])
            }

            method == "PUT" && parts.matches("households", "shopping", "lists", "*") -> {
                renameList(parts[3], call.json())
            }

            method == "DELETE" && parts.matches("households", "shopping", "lists", "*") -> {
                deleted { lists.removeAll { it.id == parts[3] } }
            }

            method == "PUT" && parts.matches("households", "shopping", "lists", "*", "label-settings") -> {
                labelSettings(parts[3], call.body)
            }

            method == "POST" && path == "households/shopping/items" -> {
                created(saveItem(call.json()))
            }

            method == "PUT" && parts.matches("households", "shopping", "items", "*") -> {
                json(updateItem(parts[3], call.json()))
            }

            method == "DELETE" && parts.matches("households", "shopping", "items", "*") -> {
                deleted {
                    lists.forEach {
                        it.items.removeAll { item ->
                            item.id ==
                                parts[3]
                        }
                    }
                }
            }

            else -> {
                notModelled(call)
            }
        }
    }

    // Sign-in and tokens.

    private fun signIn(form: String): MockResponse {
        val fields = form.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val known = fields["username"] == email || fields["username"] == user.string("username")
        if (!known || fields["password"] != PASSWORD) return json(obj("detail" to "Unauthorized"), UNAUTHORIZED)
        val token = "session-token-${++serial}"
        tokens += token
        return json(recorded.load("token").with("access_token" to token))
    }

    private fun newApiToken(body: JsonObject): MockResponse {
        val id = ++serial
        val token = "api-token-$id"
        apiTokens[id] = token
        tokens += token
        return created(recorded.load("api-token").with("name" to body.stringOrNull("name"), "id" to id, "token" to token))
    }

    /** Sets Mealie's clock: what changes from now on changes after [at]. */
    fun timeIs(at: Instant) = synchronized(this) { clock = at }

    /** Signs a test's phone in with a token Mealie knows, as one made in Mealie's settings. */
    fun token(): String = synchronized(this) { "user-token-${++serial}".also { tokens += it } }

    /** Revokes every token, as when the user is removed or signs out everywhere. */
    fun revokeAll() = synchronized(this) { tokens.clear() }

    // Recipes.

    private fun newRecipe(name: String): JsonObject {
        val taken = recipes.mapTo(mutableSetOf()) { slugOf(it.string("name")) } + keptSlugs.values
        var unique = name
        var count = 0
        while (slugOf(unique) in taken) unique = "$name (${++count})"
        val now = tick()
        return recorded.load("recipe-new").with(
            "id" to UUID.randomUUID().toString(),
            "name" to unique,
            "slug" to slugOf(unique),
            "userId" to userId,
            "createdAt" to now,
            "dateAdded" to now.take(DATE_LENGTH),
            "dateUpdated" to now,
            "updatedAt" to now,
            "image" to null,
        )
    }

    private fun createRecipe(name: String): JsonObject = newRecipe(name).also { recipes += it }

    private fun recipeById(id: String) = recipes.firstOrNull { it.string("id") == id }

    /** The recipe [key] names: its id, or the slug Mealie keeps it under; Mealie 2.0 finds one renamed by a patch only by its old slug. */
    private fun recipeBy(key: String): JsonObject? = recipes.firstOrNull { it.string("id") == key || slugKept(it) == key }

    private fun slugKept(recipe: JsonObject): String = keptSlugs[recipe.string("id")] ?: recipe.string("slug")

    /** The recipe as Mealie answers with it: its photo's key, and in Mealie 2.0 when it was last made. */
    private fun recipeJson(recipe: JsonObject): JsonObject = recipe

    private fun patchRecipe(key: String, body: JsonObject): JsonObject {
        val recipe = recipeBy(key) ?: throw Refusal(NOT_FOUND, recorded.load("not-found"))
        stuck(recipe)
        checkLines(body)
        var changed = JsonObject(recipe + body.filterKeys { it in recipe && it != "id" && it != "slug" })
        if ("name" in body) {
            val name = body.string("name")
            val slug = body.stringOrNull("slug") ?: slugOf(name)
            if (taken(slug, recipe)) throw Refusal(BAD_REQUEST, alreadyExists())
            changed = changed.with("slug" to slugOf(name))
            when {
                // Mealie 2.0 keeps the slug a patch does not name, and its recipe cannot be found by its new name.
                version == Version.V2 && "slug" !in body -> keptSlugs[recipe.string("id")] = slugKept(recipe)

                else -> keptSlugs.remove(recipe.string("id"))
            }
        }
        return save(steps(changed))
    }

    private fun putRecipe(key: String, body: JsonObject): JsonObject {
        val recipe = recipeBy(key) ?: throw Refusal(NOT_FOUND, recorded.load("not-found"))
        stuck(recipe)
        checkLines(body)
        val name = body.stringOrNull("name") ?: recipe.string("name")
        if (taken(slugOf(name), recipe)) throw Refusal(BAD_REQUEST, alreadyExists())
        keptSlugs.remove(recipe.string("id"))
        val changed = JsonObject(recipe + body.filterKeys { it in recipe && it != "id" }).with("name" to name, "slug" to slugOf(name))
        return save(steps(changed))
    }

    /** Mealie 2.0 cannot change a recipe a patch renamed: it looks for it under the slug of its name, which it does not keep. */
    private fun stuck(recipe: JsonObject) {
        if (recipe.string("id") in keptSlugs) throw Refusal(SERVER_ERROR, unknownError("NoResultFound"))
    }

    private fun taken(slug: String, recipe: JsonObject) =
        recipes.any { it !== recipe && (slugKept(it) == slug || slugOf(it.string("name")) == slug) }

    /** A unit or food must be Mealie's own, by its id, and a line's reference a random UUID. */
    private fun checkLines(body: JsonObject) {
        for (line in body["recipeIngredient"].objects()) {
            for (field in listOf("unit", "food")) {
                val value = line[field] as? JsonObject ?: continue
                if (value.stringOrNull("id") == null) throw Refusal(SERVER_ERROR, unknownError("ValueError"))
            }
            line.stringOrNull("referenceId")?.let { if (!isUuid4(it)) throw Refusal(UNPROCESSABLE, invalid("referenceId")) }
        }
        for (step in body["recipeInstructions"].objects()) {
            step["ingredientReferences"].objects().forEach { reference ->
                reference.stringOrNull("referenceId")?.let { if (!isUuid4(it)) throw Refusal(UNPROCESSABLE, invalid("referenceId")) }
            }
        }
    }

    /** Mealie gives every step a new id as it keeps it, and keeps of it only what its version knows. */
    private fun steps(recipe: JsonObject): JsonObject {
        val template =
            recorded
                .load("recipe")
                .getValue("recipeInstructions")
                .jsonArray[0]
                .jsonObject
        val steps =
            recipe["recipeInstructions"].objects().map { step ->
                JsonObject(template.mapValues { (field, value) -> step[field] ?: value }).with("id" to UUID.randomUUID().toString())
            }
        val lineTemplate =
            recorded
                .load("recipe")
                .getValue("recipeIngredient")
                .jsonArray[0]
                .jsonObject
        val lines =
            recipe["recipeIngredient"].objects().map { line ->
                JsonObject(lineTemplate.mapValues { (field, value) -> line[field] ?: value })
            }
        return recipe.with("recipeInstructions" to JsonArray(steps), "recipeIngredient" to JsonArray(lines))
    }

    private fun save(recipe: JsonObject): JsonObject {
        val now = tick()
        val saved = recipe.with("updatedAt" to now, "dateUpdated" to now)
        replace(recipes, saved.string("id"), saved)
        return saved
    }

    private fun drop(id: String) {
        recipes.removeAll { it.string("id") == id }
        keptSlugs.remove(id)
        images.remove(id)
        ratings.remove(id)
        events.removeAll { it.string("recipeId") == id }
    }

    private fun recipesPage(url: HttpUrl): MockResponse {
        val pageNumber = url.queryParameter("page")?.toInt() ?: 1
        val perPage = url.queryParameter("perPage")?.toInt() ?: PER_PAGE
        val cookbook = url.queryParameter("cookbook")
        var chosen = recipes.toList()
        if (cookbook != null) {
            val book = cookbooks.firstOrNull { it.id == cookbook } ?: return json(obj("detail" to "cookbook not found"), NOT_FOUND)
            chosen = chosen.filter { held(book.string("queryFilterString"), it) }
        }
        chosen =
            when (url.queryParameter("orderBy")) {
                "updated_at" -> chosen.sortedBy { it.string("updatedAt") }
                else -> chosen.sortedBy { it.string("createdAt") }
            }
        if (url.queryParameter("orderDirection") == "desc") chosen = chosen.reversed()
        val summaries = chosen.map { summary(it) }
        return json(page(summaries, pageNumber, perPage))
    }

    /** A recipe as Mealie lists it: without its ingredients and steps, its time written with "+00:00". */
    private fun summary(recipe: JsonObject): JsonObject {
        val template =
            recorded
                .load("recipes")
                .getValue("items")
                .jsonArray[0]
                .jsonObject
        val listed = JsonObject(template.keys.associateWith { field -> recipe[field] ?: JsonNull })
        return listed.with("updatedAt" to recipe.string("updatedAt").replace("Z", "+00:00"), "slug" to slugKept(recipe))
    }

    private fun uploadImage(slug: String, request: RecordedRequest): MockResponse {
        // A photo goes by the recipe's slug; Mealie finds none by its id.
        val recipe =
            recipes.firstOrNull { slugKept(it) == slug }
                ?: return if (version == Version.V2) notFound() else json(unknownError("NoResultFound"), SERVER_ERROR)
        val image = part(request, "image") ?: return json(invalid("image"), UNPROCESSABLE)
        return json(JsonObject(mapOf("image" to JsonPrimitive(putImage(recipe, image)))))
    }

    /** The part [name] of a multipart request, as its bytes. */
    private fun part(request: RecordedRequest, name: String): ByteArray? = parts(request, name).firstOrNull()

    /** The parts [name] of a multipart request, as their bytes, in order. */
    private fun parts(request: RecordedRequest, name: String): List<ByteArray> {
        val boundary = request.headers["Content-Type"]?.substringAfter("boundary=", "")?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val body = request.body?.toByteArray() ?: return emptyList()
        val marker = "--$boundary".toByteArray()
        val found = mutableListOf<ByteArray>()
        var start = indexOf(body, marker, 0)
        while (start >= 0) {
            val next = indexOf(body, marker, start + marker.size)
            if (next < 0) break
            val chunk = body.copyOfRange(start + marker.size, next)
            val split = indexOf(chunk, "\r\n\r\n".toByteArray(), 0)
            if (split >= 0 && String(chunk, 0, split).contains("name=\"$name\"")) {
                // The part ends with the line break before the next boundary.
                found += chunk.copyOfRange(split + SEPARATOR, chunk.size - LINE_BREAK)
            }
            start = next
        }
        return found
    }

    private fun indexOf(bytes: ByteArray, wanted: ByteArray, from: Int): Int =
        (from..bytes.size - wanted.size).firstOrNull { at -> wanted.indices.all { bytes[at + it] == wanted[it] } } ?: -1

    private fun putImage(recipe: JsonObject, bytes: ByteArray): String {
        val key = UUID.randomUUID().toString().take(IMAGE_KEY)
        images[recipe.string("id")] = bytes
        save(recipe.with("image" to key))
        return key
    }

    private fun deleteImage(slug: String): MockResponse {
        if (version == Version.V2) return json(JsonObject(mapOf("detail" to JsonPrimitive("Method Not Allowed"))), METHOD_NOT_ALLOWED)
        val recipe = recipes.firstOrNull { slugKept(it) == slug } ?: return notFound()
        images.remove(recipe.string("id"))
        save(recipe.with("image" to null))
        return deleted {}
    }

    private fun markMade(key: String, body: JsonObject): MockResponse {
        val recipe = recipeBy(key) ?: return notFound()
        stuck(recipe)
        val at = body.string("timestamp")
        return if (version == Version.V2) {
            json(save(recipe.with("lastMade" to at)))
        } else {
            lastMade[recipe.string("id")] = at
            json(save(recipe))
        }
    }

    private fun rate(key: String, body: JsonObject): MockResponse {
        val recipe = recipeBy(key) ?: return notFound()
        val id = recipe.string("id")
        val before = ratings[id]
        ratings[id] = (body.doubleOrNull("rating") ?: before?.first) to (body.booleanOrNull("isFavorite") ?: before?.second ?: false)
        // The newest Mealie counts a rating as a change of the recipe.
        if (version == Version.Latest) save(recipe)
        return json(JsonNull)
    }

    private fun ratingJson(id: String, rating: Pair<Double?, Boolean>) =
        obj("recipeId" to id, "rating" to rating.first, "isFavorite" to rating.second)

    // Imports.

    /** The group, with an AI set up where a test gives Mealie one; Mealie 2.0 has no AI to tell of. */
    private fun group(): JsonObject {
        val group = recorded.load("group")
        val settings = group["aiProviderSettings"] as? JsonObject ?: return group
        val on = ai != null
        return group.with("aiProviderSettings" to settings.with("aiEnabled" to on, "imageProviderEnabled" to (on && aiReadsPhotos)))
    }

    /** Mealie's importer reads the page a test told of, and keeps its recipe, with the link it came from. */
    private fun importPage(body: JsonObject, stream: Boolean): MockResponse {
        val url = body.string("url")
        val made = pages[url] ?: return importRefused("BAD_RECIPE_DATA", stream)
        val recipe = make(made, url)
        return if (stream) {
            events("progress" to obj("message" to "Fetching webpage..."), "done" to obj("slug" to recipe.string("slug")))
        } else {
            created(JsonPrimitive(recipe.string("slug")))
        }
    }

    /** Mealie's AI reads what it is sent, as the test has it, and Mealie keeps its recipe, with the first photo as the recipe's. */
    private fun importWithAi(request: RecordedRequest, stream: Boolean): MockResponse {
        val reads = ai ?: return importRefused("AI services are not enabled", stream)
        val photos = parts(request, "images")
        if (photos.isNotEmpty() && !aiReadsPhotos) return importRefused("AI image services are not enabled", stream)
        val words = { name: String -> part(request, name)?.decodeToString() }
        val input = AiInput(words("content"), words("url"), words("translateLanguage"), photos.size)
        val made = reads(input) ?: return importRefused("No recipe was found in the provided source", stream)
        var recipe = make(made, input.url)
        photos.firstOrNull()?.let { putImage(recipe, it) }
        recipe = recipeById(recipe.string("id"))!!
        return if (stream) {
            events("progress" to obj("message" to "Reading source with AI..."), "done" to obj("slug" to recipe.string("slug")))
        } else {
            created(JsonPrimitive(recipe.string("slug")))
        }
    }

    /** Keeps the recipe an import [made], from [source] where it came from a link. */
    private fun make(made: Made, source: String?): JsonObject = save(steps(createRecipe(made.name).with(*made.fields, "orgURL" to source)))

    /** Mealie found no recipe: an error event, or a refusal where it answers once it is done. */
    private fun importRefused(message: String, stream: Boolean): MockResponse =
        if (stream) {
            events("error" to obj("message" to message))
        } else {
            json(obj("detail" to obj("message" to message, "error" to true, "exception" to null)), BAD_REQUEST)
        }

    /** A stream of server-sent events, each its name and its data. */
    private fun events(vararg events: Pair<String, JsonObject>): MockResponse =
        MockResponse
            .Builder()
            .addHeader("Content-Type", "text/event-stream")
            .body(events.joinToString("") { (event, data) -> "event: $event\ndata: $data\n\n" })
            .build()

    // The timeline.

    private fun newEvent(recipeId: String, subject: String, type: String, timestamp: String): JsonObject {
        val now = tick()
        return recorded.load("timeline-event").with(
            "id" to UUID.randomUUID().toString(),
            "recipeId" to recipeId,
            "subject" to subject,
            "eventType" to type,
            "timestamp" to timestamp,
            "createdAt" to now,
            "updatedAt" to now,
        )
    }

    private fun createEvent(body: JsonObject): MockResponse {
        val recipe = recipeById(body.string("recipeId")) ?: return notFound()
        val at = body.stringOrNull("timestamp") ?: tick()
        val event = newEvent(recipe.string("id"), body.string("subject"), body.string("eventType"), at)
        events += event
        return created(event)
    }

    private fun eventsPage(url: HttpUrl): MockResponse {
        val filter = url.queryParameter("queryFilter").orEmpty()
        val types =
            Regex("""eventType IN \[(.*)]""")
                .find(filter)
                ?.groupValues
                ?.get(1)
                ?.let(::quoted)
        val recipe = Regex("""recipeId = "([^"]+)"""").find(filter)?.groupValues?.get(1)
        val chosen =
            events.filter { (types == null || it.string("eventType") in types) && (recipe == null || it.string("recipeId") == recipe) }
        return json(page(chosen, url.queryParameter("page")?.toInt() ?: 1, url.queryParameter("perPage")?.toInt() ?: PER_PAGE))
    }

    // Categories, tags and tools.

    private fun organizerCall(method: String, parts: List<String>, call: Request): MockResponse {
        val kind = parts[1]
        val known = organizers[kind] ?: return notModelled(call)
        return when {
            method == "GET" && parts.size == 2 -> {
                json(page(known))
            }

            method == "POST" && parts.size == 2 -> {
                json(newOrganizer(kind, call.json().string("name")), CREATED)
            }

            method == "PUT" && parts.size == 3 -> {
                val renamed = call.json().let { body -> body.with("slug" to slugOf(body.string("name"))) }
                replace(known, parts[2], JsonObject(known.first { it.string("id") == parts[2] } + renamed))
                renameInRecipes(kind, renamed)
                json(known.first { it.string("id") == parts[2] })
            }

            method == "DELETE" && parts.size == 3 -> {
                deleted { removeOrganizer(kind, parts[2]) }
            }

            else -> {
                notModelled(call)
            }
        }
    }

    private fun newOrganizer(kind: String, name: String, id: String = UUID.randomUUID().toString()): JsonObject {
        val known = organizers.getValue(kind)
        // Mealie gives each slug to one organizer; the newest says so with 409, Mealie 2.0 with 400.
        if (known.any { it.string("slug") == slugOf(name) }) {
            throw Refusal(if (version == Version.V2) BAD_REQUEST else CONFLICT, unknownError("IntegrityError"))
        }
        val template =
            recorded.load(
                if (kind == "tools") {
                    "tool"
                } else if (kind == "tags") {
                    "tag"
                } else {
                    "category"
                },
            )
        return template.with("id" to id, "name" to name, "slug" to slugOf(name)).also { known += it }
    }

    private fun field(kind: String) = mapOf("categories" to "recipeCategory", "tags" to "tags", "tools" to "tools").getValue(kind)

    private fun renameInRecipes(kind: String, organizer: JsonObject) {
        val field = field(kind)
        recipes.toList().forEach { recipe ->
            val filed = recipe[field].objects()
            if (filed.any { it.string("id") == organizer.string("id") }) {
                val renamed = filed.map { if (it.id == organizer.id) JsonObject(it + organizer.filterKeys { key -> key in it }) else it }
                replace(recipes, recipe.id, recipe.with(field to JsonArray(renamed)))
            }
        }
    }

    private fun removeOrganizer(kind: String, id: String) {
        organizers.getValue(kind).removeAll { it.string("id") == id }
        val field = field(kind)
        recipes.toList().forEach { recipe ->
            replace(recipes, recipe.string("id"), recipe.with(field to JsonArray(recipe[field].objects().filter { it.string("id") != id })))
        }
    }

    // Labels, which are the aisles.

    private fun newLabel(name: String, id: String = UUID.randomUUID().toString()): JsonObject {
        val label = recorded.load("label").with("id" to id, "name" to name)
        labels += label
        // A new label goes at the end of every list's order.
        lists.forEach { list ->
            list.json = list.json.with("labelSettings" to JsonArray(settingsOf(list) + setting(list, label, settingsOf(list).size)))
        }
        return label
    }

    private fun updateLabel(id: String, body: JsonObject): JsonObject {
        val label = JsonObject(labels.first { it.string("id") == id } + body.filterKeys { it == "name" || it == "color" })
        replace(labels, id, label)
        return label
    }

    private fun deleteLabel(id: String) {
        labels.removeAll { it.string("id") == id }
        lists.forEach { list ->
            list.json = list.json.with("labelSettings" to JsonArray(settingsOf(list).filter { it.stringOrNull("labelId") != id }))
            list.items.replaceAll { if (it.stringOrNull("labelId") == id) it.with("labelId" to null, "label" to null) else it }
        }
    }

    private fun settingsOf(list: ShoppingList) = list.json["labelSettings"].objects()

    private fun setting(list: ShoppingList, label: JsonObject, position: Int) =
        JsonObject(
            mapOf(
                "shoppingListId" to JsonPrimitive(list.id),
                "labelId" to JsonPrimitive(label.string("id")),
                "position" to JsonPrimitive(position),
                "id" to JsonPrimitive(UUID.randomUUID().toString()),
                "label" to label,
            ),
        )

    // Cookbooks.

    private fun newCookbook(name: String, filter: String, position: Int, description: String = ""): JsonObject {
        val book =
            recorded.load("cookbook").with(
                "id" to UUID.randomUUID().toString(),
                "name" to name,
                "slug" to slugOf(name),
                "description" to description,
                "position" to position,
                "queryFilterString" to filter,
                "queryFilter" to queryFilter(filter),
            )
        cookbooks += book
        return book
    }

    private fun updateCookbook(id: String, body: JsonObject): JsonObject {
        val filter = body.stringOrNull("queryFilterString")
        val book =
            JsonObject(cookbooks.first { it.id == id } + body.filterKeys { it in CookbookFields })
                .let { if (filter != null) it.with("queryFilter" to queryFilter(filter)) else it }
                .let { it.with("slug" to slugOf(it.string("name"))) }
        replace(cookbooks, id, book)
        return book
    }

    /** Mealie's reading of a cookbook's filter: its parts, each an attribute, an operator and the values. */
    private fun queryFilter(filter: String): JsonObject {
        val parts =
            filter.split(" AND ").filter { it.isNotBlank() }.mapIndexed { index, part ->
                val match = Regex("""(\S+) (IN|CONTAINS ALL|NOT IN) \[(.*)]""").find(part.trim())
                JsonObject(
                    mapOf(
                        "leftParenthesis" to JsonNull,
                        "rightParenthesis" to JsonNull,
                        "logicalOperator" to if (index == 0) JsonNull else JsonPrimitive("AND"),
                        "attributeName" to JsonPrimitive(match?.groupValues?.get(1)),
                        "relationalOperator" to JsonPrimitive(match?.groupValues?.get(2)),
                        "value" to JsonArray(quoted(match?.groupValues?.get(3).orEmpty()).map(::JsonPrimitive)),
                    ),
                )
            }
        return JsonObject(mapOf("parts" to JsonArray(parts)))
    }

    /** Whether [recipe] is in a cookbook of [filter]. */
    private fun held(filter: String, recipe: JsonObject): Boolean =
        queryFilter(filter).getValue("parts").jsonArray.all { element ->
            val part = element.jsonObject
            val ids =
                part
                    .getValue("value")
                    .jsonArray
                    .map { it.jsonPrimitive().content }
                    .toSet()
            val field = if (part.string("attributeName").startsWith("recipe_category")) "recipeCategory" else "tags"
            val filed = recipe[field].objects().map { it.string("id") }.toSet()
            when (part.string("relationalOperator")) {
                "IN" -> filed.any { it in ids }
                "CONTAINS ALL" -> filed.containsAll(ids)
                else -> filed.none { it in ids }
            }
        }

    // The meal plan.

    private fun newMeal(
        date: String,
        entryType: String,
        title: String,
        text: String,
        recipeId: String?,
        id: Int? = null,
    ): JsonObject {
        val meal =
            recorded
                .load("mealplan")
                .with(
                    "id" to (id ?: ++serial),
                    "date" to date,
                    "entryType" to entryType,
                    "title" to title,
                    "text" to text,
                    "recipeId" to recipeId,
                    "recipe" to recipeId?.let { recipeById(it)?.let(::summary) },
                ).let { if ("updatedAt" in it) it.with("updatedAt" to tick()) else it }
        plan += meal
        return meal
    }

    private fun updateMeal(id: String, body: JsonObject): JsonObject {
        val before = plan.first { it.string("id") == id }
        val meal =
            JsonObject(before + body.filterKeys { it in setOf("date", "entryType", "title", "text", "recipeId") })
                .let { if ("updatedAt" in it) it.with("updatedAt" to tick()) else it }
        replace(plan, id, meal)
        return meal
    }

    private fun mealPlans(url: HttpUrl): MockResponse {
        val start = url.queryParameter("start_date").orEmpty()
        val end = url.queryParameter("end_date").orEmpty()
        return json(page(plan.filter { it.string("date") in start..end }.sortedBy { it.string("date") }))
    }

    // Shopping lists.

    private fun newList(name: String, id: String = UUID.randomUUID().toString()): ShoppingList {
        val now = tick()
        val list =
            ShoppingList(
                recorded.load("shopping-list-new").with(
                    "id" to id,
                    "name" to name,
                    "createdAt" to now,
                    "updatedAt" to now,
                    "listItems" to JsonArray(emptyList()),
                ),
            )
        list.json = list.json.with("labelSettings" to JsonArray(labels.mapIndexed { position, label -> setting(list, label, position) }))
        lists += list
        return list
    }

    private fun listById(id: String) = lists.firstOrNull { it.id == id }

    private fun listJson(list: ShoppingList): JsonObject =
        list.json.with("listItems" to JsonArray(list.items.sortedBy { it.int("position") }))

    private fun listAnswer(id: String): MockResponse = listById(id)?.let { json(listJson(it)) } ?: notFound()

    private fun renameList(id: String, body: JsonObject): MockResponse {
        val list = listById(id) ?: return notFound()
        list.json = list.json.with("name" to body.string("name"), "updatedAt" to tick())
        return json(listJson(list))
    }

    private fun labelSettings(id: String, body: String): MockResponse {
        val list = listById(id) ?: return notFound()
        val sent = Json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
        val positions = sent.associate { it.string("labelId") to it.int("position") }
        val placed = settingsOf(list).map { it.with("position" to (positions[it.string("labelId")] ?: it.int("position"))) }
        list.json = list.json.with("labelSettings" to JsonArray(placed.sortedBy { it.int("position") }))
        return json(listJson(list))
    }

    private fun newItem(list: ShoppingList, body: JsonObject, id: String = UUID.randomUUID().toString()): JsonObject {
        val now = tick()
        val template =
            recorded
                .load("shopping-list")
                .getValue("listItems")
                .jsonArray[0]
                .jsonObject
        val label = body.stringOrNull("labelId")?.let { labelId -> labels.firstOrNull { it.string("id") == labelId } }
        return JsonObject(template + body.filterKeys { it in template })
            .with(
                "id" to id,
                "shoppingListId" to list.id,
                "display" to body.stringOrNull("note").orEmpty(),
                "labelId" to label?.string("id"),
                "label" to label,
                "createdAt" to now,
                "updatedAt" to now,
                "position" to (body.intOrNull("position") ?: list.items.size),
                "checked" to (body.booleanOrNull("checked") ?: false),
                "quantity" to (body.doubleOrNull("quantity") ?: 0.0),
            )
    }

    /** An item made, or joined with an open one of the same words, as Mealie does; under the id it brings, where it brings one. */
    private fun saveItem(body: JsonObject): JsonObject {
        val list = listById(body.string("shoppingListId")) ?: throw Refusal(NOT_FOUND, recorded.load("not-found"))
        val id = body.stringOrNull("id")
        val same = list.items.firstOrNull { it.string("id") == id }
        val joined =
            same ?: list.items.firstOrNull {
                !it.boolean("checked") && it.stringOrNull("note") == body.stringOrNull("note") && it.stringOrNull("foodId") == null
            }
        if (joined != null) {
            val kept = joined.with("updatedAt" to tick())
            list.items.replaceAll { if (it.string("id") == kept.string("id")) kept else it }
            return answerOf(updated = listOf(kept))
        }
        val item = newItem(list, body, id ?: UUID.randomUUID().toString())
        list.items += item
        return answerOf(created = listOf(item))
    }

    private fun updateItem(id: String, body: JsonObject): JsonObject {
        val list = lists.firstOrNull { list -> list.items.any { it.id == id } } ?: throw Refusal(NOT_FOUND, recorded.load("not-found"))
        val before = list.items.first { it.string("id") == id }
        val label = body.stringOrNull("labelId")?.let { labelId -> labels.firstOrNull { it.string("id") == labelId } }
        val item =
            JsonObject(before + body.filterKeys { it in before && it != "id" && it != "label" })
                .with("label" to label, "display" to (body.stringOrNull("note") ?: before.stringOrNull("note")), "updatedAt" to tick())
        list.items.replaceAll { if (it.string("id") == id) item else it }
        return answerOf(updated = listOf(item))
    }

    private fun answerOf(created: List<JsonObject> = emptyList(), updated: List<JsonObject> = emptyList()) =
        obj("createdItems" to JsonArray(created), "updatedItems" to JsonArray(updated), "deletedItems" to JsonArray(emptyList()))

    // Answers.

    private fun page(items: List<JsonObject>, number: Int = 1, perPage: Int = -1): JsonObject {
        val size = if (perPage <= 0) items.size.coerceAtLeast(1) else perPage
        val chunk = items.drop((number - 1) * size).take(size)
        val pages = (items.size + size - 1) / size
        return recorded.load("recipes").with(
            "page" to number,
            "per_page" to perPage,
            "total" to items.size,
            "total_pages" to pages,
            "items" to JsonArray(chunk),
            "next" to null,
            "previous" to null,
        )
    }

    private fun tick(): String {
        clock = clock.plusSeconds(1)
        return DateTimeFormatter.ISO_INSTANT.format(clock.atOffset(ZoneOffset.UTC).toInstant()).replace("Z", ".000000Z")
    }

    private fun deleted(change: () -> Unit): MockResponse {
        change()
        return json(JsonObject(mapOf("message" to JsonPrimitive(""), "error" to JsonPrimitive(false))))
    }

    private fun notModelled(call: Request): MockResponse {
        problems += "not modelled: $call"
        return errorAnswer(NOT_IMPLEMENTED)
    }

    private fun notFound() = json(recorded.load("not-found"), NOT_FOUND)

    private fun alreadyExists() = obj("detail" to obj("message" to "Recipe already exists", "error" to true))

    private fun unknownError(exception: String) =
        obj("detail" to obj("message" to "Unknown Error", "error" to true, "exception" to exception))

    private fun invalid(field: String) =
        obj("detail" to JsonArray(listOf(obj("type" to "uuid_version", "loc" to JsonArray(listOf(JsonPrimitive(field)))))))

    private fun dropped() = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()

    private fun errorAnswer(code: Int) = json(JsonObject(mapOf("detail" to JsonPrimitive("HTTP $code"))), code)

    private fun created(body: JsonElement) = json(body, CREATED)

    private fun json(body: JsonElement, code: Int = OK) =
        MockResponse
            .Builder()
            .code(code)
            .addHeader("Content-Type", "application/json")
            .body(body.toString())
            .build()

    private fun bytes(body: ByteArray) =
        MockResponse
            .Builder()
            .addHeader("Content-Type", "image/webp")
            .body(okio.Buffer().write(body))
            .build()

    private fun Request.json(): JsonObject = Json.parseToJsonElement(body).jsonObject

    /** A request Mealie refuses, with its answer. */
    private class Refusal(val code: Int, val body: JsonElement) : RuntimeException()

    companion object {
        const val PASSWORD = "MyPassword"

        private const val OK = 200
        private const val CREATED = 201
        private const val BAD_REQUEST = 400
        private const val UNAUTHORIZED = 401
        private const val NOT_FOUND = 404
        private const val METHOD_NOT_ALLOWED = 405
        private const val CONFLICT = 409
        private const val UNPROCESSABLE = 422
        private const val SERVER_ERROR = 500
        private const val NOT_IMPLEMENTED = 501
        private const val PER_PAGE = 50
        private const val IMAGE_KEY = 4
        private const val DATE_LENGTH = 10
        private const val SEPARATOR = 4
        private const val LINE_BREAK = 2

        /** The slug Mealie makes of a name, as its slugify does. */
        fun slugOf(name: String): String =
            Normalizer
                .normalize(name.lowercase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFKD)
                .replace(Regex("""\p{Mn}+"""), "")
                .replace(Regex("""[^a-z0-9]+"""), "-")
                .trim('-')

        private fun isUuid4(id: String) = runCatching { UUID.fromString(id).version() == 4 }.getOrDefault(false)
    }
}

/** The answers the real Mealie of one version gave, recorded in test/resources/mealie/[folder]. */
private class Recorded(private val folder: String) {
    private val cache = mutableMapOf<String, JsonObject>()

    fun load(name: String): JsonObject =
        cache.getOrPut(name) {
            val text = FakeMealie::class.java.getResource("/mealie/$folder/$name.json")!!.readText()
            Json.parseToJsonElement(text).jsonObject
        }
}

private fun List<String>.matches(vararg pattern: String) =
    size == pattern.size && pattern.indices.all { pattern[it] == "*" || pattern[it] == this[it] }

private fun JsonObject.with(vararg fields: Pair<String, Any?>): JsonObject =
    JsonObject(this + fields.associate { (key, value) -> key to toJson(value) })

private fun obj(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(fields.associate { (key, value) -> key to toJson(value) })

private val JsonObject.id: String get() = string("id")

/** What of a cookbook a change may name. */
private val CookbookFields = setOf("name", "description", "position", "queryFilterString", "public")

private fun toJson(value: Any?): JsonElement =
    when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        else -> error("Cannot write $value")
    }

private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

private fun JsonElement.jsonPrimitive(): JsonPrimitive = this as JsonPrimitive

private fun quoted(list: String): List<String> = Regex("\"([^\"]*)\"").findAll(list).map { it.groupValues[1] }.toList()

private fun JsonObject.string(field: String): String = (getValue(field) as JsonPrimitive).content

private fun JsonObject.stringOrNull(field: String): String? = (this[field] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

private fun JsonObject.int(field: String): Int = stringOrNull(field)?.toDoubleOrNull()?.toInt() ?: 0

private fun JsonObject.intOrNull(field: String): Int? = stringOrNull(field)?.toDoubleOrNull()?.toInt()

private fun JsonObject.doubleOrNull(field: String): Double? = stringOrNull(field)?.toDoubleOrNull()

private fun JsonObject.boolean(field: String): Boolean = stringOrNull(field) == "true"

private fun JsonObject.booleanOrNull(field: String): Boolean? = stringOrNull(field)?.toBooleanStrictOrNull()

private fun replace(list: MutableList<JsonObject>, id: String, with: JsonObject) {
    val index = list.indexOfFirst { it.string("id") == id }
    if (index >= 0) list[index] = with
}
