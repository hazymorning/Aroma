package app.aroma.data.sync.mealie

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Response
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

internal const val ABOUT = "api/app/about"

interface MealieApi {
    @GET(ABOUT)
    suspend fun about(): Response<AboutDto>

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
        @Body body: NameDto,
        @Header("Authorization") authorization: String,
    ): ApiTokenDto

    @DELETE("api/users/api-tokens/{id}")
    suspend fun deleteApiToken(
        @Path("id") id: Int,
        @Header("Authorization") authorization: String,
    )

    @GET("api/recipes?orderDirection=desc")
    suspend fun recipes(
        @Query("page") page: Int,
        @Query("perPage") perPage: Int,
        @Query("orderBy") orderBy: String? = null,
        @Query("cookbook") cookbook: String? = null,
    ): PageDto<RecipeDto>

    @GET("api/recipes/{slug}")
    suspend fun recipeJson(
        @Path("slug") slug: String,
    ): JsonObject

    @POST("api/recipes")
    suspend fun createRecipe(
        @Body body: NameDto,
    ): String

    @PUT("api/recipes/{slug}")
    suspend fun updateRecipe(
        @Path("slug") slug: String,
        @Body body: JsonObject,
    ): JsonObject

    @PATCH("api/recipes/{slug}")
    suspend fun patchRecipe(
        @Path("slug") slug: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/recipes/{slug}")
    suspend fun deleteRecipe(
        @Path("slug") slug: String,
    )

    @POST("api/recipes/create/url")
    suspend fun importRecipe(
        @Body body: RequestBody,
    ): String

    /** Tells how far it is. Mealie can do so since 3.13. */
    @Streaming
    @SkipCallbackExecutor
    @POST("api/recipes/create/url/stream")
    fun importRecipeStream(
        @Body body: RequestBody,
    ): Call<ResponseBody>

    @Streaming
    @SkipCallbackExecutor
    @POST("api/recipes/create/ai/stream")
    fun importRecipeWithAi(
        @Body body: RequestBody,
    ): Call<ResponseBody>

    @GET("api/groups/self")
    suspend fun group(): GroupDto

    /** Mealie does not need the [version], but a proxy that keeps pictures would answer with the one before. */
    @GET("api/media/recipes/{id}/images/{file}")
    suspend fun recipePhoto(
        @Path("id") id: String,
        @Path("file") file: String,
        @Query("version") version: String?,
    ): ResponseBody

    @Multipart
    @PUT("api/recipes/{slug}/image")
    suspend fun uploadImage(
        @Path("slug") slug: String,
        @Part image: MultipartBody.Part,
        @Part extension: MultipartBody.Part,
    )

    @DELETE("api/recipes/{slug}/image")
    suspend fun deleteImage(
        @Path("slug") slug: String,
    )

    @PATCH("api/recipes/{slug}/last-made")
    suspend fun markMade(
        @Path("slug") slug: String,
        @Body body: LastMadeDto,
    )

    @GET("api/recipes/timeline/events?orderBy=created_at&orderDirection=asc")
    suspend fun timelineEvents(
        @Query("page") page: Int,
        @Query("perPage") perPage: Int,
        @Query("queryFilter") queryFilter: String,
    ): PageDto<JsonObject>

    @POST("api/recipes/timeline/events")
    suspend fun createTimelineEvent(
        @Body body: CreateTimelineEventDto,
    ): JsonObject

    @GET("api/users/self/ratings")
    suspend fun ratings(): RatingsDto

    @POST("api/users/{userId}/ratings/{slug}")
    suspend fun setRating(
        @Path("userId") userId: String,
        @Path("slug") slug: String,
        @Body body: RatingUpdateDto,
    )

    @GET("api/organizers/{kind}?perPage=-1")
    suspend fun organizers(
        @Path("kind") kind: String,
    ): PageDto<JsonObject>

    @POST("api/organizers/{kind}")
    suspend fun createOrganizer(
        @Path("kind") kind: String,
        @Body body: NameDto,
    ): JsonObject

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
    @GET("api/groups/labels?perPage=-1")
    suspend fun labels(): PageDto<JsonObject>

    @POST("api/groups/labels")
    suspend fun createLabel(
        @Body body: NameDto,
    ): JsonObject

    @PUT("api/groups/labels/{id}")
    suspend fun updateLabel(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/groups/labels/{id}")
    suspend fun deleteLabel(
        @Path("id") id: String,
    )

    @GET("api/households/cookbooks?perPage=-1")
    suspend fun cookbooks(): PageDto<JsonObject>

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

    @GET("api/households/mealplans?perPage=-1")
    suspend fun mealPlans(
        @Query("start_date") start: String,
        @Query("end_date") end: String,
    ): PageDto<JsonObject>

    @POST("api/households/mealplans")
    suspend fun createMealPlanEntry(
        @Body body: JsonObject,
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

    @GET("api/households/shopping/lists?perPage=-1&orderBy=created_at&orderDirection=asc")
    suspend fun shoppingLists(): PageDto<JsonObject>

    @GET("api/households/shopping/lists/{id}")
    suspend fun shoppingList(
        @Path("id") id: String,
    ): JsonObject

    @POST("api/households/shopping/lists")
    suspend fun createShoppingList(
        @Body body: NameDto,
    ): JsonObject

    @PUT("api/households/shopping/lists/{id}")
    suspend fun updateShoppingList(
        @Path("id") id: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("api/households/shopping/lists/{id}")
    suspend fun deleteShoppingList(
        @Path("id") id: String,
    )

    /** The order of the aisles in the shop. */
    @PUT("api/households/shopping/lists/{id}/label-settings")
    suspend fun updateLabelSettings(
        @Path("id") id: String,
        @Body body: JsonArray,
    ): JsonObject

    /** If the list has an open item with the same words, Mealie puts the two together. */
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
