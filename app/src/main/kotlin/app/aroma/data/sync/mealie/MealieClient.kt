package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.JsonMediaType
import app.aroma.data.settings.appLocales
import app.aroma.data.toAromaError
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.Locale
import java.util.concurrent.TimeUnit

val MealieJson =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        isLenient = true
    }

data class Credentials(val server: HttpUrl, val token: String)

class MealieClientFactory(private val userAgent: String, private val credentials: () -> Credentials?) {
    private val httpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            // Mealie ends a connection after five quiet seconds, and what is sent on one that has ended is lost.
            .connectionPool(ConnectionPool(maxIdleConnections = 5, keepAliveDuration = 4, TimeUnit.SECONDS))
            .addInterceptor(::withHeaders)
            .addInterceptor(::withPatience)
            .addInterceptor(::withoutRepeating)
            .build()

    fun create(baseUrl: HttpUrl): MealieApi =
        Retrofit
            .Builder()
            .baseUrl(baseUrl)
            .client(httpClient)
            .addConverterFactory(MealieJson.asConverterFactory(JsonMediaType))
            .build()
            .create(MealieApi::class.java)

    private fun withHeaders(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val builder = request.newBuilder().header("User-Agent", userAgent).header("Accept-Language", mealieLanguage(appLocales()))
        val current = credentials()
        if (current != null && request.header("Authorization") == null && request.url.belongsTo(current.server)) {
            builder.header("Authorization", "Bearer ${current.token}")
        }
        return chain.proceed(builder.build())
    }

    /** An import can wait minutes for an AI. */
    private fun withPatience(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if ("/api/recipes/create/" !in request.url.encodedPath) return chain.proceed(request)
        return chain.withReadTimeout(5, TimeUnit.MINUTES).withWriteTimeout(2, TimeUnit.MINUTES).proceed(request)
    }

    /**
     * If the connection breaks before the answer, OkHttp asks again by itself. Mealie would then make a recipe twice, or not
     * find what it has just deleted.
     */
    private fun withoutRepeating(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return chain.withRetryOnConnectionFailure(request.method !in setOf("POST", "DELETE")).proceed(request)
    }
}

/** Mealie knows only whole tags such as "de-DE". For Android's "de" or "de-DE-u-fw-mon" it answers in English. */
private fun mealieLanguage(preferred: List<Locale>): String = preferred.firstNotNullOfOrNull { MealieLanguages[it.language] } ?: ENGLISH

private const val ENGLISH = "en-US"
private val MealieLanguages = mapOf("de" to "de-DE", "en" to ENGLISH)

/** The token must never leave the Mealie server it belongs to. */
internal fun HttpUrl.belongsTo(server: HttpUrl): Boolean =
    scheme == server.scheme && host == server.host && port == server.port && encodedPath.startsWith(server.encodedPath)

internal suspend inline fun <T> mealieCall(block: suspend () -> T): T =
    try {
        block()
    } catch (error: Throwable) {
        throw error.toMealieError()
    }

/** Another service at the address gives answers that can't be read as Mealie's. */
internal fun Throwable.toMealieError(): AromaError =
    when (this) {
        is HttpException if code() == UNAUTHORIZED -> AromaError.Unauthorized()
        is HttpException if code() == FORBIDDEN -> AromaError.Forbidden()
        is HttpException if code() == NOT_FOUND -> AromaError.NotFound()
        is HttpException -> AromaError.Server(code())
        is IllegalArgumentException -> AromaError.NotMealie(this)
        else -> toAromaError()
    }
