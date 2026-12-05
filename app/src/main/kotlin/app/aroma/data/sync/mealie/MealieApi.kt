package app.aroma.data.sync.mealie

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okio.BufferedSink
import retrofit2.Call
import retrofit2.SkipCallbackExecutor
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/**
 * The parts of the Mealie API Aroma uses. Paths are relative so servers below a sub path work. A
 * recipe is named by its id wherever Mealie takes one; its photo only by its slug, as Mealie 2.0 asks.
 */
interface MealieApi {
    @GET("api/app/about")
    suspend fun about(): AboutDto

    @FormUrlEncoded
    @POST("api/auth/token")
    suspend fun signIn(
        @Field("username") username: String,
        @Field("password") password: String,
        @Field("remember_me") rememberMe: Boolean = true,
    ): TokenDto

    @GET("api/users/self")
    suspend fun currentUser(
        @Header("Authorization") authorization: String? = null,
    ): UserDto

    @POST("api/users/api-tokens")
    suspend fun createApiToken(
        @Body body: ApiTokenRequest,
        @Header("Authorization") authorization: String,
    ): ApiTokenDto

    @DELETE("api/users/api-tokens/{id}")
    suspend fun deleteApiToken(
        @Path("id") id: Int,
        @Header("Authorization") authorization: String,
    )

    @GET("api/recipes")
    suspend fun recipes(
        @Query("page") page: Int,
        @Query("perPage") perPage: Int,
        @Query("orderBy") orderBy: String? = null,
        @Query("orderDirection") orderDirection: String? = null,
        @Query("cookbook") cookbook: String? = null,
    ): PageDto<RecipeSummaryDto>

    @GET("api/recipes/{slug}")
    suspend fun recipeJson(
        @Path("slug") slug: String,
    ): JsonObject

    @POST("api/recipes")
    suspend fun createRecipe(
        @Body body: CreateRecipeDto,
    ): String

    /**
     * Changes the recipe as a whole, as Mealie's own pages do: [body] is the recipe as Mealie just gave
     * it, with what changes. A new name gets its slug this way, also in Mealie 2.0.
     */
    @PUT("api/recipes/{slug}")
    suspend fun updateRecipe(
        @Path("slug") slug: String,
        @Body body: JsonObject,
    ): JsonObject

