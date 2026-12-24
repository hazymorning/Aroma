package app.aroma.data.sync.mealie

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed
import app.aroma.data.JpegMediaType
import app.aroma.data.JsonMediaType
import app.aroma.data.ai.AiRecipe
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import app.aroma.data.ai.ServerReading
import app.aroma.data.attempt
import app.aroma.data.importer.readPictures
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.ClaimKind
import app.aroma.data.local.MealieClaim
import app.aroma.data.local.nameKey
import app.aroma.data.onError
import app.aroma.data.sync.ImportStep
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.HttpException
import retrofit2.await
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.time.Clock
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Lets Mealie read links, and its AI texts and photos. Mealie makes a recipe of each, also if the phone stops waiting.
 * A [MealieClaim] tells which one it is, so that it becomes the import's recipe or, after a stop, is deleted in Mealie. If
 * Mealie takes too long, its recipe comes with the sync like any other.
 */
class MealieImports(
    private val connection: MealieConnection,
    private val sync: MealieSync,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val scope: CoroutineScope,
    private val clock: Clock,
    /** How long an import whose answer got lost looks for its recipe. */
    private val patience: Duration = 5.minutes,
    /** How long the recipe of a stopped import is looked for to delete it. */
    private val lookout: Duration = 10.minutes,
    private val checkEvery: Duration = 5.seconds,
) : ServerImports {
    private val readLinks = booleanPreferencesKey("mealie_read_links")
    private val links = database.mealie()
    private val cleaning = Mutex()

    override val reading: Flow<ServerReading> =
        combine(connection.session, dataStore.data) { session, prefs ->
            if (session == null) {
                ServerReading()
            } else {
                ServerReading(session.serverUrl, links = prefs[readLinks] != false, ai = session.ai, aiPhotos = session.aiPhotos)
            }
        }

    override suspend fun check(): ServerReading {
        if (connection.session.value != null) connection.refresh()
        return reading.first()
    }

    override suspend fun setReadLinks(read: Boolean) {
        dataStore.edit { it[readLinks] = read }
    }

    /** Cleans up after drafts that were under way when Android ended the app. Imports go on by themselves. */
    suspend fun start() {
        links.claims().filter { it.kind == ClaimKind.Draft }.forEach { giveUp(it.id) }
        cleanUp()
    }

    override suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe {
        onStep(ImportStep.ToServer)
        val photos = source.photos.readPictures()
        val asked = links.claim(id)
        val claim = asked?.hold(ClaimKind.Import, HeldFor) ?: claim(id, ClaimKind.Import, source.url)
        return cleaningUp(claim) {
            val made = if (asked == null) ask(claim) { create(source, photos, onStep) } else lookFor(claim)
            onStep(ImportStep.Saving)
            take(claim, made)
        }
    }

    override suspend fun ai(): RecipeAi? = if (connection.session.value?.ai == true) RecipeAi(::draft) else null

    /** Mealie's AI can only make recipes, so the phone reads the one it made and deletes it. Null if it found none. */
    private suspend fun draft(request: AiRequest): Recipe? {
        // A recipe that is translated gets another name.
        val name = request.recipe?.name?.takeIf { request.language == null }
        val claim = claim(UUID.randomUUID().toString(), ClaimKind.Draft, source = null, name)
        val form = aiForm(request.recipe?.let(AiRecipe::write) ?: request.text, url = null, request.language, request.photos)
        return try {
            cleaningUp(claim) { read(claim, ask(claim) { streamed { importRecipeWithAi(form) } }) }
        } catch (none: ImportFailed) {
            if (none.reason == ImportFailed.Reason.NoRecipe) null else throw none
        }
    }

    /** Noted before Mealie is asked, so that its recipe is found even if the answer gets lost or Android ends the app. */
    private suspend fun claim(id: String, kind: ClaimKind, source: String?, name: String? = null): MealieClaim {
        val newest = mealieCall { connection.api().newest(1) }.firstOrNull()?.createdAt
        val now = clock.millis()
        return MealieClaim(id, kind, newest, source.trimmedOrNull(), name, askedAt = now, heldUntil = now).hold(kind, HeldFor)
    }

    private suspend fun MealieClaim.hold(kind: ClaimKind, time: Duration): MealieClaim =
        copy(kind = kind, heldUntil = clock.millis() + time.inWholeMilliseconds).also { links.upsertClaim(it) }

    private suspend fun <T> cleaningUp(claim: MealieClaim, block: suspend () -> T): T =
        try {
            block()
        } finally {
            withContext(NonCancellable) { giveUp(claim.id) }
        }

    /** What still has a claim has failed or was stopped. A recipe that can't be told from the user's own is left to the sync. */
    private suspend fun giveUp(id: String) {
        val claim = links.claim(id) ?: return
        if (!claim.known) return links.deleteClaim(id)
        claim.hold(ClaimKind.Stopped, lookout)
        cleanUp()
    }

    /** Deletes the recipes of stopped imports in Mealie as soon as they are there. */
    private fun cleanUp() {
        scope.launch {
            cleaning.withLock {
                attempt {
                    while (true) {
                        links.forgetOldClaims(clock.millis())
                        if (links.claims().none { it.kind == ClaimKind.Stopped }) break
                        attempt { sync.exclusive { it.deleteStopped() } }
                        delay(checkEvery)
                    }
                }
            }
        }
    }

    private suspend fun ask(claim: MealieClaim, request: suspend () -> String): String =
        try {
            mealieCall { request() }
        } catch (error: AromaError) {
            if (error.mayStillFinish) return lookFor(claim)
            links.deleteClaim(claim.id)
            throw error.forImport()
        }

    /** Before 3.13 Mealie can't tell how far it is with a link. */
    private suspend fun create(source: ServerSource, photos: List<ByteArray>, onStep: (ImportStep) -> Unit): String {
        if (source.ai) return streamed(onStep) { importRecipeWithAi(aiForm(source.text, source.url, source.translateTo, photos)) }
        val link =
            buildJsonObject {
                put("url", source.url.orEmpty().trim())
                put("includeTags", true)
            }
        val body = "$link".toRequestBody(JsonMediaType)
        return try {
            streamed(onStep) { importRecipeStream(body) }
        } catch (error: HttpException) {
            if (error.code() != NOT_FOUND && error.code() != METHOD_NOT_ALLOWED) throw error
            onStep(ImportStep.LoadingPage)
            connection.api().importRecipe(body)
        }
    }

    private suspend fun streamed(onStep: (ImportStep) -> Unit = {}, request: MealieApi.() -> Call<ResponseBody>): String {
        val call = connection.api().request()
        return slugFrom(call.await(), call::cancel, onStep)
    }

    /** Waits for a recipe whose answer got lost, as Mealie goes on with it all the same. Signed out, the phone can't get it. */
    private suspend fun lookFor(claim: MealieClaim): String {
        // The phone would delete the draft, and without a name it may take one of the user's own recipes for it.
        if (claim.kind == ClaimKind.Draft && !claim.known) throw ImportFailed(ImportFailed.Reason.NoAnswer)
        while (true) {
            val asked = attempt { sync.exclusive { it.asked() } }.onError { if (it is AromaError.Unauthorized) throw it }.getOrNull()
            asked?.entries?.firstOrNull { it.value.id == claim.id }?.let { return it.key }
            if (clock.millis() > claim.askedAt + patience.inWholeMilliseconds) {
                if (claim.kind == ClaimKind.Import) links.deleteClaim(claim.id)
                throw ImportFailed(ImportFailed.Reason.NoAnswer)
            }
            delay(checkEvery)
        }
    }

    /** The sync may have taken the recipe before, if its page goes by another address than the one that was asked for. */
    private suspend fun take(claim: MealieClaim, slug: String): Recipe =
        sync.exclusive { round ->
            val server = round.api.recipeJson(slug)
            val taken = links.recipeLinkOf(server.id)?.localId
            if (taken == null) RecipeSync(round, OrganizerLinks.read(database)).addFromMealie(claim.id, server)
            links.deleteClaim(claim.id)
            round.recipes.get(taken ?: claim.id) ?: throw AromaError.NotFound()
        }

    /** If the sync has taken the draft before, it stays in Mealie, or it would go from the phone's recipes too. */
    private suspend fun read(claim: MealieClaim, slug: String): Recipe =
        sync.exclusive { round ->
            val server = round.api.recipeJson(slug)
            if (links.recipeLinkOf(server.id) == null) orMissing { round.api.deleteRecipe(slug) }
            links.deleteClaim(claim.id)
            MealieJson.decodeFromJsonElement(RecipeDto.serializer(), server).toRecipe("") { Organizer.new(it.name) }
        }

    private companion object {
        /** Android may go on with an import only much later. Until then the sync leaves its recipe alone. */
        val HeldFor = 1.days
    }
}

