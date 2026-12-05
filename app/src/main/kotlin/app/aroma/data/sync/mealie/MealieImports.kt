package app.aroma.data.sync.mealie

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.ai.AiRecipe
import app.aroma.data.ai.AiRequest
import app.aroma.data.ai.RecipeAi
import app.aroma.data.importer.ImportStep
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.nameKey
import app.aroma.data.mayStillFinish
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerReading
import app.aroma.data.sync.ServerSource
import app.aroma.data.toAromaError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.HttpException
import retrofit2.await
import java.time.Clock
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Recipes Mealie reads for the phone: links the phone finds no recipe in, with Mealie's own importer,
 * and words, links and photos with the AI the admin set up in Mealie, 3.23 and newer. What Mealie
 * reads for an import is the phone's recipe at once, linked, as Mealie made it; a draft of its AI,
 * which goes over a recipe the phone has, is read for its content and goes again.
 *
 * Mealie keeps every recipe it makes, also once the phone stopped waiting for it. So before the phone
 * asks, it notes what it asks for as a [MealieClaim], by which it knows the recipe Mealie makes for it:
 * an import takes it also when Mealie's answer never came, or Android ended the app meanwhile, and
 * what a stopped import or a draft leaves behind goes from Mealie again once it comes. Meanwhile the
 * sync leaves such recipes alone, so none comes to the phone twice.
 */
