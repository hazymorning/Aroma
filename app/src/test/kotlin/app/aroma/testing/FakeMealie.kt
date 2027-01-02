package app.aroma.testing

import app.aroma.data.sync.mealie.id
import app.aroma.data.sync.mealie.json
import app.aroma.data.sync.mealie.objects
import app.aroma.data.sync.mealie.text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.HttpUrl
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import java.io.Closeable
import java.net.URLDecoder
import java.text.Normalizer
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class FakeMealie(private val version: Version = Version.Latest) : Closeable {
    enum class Version { V2, Latest }

    private val server = MockWebServer()
    private val recorded = Recorded(version.name.lowercase())
    private val user = recorded.load("user")
    private val tokens = mutableSetOf<String>()
    private val apiTokens = mutableMapOf<String, String>()
    private val nameTaken = if (version == Version.V2) BAD_REQUEST else CONFLICT
    private var serial = 0
    private var clock = Instant.parse("2026-11-23T17:30:00Z")

    private val recipes = mutableListOf<JsonObject>()
    private val goneFoods = mutableSetOf<String>()
    private val photos = mutableMapOf<String, ByteArray>()

    /** By their address, as a proxy before Mealie keeps them. */
    private val keptPhotos = mutableMapOf<String, ByteArray>()
    private val ratings = mutableMapOf<String, JsonObject>()
    private val organizers = listOf("categories", "tags", "tools").associateWith { mutableListOf<JsonObject>() }
    private val labels = mutableListOf<JsonObject>()
    private val cookbooks = mutableListOf<JsonObject>()
    private val cookbookRecipes = mutableMapOf<String, Set<String>>()
    private val events = mutableListOf<JsonObject>()
    private val plan = mutableListOf<JsonObject>()
    private val lists = mutableListOf<JsonObject>()
    private val pages = mutableMapOf<String, JsonObject>()

    private val log = CopyOnWriteArrayList<Request>()
    private val holds = CopyOnWriteArrayList<Hold>()
    private val failures = mutableMapOf<String, Refusal>()
    private val lostRequests = mutableSetOf<String>()
    private val lostAnswers = mutableSetOf<String>()

    val requests: List<Request> get() = log

    val problems = CopyOnWriteArrayList<String>()

    @Volatile var isDown = false

    val readOnly = CopyOnWriteArrayList<String>()

    /** Mealie's list misses a recipe that changes while its pages are read. */
    val unlisted = CopyOnWriteArrayList<String>()

    val favoritesOfOthers = CopyOnWriteArrayList<String>()

    init {
        server.serverSocketFactory = SendingAtOnce
        server.dispatcher = Answering()
        server.start()
    }

    val url: String = server.url("/").toString().trimEnd('/')
    val userId: String = user.id
    val email: String = user.string("email")
    val password = "MyPassword"

    class Request(
        val method: String,
        val url: HttpUrl,
        val token: String?,
        val body: String,
    ) {
        val path: String get() = url.encodedPath

        override fun toString() = "$method $path${url.encodedQuery?.let { "?$it" }.orEmpty()}"
    }

    class Hold internal constructor(private val path: String, private val method: String?) {
        private val gate = CountDownLatch(1)
        private val arrived = AtomicInteger()

        val waiting: Int get() = arrived.get()

        @Volatile var isAnswered = false
            internal set

        internal fun matches(request: Request) = request.path == path && (method == null || request.method == method)

        internal fun await() {
            arrived.incrementAndGet()
            gate.await()
        }

        fun release() = gate.countDown()
    }

    fun hold(path: String, method: String? = null): Hold = Hold(path, method).also { holds += it }

    /** [reason] is what Mealie calls an error of its own. */
    fun fail(path: String, code: Int, reason: String? = null) =
        synchronized(this) { failures[path] = Refusal(code, obj("detail" to obj("exception" to reason))) }

    fun recover(path: String): Unit = synchronized(this) { failures -= path }

    fun loseRequest(method: String, path: String) = synchronized(this) { lostRequests += "$method $path" }

    /** Does what it is asked for next, but the connection breaks before the answer. */
    fun loseAnswer(method: String, path: String) = synchronized(this) { lostAnswers += "$method $path" }

    override fun close() {
        holds.forEach { it.release() }
        server.close()
    }

    fun timeIs(now: Instant) = synchronized(this) { clock = now }

    fun token(): String = synchronized(this) { newToken() }

    val recipeNames: List<String> get() = synchronized(this) { recipes.map { it.string("name") } }

    fun recipe(id: String): JsonObject = synchronized(this) { recipes.first { it.id == id } }

    fun addRecipe(name: String, vararg fields: Pair<String, Any?>, id: String = UUID.randomUUID().toString()): String =
        synchronized(this) {
            recipes += newRecipe(name).with("id" to id)
            if (fields.isNotEmpty()) change(id, *fields)
            id
        }

    fun change(id: String, vararg fields: Pair<String, Any?>) = synchronized(this) { save(recipe(id).with(*fields)) }

    /** Mealie deletes a recipe with its planned meals and the times it was made. Those that use it as an ingredient keep their date. */
    fun removeRecipe(id: String) =
        synchronized(this) {
            recipes -= recipe(id)
            listOf(plan, events).forEach { uses -> uses.removeAll { it.text("recipeId") == id } }
            changeLines { if ((it["referencedRecipe"] as? JsonObject)?.id == id) it.with("referencedRecipe" to null) else it }
        }

    /** Puts a food together with [other], or deletes it. The recipes that use it keep their date. */
    fun replaceFood(id: String, other: JsonObject?) =
        synchronized(this) {
            goneFoods += id
            changeLines { it.withoutGoneFood(other) }
        }

    private fun changeLines(change: (JsonObject) -> JsonObject) =
        recipes.replaceAll { it.with("recipeIngredient" to JsonArray(it["recipeIngredient"].objects().map(change))) }

    private fun JsonObject.withoutGoneFood(other: JsonObject? = null): JsonObject =
        if ((this["food"] as? JsonObject)?.id in goneFoods) with("food" to other) else this

    fun setPhoto(id: String, photo: ByteArray) = synchronized(this) { save(recipe(id), photo) }

    fun rate(id: String, rating: Double?, favorite: Boolean) =
        synchronized(this) { rate(obj("recipeId" to id, "rating" to rating, "isFavorite" to favorite)) }

    fun organizerNames(kind: String): List<String> = synchronized(this) { organizers.getValue(kind).map { it.string("name") } }

    fun addOrganizer(kind: String, name: String, id: String = UUID.randomUUID().toString()): String =
        synchronized(this) { newOrganizer(kind, name, id).id }

    fun filed(kind: String, id: String) = synchronized(this) { JsonArray(organizers.getValue(kind).filter { it.id == id }) }

    fun renameOrganizer(kind: String, id: String, name: String): JsonObject =
        synchronized(this) {
            checkName(kind, name, id)
            val known = organizers.getValue(kind)
            val renamed = known.first { it.id == id }.with("name" to name, "slug" to slugOf(name))
            known.replace(renamed)
            fileAgain(kind)
            renamed
        }

    fun removeOrganizer(kind: String, id: String) =
        synchronized(this) {
            organizers.getValue(kind).remove(id)
            fileAgain(kind)
        }

    /** The recipes filed under one of them keep their date. */
    fun mergeCategories(from: String, into: String) =
        synchronized(this) {
            val other = organizers.getValue("categories").first { it.id == into }
            recipes.replaceAll { recipe ->
                val filed = recipe["recipeCategory"].objects().map { if (it.id == from) other else it }
                recipe.with("recipeCategory" to JsonArray(filed.distinct()))
            }
            removeOrganizer("categories", from)
        }

    private fun fileAgain(kind: String) {
        val field = if (kind == "categories") "recipeCategory" else kind
        val known = organizers.getValue(kind).associateBy { it.id }
        recipes.replaceAll { recipe -> recipe.with(field to JsonArray(recipe[field].objects().mapNotNull { known[it.id] })) }
    }

    val labelNames: List<String> get() = synchronized(this) { labels.map { it.string("name") } }

    fun addLabel(name: String, id: String = UUID.randomUUID().toString()): String = synchronized(this) { newLabel(name, id).id }

    /** Two labels can't have the same name. */
    fun renameLabel(id: String, name: String): JsonObject =
        synchronized(this) {
            if (labels.any { it.id != id && it.string("name") == name }) refuse(nameTaken)
            labels.first { it.id == id }.with("name" to name).also(labels::replace)
        }

    val cookbookNames: List<String> get() = synchronized(this) { cookbooks.map { it.string("name") } }

    fun addCookbook(name: String, filter: String, vararg recipes: String, id: String = UUID.randomUUID().toString()): String =
        synchronized(this) {
            newCookbook(obj("name" to name, "queryFilterString" to filter), id).id.also { cookbookRecipes[it] = recipes.toSet() }
        }

    fun changeCookbook(id: String, vararg fields: Pair<String, Any?>): JsonObject =
        synchronized(this) { filtered(cookbooks.first { it.id == id }.with(*fields)).also { cookbooks.replace(it) } }

    val timeline: List<JsonObject> get() = synchronized(this) { events.toList() }

    fun clearTimeline() = synchronized(this) { events.clear() }

    val planned: List<JsonObject> get() = synchronized(this) { plan.toList() }

    fun plan(date: String, entryType: String, recipeId: String, id: Int): JsonObject =
        synchronized(this) { newMeal(obj("date" to date, "entryType" to entryType, "recipeId" to recipeId), id) }

    fun changeMeal(id: Int, vararg fields: Pair<String, Any?>) =
        synchronized(this) { plan.replace(plan.first { it.id == "$id" }.with(*fields)) }

    val listNames: List<String> get() = synchronized(this) { lists.map { it.string("name") } }

    fun listNamed(name: String): String = synchronized(this) { lists.first { it.string("name") == name }.id }

    /** Empties the plan, the lists and the cookbooks, all of which belong to a household in Mealie. */
    fun clearHousehold() = synchronized(this) { listOf(plan, lists, cookbooks).forEach { it.clear() } }

    fun items(listId: String): List<JsonObject> = synchronized(this) { list(listId)["listItems"].objects() }

    fun changeItem(id: String, vararg fields: Pair<String, Any?>) = synchronized(this) { updateItem(id, obj(*fields)) }

    fun removeItems(listId: String) = synchronized(this) { lists.replace(list(listId).with("listItems" to JsonArray(emptyList()))) }

    fun addList(name: String, vararg notes: String): String =
        addList(name, UUID.randomUUID().toString(), noteOf = notes.associateBy { UUID.randomUUID().toString() })

    fun addList(name: String, id: String, noteOf: Map<String, String>, labelOf: Map<String, String> = emptyMap()): String =
        synchronized(this) {
            newList(name, id)
            for ((item, note) in noteOf) createItem(obj("id" to item, "shoppingListId" to id, "note" to note, "labelId" to labelOf[item]))
            id
        }

    fun addPage(url: String, name: String, vararg fields: Pair<String, Any?>) =
        synchronized(this) { pages[url] = obj("name" to name, "orgURL" to url, *fields) }

    private inner class Answering : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val token = request.headers["Authorization"]?.removePrefix("Bearer ")
            val call = Request(request.method, request.url, token, request.body?.utf8().orEmpty())
            log += call
            if (isDown) return dropped()
            val held = holds.filter { it.matches(call) }.onEach { it.await() }
            return synchronized(this@FakeMealie) {
                held.forEach { it.isAnswered = true }
                if (lostRequests.remove("${call.method} ${call.path}")) return dropped()
                val answer =
                    try {
                        answer(call, request)
                    } catch (refusal: Refusal) {
                        json(refusal.body, refusal.code)
                    }
                if (lostAnswers.remove("${call.method} ${call.path}")) dropped() else answer
            }
        }
    }

    private fun answer(call: Request, request: RecordedRequest): MockResponse {
        val parts = call.path.removePrefix("/api/").split('/')

        fun asks(method: String, path: String): Boolean {
            val wanted = path.split('/')
            return call.method == method && wanted.size == parts.size && wanted.indices.all { wanted[it] == "*" || wanted[it] == parts[it] }
        }

        val failure = failures[call.path]
        return when {
            failure != null -> throw failure
            asks("GET", "app/about") -> json(recorded.load("about"))
            asks("POST", "auth/token") -> signIn(call.body)
            asks("GET", "media/recipes/*/images/*") -> photo(keptPhotos.getOrPut("${call.url}") { photos[parts[2]] ?: refuse(NOT_FOUND) })
            call.token !in tokens -> refuse(UNAUTHORIZED)
            call.method != "GET" && readOnly.any { call.path.startsWith(it) } -> refuse(FORBIDDEN)
            asks("GET", "users/self") -> json(user)
            asks("POST", "users/api-tokens") -> newApiToken(call.json())
            asks("DELETE", "users/api-tokens/*") -> deleted { tokens -= apiTokens.getValue(parts[2]) }
            asks("GET", "users/self/ratings") -> json(obj("ratings" to JsonArray(ratings.values.toList())))
            asks("POST", "users/*/ratings/*") -> json(rate(call.json().with("recipeId" to parts[3])))
            asks("GET", "groups/self") -> json(recorded.load("group"))
            asks("POST", "recipes/create/url") -> json(JsonPrimitive(importPage(call.json()) ?: refuse(BAD_REQUEST)), CREATED)
            asks("POST", "recipes/create/url/stream") && version == Version.V2 -> refuse(NOT_FOUND)
            asks("POST", "recipes/create/url/stream") -> streamed(importPage(call.json()))
            asks("GET", "recipes") -> recipesPage(call.url)
            asks("POST", "recipes") -> json(JsonPrimitive(addRecipe(call.json().string("name")).let(::recipe).string("slug")), CREATED)
            asks("GET", "recipes/timeline/events") -> json(page(events))
            asks("POST", "recipes/timeline/events") -> json(newEvent(call.json()), CREATED)
            asks("PATCH", "recipes/*/last-made") -> json(markMade(recipeBy(parts[1]), call.json()))
            asks("GET", "recipes/*") -> json(recipeBy(parts[1]).withLineIds())
            asks("PATCH", "recipes/*") -> json(patchRecipe(recipeBy(parts[1]), call.json()))
            asks("PUT", "recipes/*") -> json(putRecipe(recipeBy(parts[1]), call.json()))
            asks("DELETE", "recipes/*") -> deleted { deleteRecipe(recipeBy(parts[1])) }
            asks("PUT", "recipes/*/image") -> json(obj("image" to uploadPhoto(parts[1], request)))
            asks("DELETE", "recipes/*/image") && version == Version.V2 -> refuse(METHOD_NOT_ALLOWED)
            asks("DELETE", "recipes/*/image") -> deleted { save(recipeBy(parts[1]).with("image" to null)) }
            asks("GET", "organizers/*") -> json(organizerPage(parts[1]))
            asks("POST", "organizers/*") -> json(newOrganizer(parts[1], call.json().string("name")), CREATED)
            asks("PUT", "organizers/*/*") -> json(renameOrganizer(parts[1], parts[2], call.json().string("name")))
            asks("DELETE", "organizers/*/*") -> deleted { removeOrganizer(parts[1], parts[2]) }
            asks("GET", "groups/labels") -> json(page(labels))
            asks("POST", "groups/labels") -> json(newLabel(call.json().string("name")))
            asks("PUT", "groups/labels/*") -> json(renameLabel(parts[2], call.json().string("name")))
            asks("DELETE", "groups/labels/*") -> deleted { removeLabel(parts[2]) }
            asks("GET", "households/cookbooks") -> json(page(cookbooks))
            asks("POST", "households/cookbooks") -> json(newCookbook(call.json()), CREATED)
            asks("PUT", "households/cookbooks/*") -> json(changeCookbook(parts[2], *call.json().toList().toTypedArray()))
            asks("DELETE", "households/cookbooks/*") -> deleted { cookbooks.remove(parts[2]) }
            asks("GET", "households/mealplans") -> json(page(plan.filter { it.string("date") in daysAsked(call.url) }))
            asks("POST", "households/mealplans") -> json(newMeal(mealIn(call)), CREATED)
            asks("PUT", "households/mealplans/*") -> json(mealIn(call).also(plan::replace))
            asks("DELETE", "households/mealplans/*") -> deleted { plan.remove(parts[2]) }
            asks("GET", "households/shopping/lists") -> json(page(lists))
            asks("POST", "households/shopping/lists") -> json(newList(call.json().string("name")), CREATED)
            asks("GET", "households/shopping/lists/*") -> json(list(parts[3]))
            asks("PUT", "households/shopping/lists/*") -> json(list(parts[3]).with("name" to call.json()["name"]).also(lists::replace))
            asks("PUT", "households/shopping/lists/*/label-settings") -> json(orderLabels(parts[3], call.body))
            asks("DELETE", "households/shopping/lists/*") -> deleted { lists.remove(parts[3]) }
            asks("POST", "households/shopping/items") -> json(createItem(call.json()), CREATED)
            asks("PUT", "households/shopping/items/*") -> json(updateItem(parts[3], call.json()))
            asks("DELETE", "households/shopping/items/*") -> deleted { removeItem(parts[3]) }
            else -> unknown(call)
        }
    }

    private fun signIn(form: String): MockResponse {
        val fields = form.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        if (fields["username"] != email || fields["password"] != password) refuse(UNAUTHORIZED)
        return json(recorded.load("token").with("access_token" to newToken()))
    }

    private fun newToken(): String = "token-${++serial}".also { tokens += it }

    private fun newApiToken(body: JsonObject): MockResponse {
        val token = newToken()
        apiTokens[serial.toString()] = token
        return json(recorded.load("api-token").with("name" to body.text("name"), "id" to serial, "token" to token), CREATED)
    }

    private fun recipeBy(key: String): JsonObject =
        recipes.firstOrNull { it.id == key || it.string("slug") == key } ?: throw Refusal(NOT_FOUND, recorded.load("not-found"))

    /** A name that is taken gets a number. */
    private fun newRecipe(name: String): JsonObject {
        val names = sequenceOf(name) + generateSequence(1) { it + 1 }.map { "$name ($it)" }
        val free = names.first { candidate -> recipes.none { it.string("slug") == slugOf(candidate) } }
        val now = tick()
        return recorded.load("recipe-new").with(
            "id" to UUID.randomUUID().toString(),
            "name" to free,
            "slug" to slugOf(free),
            "userId" to userId,
            "createdAt" to now,
            "updatedAt" to now,
            "image" to null,
        )
    }

    /** Mealie 2.0 loses a recipe that gets a new name this way: it can't be opened or changed again. */
    private fun patchRecipe(recipe: JsonObject, body: JsonObject): JsonObject {
        if ("name" in body) problems += "A new name was sent with PATCH: ${body["name"]}"
        return save(written(recipe, body))
    }

    private fun putRecipe(recipe: JsonObject, body: JsonObject): JsonObject {
        val slug = slugOf(body.string("name"))
        if (recipes.any { it.id != recipe.id && it.string("slug") == slug }) refuse(BAD_REQUEST)
        return save(written(recipe, body).with("slug" to slug))
    }

    /** Mealie loses fields its version does not know and foods it no longer has, and gives every step a new id. */
    private fun written(recipe: JsonObject, body: JsonObject): JsonObject {
        checkIds(body)
        val known = recorded.load("recipe")

        fun lines(field: String) =
            (body[field] ?: recipe[field]).objects().map { line ->
                JsonObject(known[field].objects().first().mapValues { (name, _) -> line[name] ?: JsonNull })
            }
        return JsonObject(recipe + body.filterKeys { it in recipe && it !in setOf("id", "slug") }).with(
            "recipeIngredient" to JsonArray(lines("recipeIngredient").map { it.withoutGoneFood() }),
            "recipeInstructions" to JsonArray(lines("recipeInstructions").map { it.with("id" to UUID.randomUUID().toString()) }),
        )
    }

    /** Mealie takes units and foods only by its own ids, and references to ingredients only if they are random ids. */
    private fun checkIds(body: JsonObject) {
        val lines = body["recipeIngredient"].objects()
        val named = lines.flatMap { listOfNotNull(it["unit"] as? JsonObject, it["food"] as? JsonObject) }
        if (named.any { it.text("id") == null }) refuse(SERVER_ERROR)
        val references = lines + body["recipeInstructions"].objects().flatMap { it["ingredientReferences"].objects() }
        if (references.mapNotNull { it.text("referenceId") }.any { UUID.fromString(it).version() != RANDOM }) refuse(UNPROCESSABLE)
    }

    private fun save(recipe: JsonObject, photo: ByteArray? = null): JsonObject {
        val saved =
            recipe.with(
                "updatedAt" to tick(),
                "image" to if (photo == null) recipe["image"] else "photo-${++serial}",
                "recipeIngredient" to JsonArray(recipe["recipeIngredient"].objects().map { it.withAmount() }),
            )
        photo?.let { photos[recipe.id] = it }
        recipes.replace(saved)
        return saved
    }

    /** A line that was sent without an id gets a new one each time. */
    private fun JsonObject.withLineIds(): JsonObject {
        val lines = this["recipeIngredient"].objects().map { JsonObject(obj("referenceId" to "${UUID.randomUUID()}") + it) }
        return with("recipeIngredient" to JsonArray(lines))
    }

    /** Mealie 2.0 gives a line without an amount a 1, and shows no amounts unless told to. */
    private fun JsonObject.withAmount(): JsonObject =
        if (version == Version.V2) with("quantity" to (this["quantity"] ?: 1.0), "disableAmount" to true) else this

    /** The average of all stars is part of the recipe, which gets a new version when they change. */
    private fun rate(rating: JsonObject): JsonObject {
        val id = rating.string("recipeId")
        ratings[id] = rating
        val stars = rating.text("rating")?.toDouble()?.takeIf { it > 0 }
        recipe(id).takeIf { it.text("rating")?.toDouble() != stars }?.let { save(it.with("rating" to stars)) }
        return rating
    }

    /** Mealie 2.0 notes it in the recipe, which gets a new version. Later ones keep it apart for each household. */
    private fun markMade(recipe: JsonObject, body: JsonObject): JsonObject =
        if (version == Version.V2) patchRecipe(recipe, obj("lastMade" to body["timestamp"])) else recipe

    /** Mealie 2.0 can't delete a recipe that is someone's favorite. */
    private fun deleteRecipe(recipe: JsonObject) {
        val isFavorite = recipe.id in favoritesOfOthers || ratings[recipe.id]?.text("isFavorite") == "true"
        if (version == Version.V2 && isFavorite) throw Refusal(SERVER_ERROR, obj("detail" to obj("exception" to "StaleDataError")))
        removeRecipe(recipe.id)
    }

    /** Mealie finds the recipe of a photo only by its name in the address, not by its id. */
    private fun uploadPhoto(slug: String, request: RecordedRequest): String {
        val recipe = recipes.firstOrNull { it.string("slug") == slug } ?: refuse(NOT_FOUND)
        return save(recipe, formPart(request, "image")).string("image")
    }

    private fun formPart(request: RecordedRequest, name: String): ByteArray {
        val form = Buffer().write(request.body!!)
        val boundary = "\r\n--${request.headers["Content-Type"]!!.substringAfter("boundary=")}"
        form.skip(form.indexOf("name=\"$name\"".encodeUtf8()))
        form.skip(form.indexOf("\r\n\r\n".encodeUtf8()) + 4)
        return form.readByteArray(form.indexOf(boundary.encodeUtf8()))
    }

    private fun organizerPage(kind: String): JsonObject {
        val items = organizers.getValue(kind)
        // Mealie 2 omits groupId from lists but includes it on individual categories and tags.
        return page(if (version == Version.V2) items.map { JsonObject(it - "groupId") } else items)
    }

    private fun recipesPage(url: HttpUrl): MockResponse {
        val field = if (url.queryParameter("orderBy") == "updated_at") "updatedAt" else "createdAt"
        val held = url.queryParameter("cookbook")?.let(cookbookRecipes::getValue)
        val listed = recipes.filter { it.id !in unlisted && (held == null || it.id in held) }
        val sorted = listed.sortedByDescending { it.string(field) }.map(::summary)
        return json(page(sorted, url.queryParameter("page")!!.toInt(), url.queryParameter("perPage")!!.toInt()))
    }

    /** Mealie's list leaves out ingredients and steps, and writes the time differently. */
    private fun summary(recipe: JsonObject): JsonObject {
        val known = recorded.load("recipes")["items"].objects().first()
        return JsonObject(known.keys.associateWith { recipe[it] ?: JsonNull })
            .with("updatedAt" to recipe.string("updatedAt").replace("Z", "+00:00"))
    }

    private fun importPage(body: JsonObject): String? {
        val found = pages[body.string("url")] ?: return null
        val new = newRecipe(found.string("name"))
        recipes += JsonObject(new + found + ("name" to new.getValue("name")))
        return new.string("slug")
    }

    private fun streamed(slug: String?): MockResponse {
        val (result, data) = if (slug == null) "error" to obj("message" to "BAD_RECIPE_DATA") else "done" to obj("slug" to slug)
        val progress = obj("message" to "Fetching webpage...")
        return answer("text/event-stream", "event: progress\ndata: $progress\n\nevent: $result\ndata: $data\n\n".encodeUtf8())
    }

    private fun newOrganizer(kind: String, name: String, id: String = UUID.randomUUID().toString()): JsonObject {
        checkName(kind, name, id)
        val sample = mapOf("categories" to "category", "tags" to "tag").getValue(kind)
        val new = recorded.load(sample).with("id" to id, "name" to name, "slug" to slugOf(name))
        return new.also { organizers.getValue(kind) += it }
    }

    /**
     * Two names that read the same in an address can't both exist. For a tag Mealie then answers as if it were broken, in
     * later versions only where it gets a new name.
     */
    private fun checkName(kind: String, name: String, id: String) {
        val (own, others) = organizers.getValue(kind).partition { it.id == id }
        if (others.none { it.string("slug") == slugOf(name) }) return
        refuse(if (kind == "tags" && (version == Version.V2 || own.isNotEmpty())) SERVER_ERROR else nameTaken)
    }

    /** A new label goes to the end of every list's order. */
    private fun newLabel(name: String, id: String = UUID.randomUUID().toString()): JsonObject {
        val label = recorded.load("label").with("id" to id, "name" to name)
        labels += label
        lists.replaceAll { list ->
            val settings = list["labelSettings"].objects()
            list.with("labelSettings" to JsonArray(settings + setting(label, settings.size)))
        }
        return label
    }

    private fun removeLabel(id: String) {
        labels.remove(id)
        val without = obj("labelId" to null)
        lists.replaceAll { list ->
            val settings = list["labelSettings"].objects().filter { it.text("labelId") != id }
            val items = list["listItems"].objects().map { if (it.text("labelId") == id) it.changed(without) else it }
            list.with("labelSettings" to JsonArray(settings), "listItems" to JsonArray(items))
        }
    }

    private fun setting(label: JsonObject, position: Int) =
        obj("id" to UUID.randomUUID().toString(), "labelId" to label.id, "position" to position, "label" to label)

    private fun newEvent(body: JsonObject): JsonObject =
        JsonObject(recorded.load("timeline-event") + body).with("id" to UUID.randomUUID().toString()).also { events += it }

    /** Mealie has snacks, drinks and desserts only since 3.7. */
    private fun mealIn(call: Request): JsonObject {
        val meal = call.json()
        if (version == Version.V2 && meal.text("entryType") in setOf("snack", "drink", "dessert")) refuse(UNPROCESSABLE)
        return meal
    }

    private fun newMeal(body: JsonObject, id: Int = ++serial): JsonObject {
        val recipe = body.text("recipeId")?.let { summary(recipe(it)) }
        return JsonObject(recorded.load("mealplan") + body).with("id" to id, "recipe" to recipe).also { plan += it }
    }

    private fun daysAsked(url: HttpUrl) = url.queryParameter("start_date")!!..url.queryParameter("end_date")!!

    private fun newCookbook(body: JsonObject, id: String = UUID.randomUUID().toString()): JsonObject =
        filtered(JsonObject(recorded.load("cookbook") + body).with("id" to id)).also { cookbooks += it }

    private fun filtered(book: JsonObject): JsonObject {
        val (field, operator, value) = checkNotNull(Filter.matchEntire(book.string("queryFilterString"))).destructured
        val part = obj("attributeName" to field, "relationalOperator" to operator, "value" to Json.parseToJsonElement(value))
        return book.with("slug" to slugOf(book.string("name")), "queryFilter" to obj("parts" to JsonArray(listOf(part))))
    }

    private fun list(id: String): JsonObject = lists.firstOrNull { it.id == id } ?: throw Refusal(NOT_FOUND, recorded.load("not-found"))

    private fun newList(name: String, id: String = UUID.randomUUID().toString()): JsonObject {
        val settings = JsonArray(labels.mapIndexed { position, label -> setting(label, position) })
        val fields = arrayOf("id" to id, "name" to name, "listItems" to JsonArray(emptyList()), "labelSettings" to settings)
        return recorded.load("shopping-list-new").with(*fields).also { lists += it }
    }

    private fun orderLabels(id: String, body: String): JsonObject {
        val list = list(id)
        val positions = Json.parseToJsonElement(body).objects().associate { it.text("labelId") to it["position"] }
        val placed = list["labelSettings"].objects().map { it.with("position" to positions.getValue(it.text("labelId"))) }
        val sorted = placed.sortedBy { it.text("position")?.toInt() }
        return list.with("labelSettings" to JsonArray(sorted)).also { lists.replace(it) }
    }

    /** An open item with the same words is not made twice. At an id that any list has, Mealie answers as if it were broken. */
    private fun createItem(body: JsonObject): JsonObject {
        if (lists.flatMap { it["listItems"].objects() }.any { it.id == body.id }) refuse(SERVER_ERROR)
        val list = list(body.string("shoppingListId"))
        val items = list["listItems"].objects()
        val open = items.filter { it.text("checked") == "false" && body.text("checked") != "true" }
        val same = open.firstOrNull { it.text("note") == body.text("note") }
        if (same != null) return obj("createdItems" to JsonArray(emptyList()), "updatedItems" to JsonArray(listOf(same)))
        val sample = recorded.load("shopping-list")["listItems"].objects().first()
        val id = UUID.randomUUID().toString()
        val new = obj("id" to id, "checked" to false, "position" to items.size, "quantity" to 0, "labelId" to null)
        val item = JsonObject(sample + new).changed(body)
        lists.replace(list.with("listItems" to JsonArray(items + item)))
        return obj("createdItems" to JsonArray(listOf(item)), "updatedItems" to JsonArray(emptyList()))
    }

    private fun updateItem(id: String, body: JsonObject): JsonObject {
        val list = lists.firstOrNull { list -> list["listItems"].objects().any { it.id == id } } ?: refuse(NOT_FOUND)
        val items = list["listItems"].objects().map { if (it.id == id) it.changed(body) else it }
        lists.replace(list.with("listItems" to JsonArray(items)))
        return obj("createdItems" to JsonArray(emptyList()), "updatedItems" to JsonArray(items.filter { it.id == id }))
    }

    private fun removeItem(id: String) =
        lists.replaceAll { list -> list.with("listItems" to JsonArray(list["listItems"].objects().filter { it.id != id })) }

    private fun JsonObject.changed(body: JsonObject): JsonObject {
        val item = JsonObject(this + body.filterKeys { it in this })
        return item.with("label" to labels.firstOrNull { it.id == item.text("labelId") }, "updatedAt" to tick())
    }

    private fun page(items: List<JsonObject>, number: Int = 1, perPage: Int = -1): JsonObject {
        val chunks = if (perPage < 0) listOf(items) else items.chunked(perPage)
        return obj("total_pages" to chunks.size, "items" to JsonArray(chunks.getOrElse(number - 1) { emptyList() }))
    }

    private fun tick(): String {
        clock = clock.plusSeconds(1)
        return clock.toString().replace("Z", ".000000Z")
    }

    private fun unknown(call: Request): Nothing {
        problems += "Mealie was asked for $call"
        refuse(NOT_FOUND)
    }

    private fun refuse(code: Int): Nothing = throw Refusal(code, obj("detail" to "HTTP $code"))

    private class Refusal(val code: Int, val body: JsonObject) : RuntimeException()

    private fun dropped() = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()

    private fun deleted(change: () -> Unit): MockResponse {
        change()
        return json(obj("message" to "", "error" to false))
    }

    private fun json(body: JsonElement, code: Int = 200) = answer("application/json", body.toString().encodeUtf8(), code)

    private fun photo(bytes: ByteArray) = answer("image/webp", bytes.toByteString())

    private fun answer(type: String, body: ByteString, code: Int = 200): MockResponse =
        MockResponse
            .Builder()
            .code(code)
            .addHeader("Content-Type", type)
            .body(Buffer().write(body))
            .build()

    private fun Request.json(): JsonObject = body.json()

    companion object {
        private const val CREATED = 201
        private const val BAD_REQUEST = 400
        private const val UNAUTHORIZED = 401
        private const val FORBIDDEN = 403
        private const val NOT_FOUND = 404
        private const val METHOD_NOT_ALLOWED = 405
        private const val CONFLICT = 409
        private const val UNPROCESSABLE = 422
        private const val SERVER_ERROR = 500
        private const val RANDOM = 4
        private val Filter = Regex("""(\S+) (\S+) (.+)""")

        /** "Mother’s Day" is "mothers-day" to Mealie, and "1,5 Liter" is "15-liter". */
        private fun slugOf(name: String): String =
            Normalizer
                .normalize(name.lowercase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFKD)
                .replace(Regex("""\p{Mn}+|’|(?<=\d),(?=\d)"""), "")
                .replace(Regex("""[^a-z0-9]+"""), "-")
                .trim('-')
    }
}

private class Recorded(private val folder: String) {
    private val answers = mutableMapOf<String, JsonObject>()

    fun load(name: String): JsonObject =
        answers.getOrPut(name) {
            FakeMealie::class.java
                .getResource("/mealie/$folder/$name.json")!!
                .readText()
                .json()
        }
}

private fun JsonObject.string(field: String): String = checkNotNull(text(field)) { "$field is missing in $this" }

private fun JsonObject.with(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(this + obj(*fields))

private fun obj(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(fields.associate { (name, value) -> name to jsonOf(value) })

private fun jsonOf(value: Any?): JsonElement =
    when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        else -> error("Cannot write $value")
    }

private fun MutableList<JsonObject>.replace(changed: JsonObject) = replaceAll { if (it.id == changed.id) changed else it }

private fun MutableList<JsonObject>.remove(id: String) = removeAll { it.id == id }
