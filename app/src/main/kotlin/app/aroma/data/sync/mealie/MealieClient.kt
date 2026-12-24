package app.aroma.data.sync.mealie

import android.os.SystemClock
import app.aroma.data.JsonMediaType
import app.aroma.data.settings.appLocales
import app.aroma.data.toAromaError
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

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
    /** Mealie's language tag (see [mealieLanguage]); read per request, as the user may change it. */
    private val language: () -> String = { mealieLanguage(appLocales()) },
    private val credentials: () -> Credentials?,
) {
    /** Short connect timeout: a reachable server connects within seconds, even on slow mobile data. */
    val httpClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = PARALLEL_CARDS })
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .addInterceptor(HeadersInterceptor())
            .addInterceptor(ImportTimeouts)
            .addInterceptor { chain ->
                val request = chain.request()
                val trace = request.tag(MealieRequestTrace::class.java)
                val response = try {
                    chain.withRetryOnConnectionFailure(request.method != "POST" && request.method != "DELETE").proceed(request)
                } catch (error: IOException) {
                    trace?.finish()
                    throw error
                }
                trace?.code = response.code
                response.newBuilder().body(TransferBody(response.body, response.code, response.header("Retry-After"), trace)).build()
            }
            .build()

    fun create(baseUrl: HttpUrl): MealieApi =
        Retrofit
            .Builder()
            .baseUrl(baseUrl)
            .callFactory { original ->
                val request = requestTrace.get()?.let { portion ->
                    val trace = MealieRequestTrace(
                        page = original.url.queryParameter("page")?.toIntOrNull(),
                        id = portion.recipeId?.takeIf(::isCanonicalUuid)
                            ?: original.url.pathSegments.drop(baseUrl.pathSegments.size - 1).lastOrNull(::isCanonicalUuid),
                        started = SystemClock.elapsedRealtime(),
                    )
                    portion.last = trace
                    original.newBuilder().tag(MealieRequestTrace::class.java, trace).build()
                } ?: original
                httpClient.newCall(request).also { if (request.isRecipeImport()) it.timeout().clearTimeout() }
            }
            .addConverterFactory(MealieJson.asConverterFactory(JsonMediaType))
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
}

internal class MealiePortionTrace {
    @Volatile
    var last: MealieRequestTrace? = null
    var recipeId: String? = null
}

// Retrofit creates the HTTP call before dispatching it to OkHttp's threads.
internal val requestTrace = ThreadLocal<MealiePortionTrace?>()

private fun isCanonicalUuid(id: String): Boolean =
    id.length == 36 && runCatching { UUID.fromString(id).toString() == id.lowercase() }.getOrDefault(false)

internal class MealieRequestTrace(val page: Int?, val id: String?, val started: Long) {
    @Volatile
    var code: Int? = null

    @Volatile
    var ended: Long? = null
        private set

    fun finish() {
        if (ended == null) ended = SystemClock.elapsedRealtime()
    }
}

internal class MealieBodyTransfer(val code: Int, val retryAfter: String?, cause: IOException) : IOException(cause)

private class TransferBody(private val body: ResponseBody, code: Int, retryAfter: String?, trace: MealieRequestTrace?) : ResponseBody() {
    private val source = object : ForwardingSource(body.source()) {
        override fun read(sink: Buffer, byteCount: Long): Long = try {
            super.read(sink, byteCount).also { if (it == -1L) trace?.finish() }
        } catch (error: IOException) {
            trace?.finish()
            throw MealieBodyTransfer(code, retryAfter, error)
        }

        override fun close() {
            trace?.finish()
            super.close()
        }
    }.buffer()

    override fun contentLength() = body.contentLength()
    override fun contentType() = body.contentType()
    override fun source() = source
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
        if (!request.isRecipeImport()) return chain.proceed(request)
        return chain
            .withReadTimeout(5, TimeUnit.MINUTES)
            .withWriteTimeout(2, TimeUnit.MINUTES)
            .proceed(request)
    }
}

private fun Request.isRecipeImport(): Boolean = "/api/recipes/create/" in url.encodedPath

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
