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
 * Imports and AI drafts done by Mealie. Mealie keeps every recipe it creates, so each request is first recorded as a
 * [MealieClaim] to find that recipe later, delete leftovers and keep the sync from taking it twice.
 */
class MealieImports(
    private val connection: MealieConnection,
    private val sync: MealieSync,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val words: () -> SyncWords,
    /** App scope for cleaning up after stopped imports. */
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
    /** How long an import polls for its recipe after Mealie's answer was lost. */
    private val patience: Duration = 5.minutes,
    /** How long to watch for leftovers of stopped imports and drafts. */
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

    /** Once connected, cleans up after imports and drafts cut short by process death. */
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

    /** Mealie's AI only creates recipes, so the result is read as a draft and deleted; null if it found no recipe. */
    private suspend fun draft(request: AiRequest): Recipe? {
        // An untranslated rework keeps the recipe's name, which identifies the draft.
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
                    // Never delete a recipe the phone has linked.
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

    /** Records a request before it is sent; [source] and [name] help identify the resulting recipe. */
    private suspend fun claim(id: String, kind: ClaimKind, source: String?, name: String? = null): MealieClaim {
        val newest = mealieCall { newest(1) }.firstOrNull()
        val now = clock.millis()
        // An import may resume long after process death; a draft is only awaited, then watched for.
        val held = if (kind == ClaimKind.Import) IMPORT_HOLD else patience + lookout
        return MealieClaim(id, kind, newest?.createdAt, source?.trim()?.ifEmpty { null }, name, now, now + held.inWholeMilliseconds)
            .also { links.upsertClaim(it) }
    }

    /** Runs [block]; on failure or cancellation, the recipe Mealie may still create is marked for deletion. */
    private suspend fun <T> keeping(claim: MealieClaim, block: suspend () -> T): T =
        try {
            block()
        } catch (error: Throwable) {
            withContext(NonCancellable) { stopped(claim.id) }
            throw error
        }

    /**
     * Watches for claim [id]'s recipe to delete it. One that can't be distinguished from the user's own recipes
     * is released instead, so it syncs like any other.
     */
    private suspend fun stopped(id: String) {
        val claim = links.claim(id) ?: return
        if (!claim.known) return links.deleteClaim(id)
        val kind = if (claim.kind == ClaimKind.Import) ClaimKind.Stopped else claim.kind
        links.upsertClaim(claim.copy(kind = kind, heldUntil = clock.millis() + lookout.inWholeMilliseconds))
        watch()
    }

    /** The new slug, or null if the answer was lost but the recipe may still come; a definite failure drops [claim]. */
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

    /** Uses Mealie's AI, or its URL importer if [ServerSource.ai] is off. */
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

    /** Prefers the streaming endpoint; servers without it (404/405) get the plain one, with the step [guess]ed. */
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

    /** Polls for the recipe Mealie finishes after a lost answer; after process death it looks at least once. */
    private suspend fun awaitMade(claim: MealieClaim): String {
        // Don't look for an unidentifiable draft: deleting it could remove a recipe of the user's.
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
                    // Transient, e.g. the connection dropped; poll again.
                    null
                }
            made?.let { return it }
            if (until.hasPassedNow()) throw AromaError.ImportFailed(Reason.NoAnswer)
            delay(checkEvery)
        }
    }

    /**
     * Finds [claim]'s recipe among Mealie's newest. Runs outside sync runs, as a recipe a run is creating
     * looks unlinked until it is linked.
     */
    private suspend fun made(claim: MealieClaim): String? =
        sync.exclusive {
            val session = connection.session.value ?: throw AromaError.Unauthorized()
            val now = clock.millis()
            val claims = links.claims().filter { it.heldUntil > now || it.id == claim.id }
            claimed(claims, unlinked(newest(NEWEST)), session.userId).entries.firstOrNull { it.value.id == claim.id }?.key
        }

    /** Saves [made] as the import's recipe, or returns the recipe the sync already took after the claim expired. */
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

    /** Starts the cleanup loop unless it is running. */
    @Synchronized
    private fun watch() {
        if (watching?.isActive == true) return
        watching =
            scope.launch {
                while (clearAway()) delay(checkEvery)
            }
    }

    /** Deletes leftovers of stopped imports and drafts; returns whether more may still appear. */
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
            // Unreachable; retried on the next tick while claims are held.
        }
        return links.claims().any { it.kind != ClaimKind.Import }
    }

    /** Mealie's [count] most recently created recipes. */
    private suspend fun newest(count: Int): List<RecipeSummaryDto> =
        connection.api().recipes(page = 1, perPage = count, orderBy = "created_at", orderDirection = "desc").items

    private suspend fun unlinked(recipes: List<RecipeSummaryDto>): List<RecipeSummaryDto> =
        recipes.filter {
            links.recipeLinkOf(it.id) ==
                null
        }

    private companion object {
        /** How many of Mealie's newest recipes are searched for a claimed one. */
        const val NEWEST = 50
        const val NOT_FOUND = 404
        const val METHOD_NOT_ALLOWED = 405

        /** Imports may resume long after process death, so the sync leaves their recipe alone this long. */
        val IMPORT_HOLD = 1.days

        val JSON = "application/json".toMediaType()
    }
}

/**
 * Maps recipe ids to the [claims] they answer. In request order, each claim takes the first free recipe by [userId]
 * created after [MealieClaim.newest], with its source and, if known, its name ignoring Mealie's " (1)" suffix.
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
 * Form parts for Mealie's AI import. Mealie treats [text] containing "<" and ">" as HTML, costing an extra AI pass,
 * so they are swapped for look-alikes; photos need unique names because Mealie stores them by name.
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
 * Maps import failures: a 4xx means nothing was found, 500 is Mealie 2's answer for an unreachable page, and other
 * 5xx come from a proxy while Mealie may still finish.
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

/** The " (1)" suffix Mealie adds to a taken name. */
private val Numbered = Regex("""\s+\(\d+\)$""")

private val CLIENT_ERRORS = 400..499
private const val SERVER_ERROR = 500
