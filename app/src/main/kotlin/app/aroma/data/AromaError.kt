package app.aroma.data

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Failures in terms the UI can explain to the user. */
sealed class AromaError(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    class Offline(cause: Throwable? = null) : AromaError(cause = cause)

    class HostNotFound(cause: Throwable? = null) : AromaError(cause = cause)

    class Certificate(cause: Throwable? = null) : AromaError(cause = cause)

    class Unauthorized : AromaError()

    class InvalidCredentials : AromaError()

    class Forbidden : AromaError()

    class NotFound : AromaError()

    class NotMealie(cause: Throwable? = null) : AromaError(cause = cause)

    class UnsupportedVersion(val version: String) : AromaError(version)

    /** [detail] is free text for causes that [Reason] does not cover. */
    class ImportFailed(val reason: Reason = Reason.NoRecipe, val detail: String? = null) : AromaError(detail ?: reason.name) {
        enum class Reason {
            NoRecipe,

            NoRecipeInPhotos,

            PageUnreachable,

            /** The post could not be read and no text was supplied with it. */
            PostUnreadable,

            VideoUnavailable,

            /** The server timed out; a recipe it still creates later is deleted. */
            NoAnswer,
        }
    }

    class PhotoUnreadable : AromaError()

    class AiFailed(val reason: Reason, cause: Throwable? = null) : AromaError(reason.name, cause) {
        enum class Reason {
            /** No AI is set up or enabled. */
            Off,

            KeyRejected,

            /** Rate limit or credit used up for now. */
            Limit,

            Busy,

            /** Timed out. */
            NoAnswer,

            /** The model refused the content. */
            Refused,

            /** Rejected request, e.g. an unknown model or address. */
            BadRequest,

            /** The answer is not a recipe in the requested shape. */
            Unreadable,
        }
    }

    /** A user-picked file could not be read or written, e.g. because storage is full. */
    class FileFailed(cause: Throwable? = null) : AromaError(cause = cause)

    class BackupUnreadable(val reason: Reason, cause: Throwable? = null) : AromaError(reason.name, cause) {
        enum class Reason {
            NotABackup,

            /** Written by a newer Aroma in a format this version cannot read. */
            Newer,

            /** Corrupt, or larger than any real backup. */
            Damaged,
        }
    }

    class Server(val code: Int) : AromaError("HTTP $code")

    class Unknown(cause: Throwable? = null) : AromaError(cause = cause)
}

/**
 * True if Mealie may have received the request and will still complete it.
 * That happens after a dropped connection or a proxy timeout, never when the connection failed to open.
 */
fun AromaError.mayStillFinish(): Boolean =
    when (this) {
        is AromaError.Offline -> cause !is ConnectException && cause !is NoRouteToHostException
        is AromaError.Server -> code in ProxyGaveUp
        else -> false
    }

/** Reverse proxy gateway, unavailable and timeout codes, including Cloudflare's 52x. */
private val ProxyGaveUp = setOf(502, 503, 504, 520, 522, 524)

fun Throwable.toAromaError(): AromaError =
    when (this) {
        is CancellationException, is Error -> {
            throw this
        }

        is AromaError -> {
            this
        }

        is UnknownHostException -> {
            AromaError.HostNotFound(this)
        }

        // Only handshake failures concern trust; Android also reports a mid-response reset as SSLException.
        is SSLHandshakeException, is SSLPeerUnverifiedException -> {
            AromaError.Certificate(this)
        }

        is SSLException -> {
            if (cause is CertificateException) AromaError.Certificate(this) else AromaError.Offline(this)
        }

        is IOException -> {
            AromaError.Offline(this)
        }

        is HttpException -> {
            when (code()) {
                401 -> AromaError.Unauthorized()
                403 -> AromaError.Forbidden()
                404 -> AromaError.NotFound()
                else -> AromaError.Server(code())
            }
        }

        // Includes SerializationException and .jsonObject on JSON that is not an object.
        is IllegalArgumentException -> {
            AromaError.NotMealie(this)
        }

        else -> {
            AromaError.Unknown(this)
        }
    }

/** Like `runCatching`, but maps failures to [AromaError] and lets cancellation propagate. */
suspend inline fun <T> attempt(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (error: Exception) {
        Result.failure(error.toAromaError())
    }
