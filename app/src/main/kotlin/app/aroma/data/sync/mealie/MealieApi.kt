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
 * Paths are relative so servers under a sub-path work. Recipes are addressed by id where Mealie allows it;
 * photo endpoints need the slug in Mealie 2.0.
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
        @Query("queryFilter") queryFilter: String? = null,
    ): RecipePageDto

    @GET("api/recipes/{slug}")
    suspend fun recipeJson(
        @Path("slug") slug: String,
        @Header("Authorization") authorization: String? = null,
    ): JsonObject

    @POST("api/recipes")
    suspend fun createRecipe(
        @Body body: CreateRecipeDto,
    ): String

    @POST("api/recipes")
    suspend fun createRecipe(
        @Body body: RequestBody,
    ): String

    /**
     * Full update; [body] is Mealie's latest JSON with the changes applied. Renames need it, as Mealie 2.0
     * updates the slug only here.
     */
    @PUT("api/recipes/{slug}")
    suspend fun updateRecipe(
        @Path("slug") slug: String,
        @Body body: JsonObject,
    ): JsonObject

    /** Returns the whole updated recipe. */
    @PATCH("api/recipes/{slug}")
    suspend fun patchRecipe(
        @Path("slug") slug: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/recipes/{slug}")
    suspend fun deleteRecipe(
        @Path("slug") slug: String,
    )

    /** [body] wraps an [ImportRecipeDto]; returns the new slug. [Once] prevents retries, as each request creates a recipe. */
    @POST("api/recipes/create/url")
    suspend fun importRecipe(
        @Body body: Once,
    ): String

    /**
     * [importRecipe] with server-sent progress events (Mealie 3.13+). Returns a [Call] so cancellation can abort
     * a blocked stream read; answered on OkHttp's thread.
     */
    @Streaming
    @SkipCallbackExecutor
    @POST("api/recipes/create/url/stream")
    fun importRecipeStream(
        @Body body: Once,
    ): Call<ResponseBody>

    /** AI import from a multipart form with a link, text or photos (Mealie 3.23+). */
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

    /** [file] is a rendition such as "original.webp". */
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

    /** Not supported by Mealie 2.0. */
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

    /** [kind] is "categories", "tags" or "tools". */
    @GET("api/organizers/{kind}")
    suspend fun organizers(
        @Path("kind") kind: String,
        @Query("perPage") perPage: Int = -1,
    ): OrganizerPageDto

    @GET("api/organizers/{kind}/{id}")
    suspend fun organizer(
        @Path("kind") kind: String,
        @Path("id") id: String,
    ): JsonObject

    @POST("api/organizers/{kind}")
    suspend fun createOrganizer(
        @Path("kind") kind: String,
        @Body body: CreateOrganizerDto,
    ): JsonObject

    /** [body] is Mealie's JSON with the changes applied, so unknown fields survive. */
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

    /** Labels are Aroma's aisles. */
    @GET("api/groups/labels")
    suspend fun labels(
        @Query("perPage") perPage: Int = -1,
    ): PageDto<JsonObject>

    @POST("api/groups/labels")
    suspend fun createLabel(
        @Body body: CreateLabelDto,
    ): JsonObject

    /** [body] is Mealie's JSON with the changes applied. */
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

    /** Replaces the whole list, items included, so [body] must be Mealie's latest JSON. */
    @PUT("api/households/shopping/lists/{id}")
    suspend fun updateShoppingList(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/households/shopping/lists/{id}")
    suspend fun deleteShoppingList(
        @Path("id") id: String,
    )

    /** Sets the aisle order; [body] needs every label setting of the list with its new position. */
    @PUT("api/households/shopping/lists/{id}/label-settings")
    suspend fun updateLabelSettings(
        @Path("id") id: String,
        @Body body: JsonArray,
    ): JsonObject

    /** Uses the id in [body] if present; Mealie may merge the item into an equal one. */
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

/** A one-shot body, so OkHttp never retries a request on its own, which could create a recipe twice. */
class Once(private val body: RequestBody) : RequestBody() {
    override fun contentType(): MediaType? = body.contentType()

    override fun contentLength(): Long = body.contentLength()

    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)

    override fun isOneShot(): Boolean = true
}
