package app.aroma.data.sync.mealie

import app.aroma.data.settings.appLocales
import app.aroma.data.toAromaError
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

val MealieJson =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        isLenient = true
    }

data class Credentials(val server: HttpUrl, val token: String)

/** Creates Mealie APIs on one shared HTTP client; credentials are read per request. */
class MealieClientFactory(
    private val userAgent: String,
    /** Read and write timeout; tests lower it so a silent server doesn't block for a minute. */
    answerTimeout: Duration = ANSWER_TIMEOUT,
    /** Mealie's language tag (see [mealieLanguage]); read per request, as the user may change it. */
    private val language: () -> String = { mealieLanguage(appLocales()) },
    private val credentials: () -> Credentials?,
) {
    /** Short connect timeout: a reachable server connects within seconds, even on slow mobile data. */
    val httpClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(answerTimeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            .writeTimeout(answerTimeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            .addInterceptor(HeadersInterceptor())
            .addInterceptor(ImportTimeouts)
            .build()

    fun create(baseUrl: HttpUrl): MealieApi =
        Retrofit
            .Builder()
            .baseUrl(baseUrl)
            .client(httpClient)
            .addConverterFactory(MealieJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MealieApi::class.java)

    private inner class HeadersInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val builder =
                request
                    .newBuilder()
                    .header("User-Agent", userAgent)
                    .header("Accept-Language", language())
            val current = credentials()
            if (current != null && request.header("Authorization") == null && request.url.belongsTo(current.server)) {
                builder.header("Authorization", "Bearer ${current.token}")
            }
            return chain.proceed(builder.build())
        }
    }

    companion object {
        val ANSWER_TIMEOUT = 60.seconds
    }
}

/**
 * The first of [preferred] that Aroma supports, as Mealie's locale tag. Mealie accepts only exact tags like "de-DE"
 * and answers in English to Android's "de" or "de-DE-u-fw-mon".
 */
internal fun mealieLanguage(preferred: List<Locale>): String = preferred.firstNotNullOfOrNull { MealieLanguages[it.language] } ?: ENGLISH

/** Aroma's UI languages as Mealie tags. */
private val MealieLanguages = mapOf("de" to "de-DE", "en" to "en-US")
private const val ENGLISH = "en-US"

/** An import can wait minutes for an AI provider; every other request keeps the short timeouts. */
private object ImportTimeouts : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if ("/api/recipes/create/" !in request.url.encodedPath) return chain.proceed(request)
        return chain
            .withReadTimeout(5, TimeUnit.MINUTES)
            .withWriteTimeout(2, TimeUnit.MINUTES)
            .proceed(request)
    }
}

/** The token must never leave the Mealie server it belongs to. */
internal fun HttpUrl.belongsTo(server: HttpUrl): Boolean =
    scheme == server.scheme && host == server.host && port == server.port && encodedPath.startsWith(server.encodedPath)

/** Maps any failure of [block] to an [app.aroma.data.AromaError]. */
internal suspend inline fun <T> mealieCall(block: suspend () -> T): T =
    try {
        block()
    } catch (error: Throwable) {
        throw error.toAromaError()
    }
