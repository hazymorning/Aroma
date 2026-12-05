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

/** Everything that can go wrong, on the phone and in reaching a server, in terms the UI can explain. */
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

    /** No recipe came of the source; [detail] says why in words where a reason does not. */
    class ImportFailed(val reason: Reason = Reason.NoRecipe, val detail: String? = null) : AromaError(detail ?: reason.name) {
        enum class Reason {
            /** The page, text or post was read, but it holds no recipe. */
            NoRecipe,

            /** The photos were read, but they show no recipe. */
            NoRecipeInPhotos,

            /** The page could not be loaded. */
            PageUnreachable,

            /** The post could not be read, and no text of it was given. */
            PostUnreadable,

            /** The video of a post could not be loaded. */
            VideoUnavailable,

            /** The server reading the recipe did not answer in time; what it makes of it after all goes again. */
            NoAnswer,
        }
    }

    /** A picture that is no photo the phone can read. */
    class PhotoUnreadable : AromaError()

    /** The AI did not read the recipe; [reason] says why. */
    class AiFailed(val reason: Reason, cause: Throwable? = null) : AromaError(reason.name, cause) {
        enum class Reason {
            /** No AI is set up, or none in use, and the work needs one. */
            Off,

            /** The AI's service did not take the key. */
            KeyRejected,

            /** The user's limit or credit with the AI's service is used up for now. */
            Limit,

            /** The AI's service is too busy to answer. */
            Busy,

            /** The AI took longer to answer than Aroma waits. */
            NoAnswer,

            /** The AI would not read this. */
            Refused,

            /** The AI's service turned the request down, as for a model or address it does not know. */
            BadRequest,

            /** The AI answered with something that is no recipe in the shape asked for. */
            Unreadable,
        }
    }

    /** A file the user picked that could not be read or written, as when the phone is full. */
    class FileFailed(cause: Throwable? = null) : AromaError(cause = cause)

    /** A file that is no backup Aroma can restore; [reason] says why. */
    class BackupUnreadable(val reason: Reason, cause: Throwable? = null) : AromaError(reason.name, cause) {
        enum class Reason {
            /** The file is no backup of Aroma's at all. */
            NotABackup,

            /** A newer Aroma wrote it, in a format this one does not know yet. */
            Newer,

            /** Part of it is broken, or more than any backup holds. */
            Damaged,
        }
    }

    class Server(val code: Int) : AromaError("HTTP $code")

    class Unknown(cause: Throwable? = null) : AromaError(cause = cause)
}

/** True when the server could not be reached at all, as opposed to answering with an error. */
val AromaError.isConnectivity: Boolean get() = this is AromaError.Offline || this is AromaError.HostNotFound

/**
 * Whether the request that failed may have reached Mealie, which then finishes it all the same: its
 * connection dropped once open, or a reverse proxy in front of Mealie gave up waiting. A connection
 * that could not even be opened never started anything.
 */
fun AromaError.mayStillFinish(): Boolean =
    when (this) {
        is AromaError.Offline -> cause !is ConnectException && cause !is NoRouteToHostException
        is AromaError.Server -> code in ProxyGaveUp
        else -> false
    }

/** Bad gateway, unavailable and timeouts of reverse proxies, including Cloudflare's 52x. */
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

        // Only a failed handshake is about trust; Android also reports a connection reset in the
        // middle of an HTTPS response as an SSLException, which is just a dropped connection.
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

        // SerializationException is one, and so is .jsonObject on JSON that is not an object.
        is IllegalArgumentException -> {
            AromaError.NotMealie(this)
        }

        else -> {
            AromaError.Unknown(this)
        }
    }

/**
 * Runs [block] for a screen that shows what went wrong: its failure as an [AromaError]. Unlike
 * `runCatching`, it lets cancellation through, so work for a screen that is gone stops there.
 */
suspend inline fun <T> attempt(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (error: Exception) {
        Result.failure(error.toAromaError())
    }