class MealieImports(
    private val connection: MealieConnection,
    private val sync: MealieSync,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val words: () -> SyncWords,
    /** The app's own scope, where what stopped imports leave behind is looked out for. */
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
    /** How long an import waits for its recipe when Mealie's answer did not come. */
    private val patience: Duration = 5.minutes,
    /** How long what a stopped import or a draft leaves behind is looked out for. */
    private val lookout: Duration = 10.minutes,
    private val checkEvery: Duration = 5.seconds,
) : ServerImports {
    private val readLinks = booleanPreferencesKey("mealie_read_links")
    private val links = database.mealie()
    private var watching: Job? = null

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

    /** Looks out for what imports and drafts left behind in Mealie when Android ended the app, once Mealie is connected. */
    fun start(): Job =
        scope.launch {
            connection.session.first { it != null }
            watch()
        }

    override suspend fun import(id: String, source: ServerSource, onStep: (ImportStep) -> Unit): Recipe {
        onStep(ImportStep.ToServer)
        val asked = links.claim(id)
        val claim = asked ?: claim(id, ClaimKind.Import, source.url)
        return keeping(claim) {
            val made = (if (asked == null) answered(claim) { create(source, onStep) } else null) ?: awaitMade(claim)
            onStep(ImportStep.Saving)
            take(claim, made)
        }
    }

    override suspend fun ai(): RecipeAi? = if (connection.session.value?.ai == true) RecipeAi { request -> draft(request) } else null

    /**
     * Has Mealie's AI read [request], a recipe to go over or words and photos, and reads the draft it
     * makes for its content, as Mealie's AI makes nothing but new recipes; the draft goes again. Null
     * where the AI found no recipe.
     */
    private suspend fun draft(request: AiRequest): Recipe? {
        // The draft of a recipe gone over, not translated, has the recipe's name, by which it is told apart.
        val name = request.recipe?.name?.takeIf { request.language == null }
        val claim = claim(UUID.randomUUID().toString(), ClaimKind.Draft, source = null, name = name)
        val content = request.recipe?.let { AiRecipe.Writer.encodeToString(AiRecipe.serializer(), AiRecipe.of(it, Locale.ROOT)) }
        val parts = aiParts(content ?: request.text, url = null, request.language, request.photos)
        return try {
            keeping(claim) {
                val made = answered(claim) { creating(parts, onProgress = {}) } ?: awaitMade(claim)
                sync.exclusive {
                    val api = connection.api()
                    val server = api.recipeJson(made)
                    // One the phone has is no draft, whatever was asked.
                    if (links.recipeLinkOf(server.text("id").orEmpty()) != null) throw AromaError.ImportFailed(Reason.NoAnswer)
                    orMissing { api.deleteRecipe(made) }
                    links.deleteClaim(claim.id)
                    MealieJson
                        .decodeFromJsonElement(RecipeDto.serializer(), server)
                        .toRecipe("", { _, organizer -> Organizer.new(organizer.name) }, null, Instant.EPOCH, Instant.EPOCH)
                }
            }
        } catch (none: AromaError.ImportFailed) {
            if (none.reason == Reason.NoRecipe) null else throw none
        }
    }

    /** Notes what the phone asks Mealie to make, before it asks: [source] is the link it asks about, [name] the name its recipe is to have. */
    private suspend fun claim(id: String, kind: ClaimKind, source: String?, name: String? = null): MealieClaim {
        val newest = mealieCall { newest(1) }.firstOrNull()
        val now = clock.millis()
        // An import may run again a good while later, after Android ended the app; a draft is waited for, then looked out for.
        val held = if (kind == ClaimKind.Import) IMPORT_HOLD else patience + lookout
        return MealieClaim(id, kind, newest?.createdAt, source?.trim()?.ifEmpty { null }, name, now, now + held.inWholeMilliseconds)
            .also { links.upsertClaim(it) }
    }

    /** Runs [block] for [claim]; where it fails, or is stopped, whatever Mealie makes of it after all goes again once it comes. */
    private suspend fun <T> keeping(claim: MealieClaim, block: suspend () -> T): T =
        try {
            block()
        } catch (error: Throwable) {
            withContext(NonCancellable) { stopped(claim.id) }
            throw error
        }

    /**
     * The claim [id] got no recipe; where it still waits for one, what comes is looked out for, to go
     * again. One that cannot be told apart from a recipe the user made meanwhile is let go: what comes
     * of it comes to the phone as any recipe of Mealie's.
     */
    private suspend fun stopped(id: String) {
        val claim = links.claim(id) ?: return
        if (!claim.known) return links.deleteClaim(id)
        val kind = if (claim.kind == ClaimKind.Import) ClaimKind.Stopped else claim.kind
        links.upsertClaim(claim.copy(kind = kind, heldUntil = clock.millis() + lookout.inWholeMilliseconds))
        watch()
    }

    /**
     * Mealie's answer to [request], which makes a recipe: the new recipe's slug, or null where the
     * answer did not come, though Mealie may have the request and make the recipe all the same. Where
     * Mealie answers that it makes none, none comes, and [claim] goes.
     */
    private suspend fun answered(claim: MealieClaim, request: suspend () -> String): String? =
        try {
            request()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val failure = failureOf(error)
            if (failure.mayStillFinish()) return null
            links.deleteClaim(claim.id)
            throw failure
        }

    /** Has Mealie make the recipe of [source]: with its AI, or from the link with its own importer. */
    private suspend fun create(source: ServerSource, onStep: (ImportStep) -> Unit): String {
        val onProgress: (String) -> Unit = { message -> MealieWords.step(message)?.let { onStep(it.importStep()) } }
        if (!source.ai) {
            val dto = ImportRecipeDto(source.url.orEmpty().trim(), includeTags = true)
            val body = Once(MealieJson.encodeToString(ImportRecipeDto.serializer(), dto).toRequestBody(JSON))
            return creating(onProgress, guess = { onStep(ImportStep.LoadingPage) }, { importRecipeStream(body) }, { importRecipe(body) })
        }
        val photos = withContext(Dispatchers.IO) { source.photos.map { it.readBytes() } }
        val guess = if (photos.isNotEmpty()) ImportStep.ReadingPhotos else ImportStep.ReadingRecipe
        return creating(aiParts(source.text, source.url, source.translateTo, photos), onProgress) { onStep(guess) }
    }

    private suspend fun creating(parts: List<MultipartBody.Part>, onProgress: (String) -> Unit, guess: () -> Unit = {}): String {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
        parts.forEach(form::addPart)
        val body = Once(form.build())
        return creating(onProgress, guess, { importRecipeWithAiStream(body) }, { importRecipeWithAi(body) })
    }

    /**
     * Makes a recipe with the streaming endpoint, which tells each step; a Mealie without one answers
     * once it is done, so the step under way is [guess]ed.
     */
    private suspend fun creating(
        onProgress: (String) -> Unit,
        guess: () -> Unit,
        stream: MealieApi.() -> Call<ResponseBody>,
        plain: suspend MealieApi.() -> String,
    ): String {
        val api = connection.api()
        return try {
            val call = api.stream()
            ImportStream.slugFrom(call.await(), onProgress, call::cancel)
        } catch (missing: HttpException) {
            if (missing.code() != NOT_FOUND && missing.code() != METHOD_NOT_ALLOWED) throw missing
            guess()
            api.plain()
        }
    }

    /**
     * The slug of the recipe Mealie made for [claim] after all, once it shows: Mealie finishes what the
     * phone stopped waiting for. Asked again after Android ended the app, it is looked for at least once.
     */
    private suspend fun awaitMade(claim: MealieClaim): String {
        // A draft that cannot be told apart from a recipe the user made is not looked for: it would go from Mealie.
        if (claim.kind == ClaimKind.Draft && !claim.known) throw AromaError.ImportFailed(Reason.NoAnswer)
        val left = (claim.askedAt + patience.inWholeMilliseconds - clock.millis()).coerceAtLeast(0)
        val until = TimeSource.Monotonic.markNow() + left.milliseconds
        while (true) {
            val made =
                try {
                    made(claim)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Out of reach for a moment, as after the connection dropped: looked for again.
                    null
                }
            made?.let { return it }
            if (until.hasPassedNow()) throw AromaError.ImportFailed(Reason.NoAnswer)
            delay(checkEvery)
        }
    }

    /**
     * The id of the recipe Mealie made for [claim], where it is among the newest; looked for while no
     * run of the sync makes one, which would be told apart from it only once linked.
     */
    private suspend fun made(claim: MealieClaim): String? =
        sync.exclusive {
            val session = connection.session.value ?: throw AromaError.Unauthorized()
            val now = clock.millis()
            val claims = links.claims().filter { it.heldUntil > now || it.id == claim.id }
            claimed(claims, unlinked(newest(NEWEST)), session.userId).entries.firstOrNull { it.value.id == claim.id }?.key
        }

    /**
     * Takes Mealie's recipe [made] for [claim] onto the phone as the import's recipe, linked; where the
     * sync took it already, as after the claim ran out, the import's recipe is that one.
     */
    private suspend fun take(claim: MealieClaim, made: String): Recipe =
        sync.exclusive {
            val session = connection.session.value ?: throw AromaError.Unauthorized()
            val api = connection.api()
            val server = mealieCall { api.recipeJson(made) }
            val linked = links.recipeLinkOf(server.text("id").orEmpty())
            val round = SyncRound(api, session, database, recipes, photos, words(), clock, full = false)
            round.organizers = OrganizerLinks.read(round)
            round.transaction {
                if (linked == null) RecipeSync(round).take(claim.id, server)
                links.deleteClaim(claim.id)
            }
            recipes.get(linked?.localId ?: claim.id) ?: throw AromaError.NotFound()
        }

    /** Looks out for what stopped imports and drafts leave behind in Mealie, and removes it, as long as it may still come. */
    @Synchronized
    private fun watch() {
        if (watching?.isActive == true) return
        watching =
            scope.launch {
                while (clearAway()) delay(checkEvery)
            }
    }

    /** Removes from Mealie what stopped imports and drafts left behind; whether any may still come. */
    private suspend fun clearAway(): Boolean {
        val now = clock.millis()
        links.claims().filter { it.heldUntil <= now }.forEach { links.deleteClaim(it.id) }
        if (links.claims().all { it.kind == ClaimKind.Import }) return false
        val session = connection.session.value ?: return false
        try {
            sync.exclusive {
                val api = connection.api()
                for ((recipe, claim) in claimed(links.claims(), unlinked(newest(NEWEST)), session.userId)) {
                    if (claim.kind == ClaimKind.Import || !claim.known) continue
                    orMissing { api.deleteRecipe(recipe) }
                    links.deleteClaim(claim.id)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Out of reach now: looked out for again in a moment, as long as the recipe may still come.
        }
        return links.claims().any { it.kind != ClaimKind.Import }
    }

    /** The [count] recipes Mealie made last, the newest first. */
    private suspend fun newest(count: Int): List<RecipeSummaryDto> =
        connection.api().recipes(page = 1, perPage = count, orderBy = "created_at", orderDirection = "desc").items

    /** Those of [recipes] the phone has no link to. */
    private suspend fun unlinked(recipes: List<RecipeSummaryDto>): List<RecipeSummaryDto> =
        recipes.filter {
            links.recipeLinkOf(it.id) ==
                null
        }

    private companion object {
        /** How many of Mealie's newest recipes are looked through for one made for the phone. */
        const val NEWEST = 50
        const val NOT_FOUND = 404
        const val METHOD_NOT_ALLOWED = 405

        /** How long the sync leaves the recipe of an import to it, which may run again long after Android ended the app. */
        val IMPORT_HOLD = 1.days

        val JSON = "application/json".toMediaType()
    }
}

/**
 * Which of Mealie's [recipes] is the one each of [claims] waits for, by Mealie's id: each claim, in the
 * order the phone asked, takes the first recipe made after the newest one when it asked, by the user
 * [userId], from the link it asked about, or from none, and of the name it is to have, where it knows
 * one: Mealie numbers a name it has already, as "Gnocchi (1)". Each recipe goes to one claim at most.
 */
internal fun claimed(claims: List<MealieClaim>, recipes: Collection<RecipeSummaryDto>, userId: String): Map<String, MealieClaim> {
    val made = recipes.mapNotNull { recipe -> instantOf(recipe.createdAt)?.let { recipe to it } }.sortedBy { it.second }
    val taken = linkedMapOf<String, MealieClaim>()
    for (claim in claims.sortedBy { it.askedAt }) {
        val newest = instantOf(claim.newest)
        val source = claim.source?.let(::sourceKey)
        made
            .firstOrNull { (recipe, at) ->
                recipe.id !in taken &&
                    (newest == null || at.isAfter(newest)) &&
                    (recipe.userId == null || recipe.userId == userId) &&
                    recipe.orgURL?.let(::sourceKey) == source &&
                    (claim.name == null || nameKey(recipe.name.replace(Numbered, "")) == nameKey(claim.name))
            }?.let { (recipe, _) -> taken[recipe.id] = claim }
    }
    return taken
}

/**
 * The parts of a request to Mealie's AI: [text], which Mealie reads as a page where it holds both "<"
 * and ">", one more pass of its AI in a row, so these go as look-alikes; the page at [url]; the language
 * to translate into; and [photos], each a JPEG with a name of its own, as Mealie keeps them by name.
 */
private fun aiParts(text: String, url: String?, translateTo: String?, photos: List<ByteArray>): List<MultipartBody.Part> =
    buildList {
        val content = text.trim().let { if ('<' in it && '>' in it) it.replace('<', '‹').replace('>', '›') else it }
        if (content.isNotEmpty()) add(MultipartBody.Part.createFormData("content", content))
        url?.trim()?.takeIf { it.isNotEmpty() }?.let { add(MultipartBody.Part.createFormData("url", it)) }
        translateTo?.let { add(MultipartBody.Part.createFormData("translateLanguage", it)) }
        photos.forEachIndexed { index, bytes ->
            add(MultipartBody.Part.createFormData("images", "photo-${index + 1}.jpg", bytes.toRequestBody("image/jpeg".toMediaType())))
        }
    }

/**
 * What a request that makes a recipe failed with: Mealie refusing the source is an import that found
 * nothing; 500, which Mealie 2 answers when it cannot load the page at all, a page out of reach. Other
 * 5xx codes come from a proxy in front of Mealie, which may still finish.
 */
private fun failureOf(error: Throwable): AromaError {
    val failure = error.toAromaError()
    return when {
        failure is AromaError.NotFound -> AromaError.ImportFailed()
        failure is AromaError.Server && failure.code in CLIENT_ERRORS -> AromaError.ImportFailed()
        failure is AromaError.Server && failure.code == SERVER_ERROR -> AromaError.ImportFailed(Reason.PageUnreachable)
        else -> failure
    }
}

/** The step of an import that [this] step of Mealie's is. */
private fun MealieStep.importStep(): ImportStep =
    when (this) {
        MealieStep.FetchingPage, MealieStep.DownloadingVideo -> {
            ImportStep.LoadingPage
        }

        MealieStep.ReadingPhotos -> {
            ImportStep.ReadingPhotos
        }

        MealieStep.Translating -> {
            ImportStep.Translating
        }

        MealieStep.DownloadingImage -> {
            ImportStep.AddingPhoto
        }

        MealieStep.ReadingRecipe, MealieStep.Transcribing, MealieStep.Building, MealieStep.LinkingSteps, MealieStep.Organizing -> {
            ImportStep.ReadingRecipe
        }
    }

/** The number Mealie adds to a name it has already. */
private val Numbered = Regex("""\s+\(\d+\)$""")

private val CLIENT_ERRORS = 400..499
private const val SERVER_ERROR = 500