    /** Changes the fields of [body] alone; Mealie answers with the whole recipe as it is then. */
    @PATCH("api/recipes/{slug}")
    suspend fun patchRecipe(
        @Path("slug") slug: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/recipes/{slug}")
    suspend fun deleteRecipe(
        @Path("slug") slug: String,
    )

    /**
     * Makes a recipe of the page a link leads to, sent as [ImportRecipeDto]; its slug. The body is sent
     * once at most (see [Once]): each request makes a recipe.
     */
    @POST("api/recipes/create/url")
    suspend fun importRecipe(
        @Body body: Once,
    ): String

    /**
     * Same as [importRecipe], reporting each step as a server-sent event (Mealie 3.13 and newer). A call,
     * so that cancelling the import can end a read waiting on the stream; answered on OkHttp's thread.
     */
    @Streaming
    @SkipCallbackExecutor
    @POST("api/recipes/create/url/stream")
    fun importRecipeStream(
        @Body body: Once,
    ): Call<ResponseBody>

    /** Builds a recipe from a link, text or photos with the group's AI provider (Mealie 3.23 and newer), sent as a form. */
    @POST("api/recipes/create/ai")
    suspend fun importRecipeWithAi(
        @Body body: Once,
    ): String

    @Streaming
    @SkipCallbackExecutor
    @POST("api/recipes/create/ai/stream")
    fun importRecipeWithAiStream(
        @Body body: Once,
    ): Call<ResponseBody>

    @GET("api/groups/self")
    suspend fun group(): GroupDto

    /** A recipe's photo, in one of the files Mealie keeps it in, such as "original.webp". */
    @Streaming
    @GET("api/media/recipes/{id}/images/{file}")
    suspend fun recipePhoto(
        @Path("id") id: String,
        @Path("file") file: String,
    ): ResponseBody

    @Multipart
    @PUT("api/recipes/{slug}/image")
    suspend fun uploadImage(
        @Path("slug") slug: String,
        @Part image: MultipartBody.Part,
        @Part extension: MultipartBody.Part,
    ): ImageDto

    /** Takes a recipe's photo away; Mealie 2.0 cannot. */
    @DELETE("api/recipes/{slug}/image")
    suspend fun deleteImage(
        @Path("slug") slug: String,
    )

    @PATCH("api/recipes/{slug}/last-made")
    suspend fun markMade(
        @Path("slug") slug: String,
        @Body body: LastMadeDto,
    )

    @GET("api/recipes/timeline/events")
    suspend fun timelineEvents(
        @Query("page") page: Int,
        @Query("perPage") perPage: Int,
        @Query("queryFilter") queryFilter: String,
        @Query("orderBy") orderBy: String = "created_at",
        @Query("orderDirection") orderDirection: String = "asc",
    ): PageDto<TimelineEventDto>

    @POST("api/recipes/timeline/events")
    suspend fun createTimelineEvent(
        @Body body: CreateTimelineEventDto,
    ): TimelineEventDto

    @DELETE("api/recipes/timeline/events/{id}")
    suspend fun deleteTimelineEvent(
        @Path("id") id: String,
    )

    @GET("api/users/self/ratings")
    suspend fun ratings(): RatingsDto

    @POST("api/users/{userId}/ratings/{slug}")
    suspend fun setRating(
        @Path("userId") userId: String,
        @Path("slug") slug: String,
        @Body body: RatingUpdateDto,
    )

    /** The household's categories, tags or tools, as [kind] names them: "categories", "tags" or "tools". */
    @GET("api/organizers/{kind}")
    suspend fun organizers(
        @Path("kind") kind: String,
        @Query("perPage") perPage: Int = -1,
    ): PageDto<JsonObject>

    @POST("api/organizers/{kind}")
    suspend fun createOrganizer(
        @Path("kind") kind: String,
        @Body body: CreateOrganizerDto,
    ): JsonObject

    /** Changes an organizer; [body] is it as Mealie gave it, with what changes, so what Aroma does not know of it stays. */
    @PUT("api/organizers/{kind}/{id}")
    suspend fun updateOrganizer(
        @Path("kind") kind: String,
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/organizers/{kind}/{id}")
    suspend fun deleteOrganizer(
        @Path("kind") kind: String,
        @Path("id") id: String,
    )

    /** The group's labels, which are Aroma's aisles. */
    @GET("api/groups/labels")
    suspend fun labels(
        @Query("perPage") perPage: Int = -1,
    ): PageDto<JsonObject>

    @POST("api/groups/labels")
    suspend fun createLabel(
        @Body body: CreateLabelDto,
    ): JsonObject

    /** Changes a label; [body] is it as Mealie gave it, with what changes, such as its name. */
    @PUT("api/groups/labels/{id}")
    suspend fun updateLabel(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/groups/labels/{id}")
    suspend fun deleteLabel(
        @Path("id") id: String,
    )

    @GET("api/households/cookbooks")
    suspend fun cookbooks(
        @Query("perPage") perPage: Int = -1,
    ): PageDto<JsonObject>

    @POST("api/households/cookbooks")
    suspend fun createCookbook(
        @Body body: JsonObject,
    ): JsonObject

    @PUT("api/households/cookbooks/{id}")
    suspend fun updateCookbook(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/households/cookbooks/{id}")
    suspend fun deleteCookbook(
        @Path("id") id: String,
    )

    @GET("api/households/mealplans")
    suspend fun mealPlans(
        @Query("start_date") start: String,
        @Query("end_date") end: String,
        @Query("perPage") perPage: Int = -1,
        @Query("orderBy") orderBy: String = "date",
        @Query("orderDirection") orderDirection: String = "asc",
    ): PageDto<JsonObject>

    @POST("api/households/mealplans")
    suspend fun createMealPlanEntry(
        @Body body: CreateMealPlanDto,
    ): JsonObject

    @PUT("api/households/mealplans/{id}")
    suspend fun updateMealPlanEntry(
        @Path("id") id: Int,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/households/mealplans/{id}")
    suspend fun deleteMealPlanEntry(
        @Path("id") id: Int,
    )

    @GET("api/households/shopping/lists")
    suspend fun shoppingLists(
        @Query("perPage") perPage: Int = -1,
        @Query("orderBy") orderBy: String = "created_at",
        @Query("orderDirection") orderDirection: String = "asc",
    ): PageDto<ShoppingListSummaryDto>

    @GET("api/households/shopping/lists/{id}")
    suspend fun shoppingList(
        @Path("id") id: String,
    ): JsonObject

    @POST("api/households/shopping/lists")
    suspend fun createShoppingList(
        @Body body: CreateShoppingListDto,
    ): JsonObject

    /** Changes a list; Mealie takes it whole, its items as they are, so it is sent as Mealie just gave it. */
    @PUT("api/households/shopping/lists/{id}")
    suspend fun updateShoppingList(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/households/shopping/lists/{id}")
    suspend fun deleteShoppingList(
        @Path("id") id: String,
    )

    /** The order of a list's aisles: every one of its label settings, each with its new position. */
    @PUT("api/households/shopping/lists/{id}/label-settings")
    suspend fun updateLabelSettings(
        @Path("id") id: String,
        @Body body: JsonArray,
    ): JsonObject

    /** Makes an item, under the id it brings where it brings one; Mealie may join it with one of the same thing. */
    @POST("api/households/shopping/items")
    suspend fun createShoppingItem(
        @Body body: JsonObject,
    ): JsonObject

    @PUT("api/households/shopping/items/{id}")
    suspend fun updateShoppingItem(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/households/shopping/items/{id}")
    suspend fun deleteShoppingItem(
        @Path("id") id: String,
    )
}

/**
 * A request's [body], sent once at most. OkHttp sends a request again by itself where the connection
 * failed on the way, which would have Mealie make a recipe twice: a request that makes one is asked
 * again only as the import decides, once it knows Mealie did not make it.
 */
class Once(private val body: RequestBody) : RequestBody() {
    override fun contentType(): MediaType? = body.contentType()

    override fun contentLength(): Long = body.contentLength()

    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)

    override fun isOneShot(): Boolean = true
}