private suspend fun MealieApi.newest(count: Int): List<RecipeDto> = recipes(page = 1, perPage = count, orderBy = "created_at").items

/** Which of the recipes Mealie made last the phone has asked for, by their id. */
private suspend fun SyncRound.asked(): Map<String, MealieClaim> {
    val newest = api.newest(NEWEST)
    val linked = links.recipeLinks().map { it.mealieId }
    return claimed(links.claims(), newest.filter { it.id !in linked }, session.userId)
}

private suspend fun SyncRound.deleteStopped() {
    for ((recipe, claim) in asked().filterValues { it.kind == ClaimKind.Stopped }) {
        orMissing { api.deleteRecipe(recipe) }
        links.deleteClaim(claim.id)
    }
}

/**
 * Which of the [recipes] are those the phone asked for, by their id. The first request gets the first recipe this user
 * got since then from the same source or, for a draft, with the same name. As the recipes of stopped requests are deleted,
 * those come last, and one that someone has worked on in Mealie is none of them.
 */
internal fun claimed(claims: List<MealieClaim>, recipes: Collection<RecipeDto>, userId: String): Map<String, MealieClaim> {
    val made = recipes.mapNotNull { recipe -> instantOf(recipe.createdAt)?.let { recipe to it } }.sortedBy { it.second }
    val taken = linkedMapOf<String, MealieClaim>()
    for (claim in claims.sortedWith(compareBy({ it.kind == ClaimKind.Stopped }, { it.askedAt }))) {
        val newest = instantOf(claim.newest)
        val source = claim.source?.let(::sourceKey)
        made
            .firstOrNull { (recipe, at) ->
                recipe.id !in taken &&
                    (newest == null || at.isAfter(newest)) &&
                    recipe.userId == userId &&
                    (claim.kind != ClaimKind.Stopped || instantOf(recipe.updatedAt)?.isAfter(at.plusSeconds(MAKING_SECONDS)) != true) &&
                    recipe.orgURL?.let(::sourceKey) == source &&
                    (claim.name == null || nameKey(claim.name) in listOf(recipe.name, recipe.name.replace(Numbered, "")).map(::nameKey))
            }?.let { (recipe, _) -> taken[recipe.id] = claim }
    }
    return taken
}

/** Mealie takes a text with "<" and ">" for a web page and would ask its AI twice, so these are exchanged. */
private fun aiForm(text: String, url: String?, translateTo: String?, photos: List<ByteArray>): RequestBody {
    val form = MultipartBody.Builder().setType(MultipartBody.FORM)
    val content = text.trim().let { if ('<' in it && '>' in it) it.replace('<', '‹').replace('>', '›') else it }
    if (content.isNotEmpty()) form.addFormDataPart("content", content)
    url.trimmedOrNull()?.let { form.addFormDataPart("url", it) }
    translateTo?.let { form.addFormDataPart("translateLanguage", it) }
    photos.forEachIndexed { index, photo -> form.addFormDataPart("images", "photo-${index + 1}.jpg", photo.toRequestBody(JpegMediaType)) }
    return form.build()
}

/** Whether Mealie may have got the request and goes on with it. A server in between often gives up sooner. */
private val AromaError.mayStillFinish: Boolean
    get() =
        when (this) {
            is AromaError.Offline -> cause !is ConnectException && cause !is NoRouteToHostException
            is AromaError.Server -> code in GaveUpWaiting
            else -> false
        }

private val GaveUpWaiting = setOf(502, 503, 504, 520, 522, 524)

/** Mealie refuses a page without a recipe. Mealie 2 fails at one it can't load. */
private fun AromaError.forImport(): AromaError =
    when (this) {
        is AromaError.NotFound -> ImportFailed()
        is AromaError.Server if code < SERVER_ERROR -> ImportFailed()
        is AromaError.Server if code == SERVER_ERROR -> ImportFailed(ImportFailed.Reason.PageUnreachable)
        else -> this
    }

/** The number Mealie puts after a name that is taken. */
private val Numbered = Regex("""\s+\(\d+\)$""")

private const val NEWEST = 50

/** Mealie's AI stores the photo of a recipe only after it has made it. */
private const val MAKING_SECONDS = 60L
