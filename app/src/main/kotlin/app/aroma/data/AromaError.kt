package app.aroma.data

import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.system.ErrnoException
import android.system.OsConstants
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

sealed class AromaError(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    class Offline(cause: Throwable) : AromaError(cause = cause)

    class HostNotFound(cause: Throwable? = null) : AromaError(cause = cause)

    class Certificate(cause: Throwable) : AromaError(cause = cause)

    class Unauthorized : AromaError()

    class InvalidCredentials : AromaError()

    class Forbidden : AromaError()

    class NotFound : AromaError()

    class NotMealie(cause: Throwable? = null) : AromaError(cause = cause)

    class UnsupportedVersion(val version: String) : AromaError(version)

    class ImportFailed(val reason: Reason = Reason.NoRecipe, val detail: String? = null) : AromaError(detail ?: reason.name) {
        enum class Reason {
            NoRecipe,
            NoRecipeInPhotos,
            PageUnreachable,
            PostUnreadable,
            VideoUnavailable,
            NoAnswer,
        }
    }

    class PhotoUnreadable : AromaError()

    class AiFailed(val reason: Reason, cause: Throwable? = null) : AromaError(reason.name, cause) {
        enum class Reason {
            Off,
            KeyRejected,
            Limit,
            Busy,
            NoAnswer,
            Refused,
            BadRequest,
            Unreadable,
        }
    }

    open class FileFailed(cause: Throwable? = null) : AromaError(cause = cause)

    class DeviceFull(cause: Throwable? = null) : FileFailed(cause)

    class BackupUnreadable(val reason: Reason, cause: Throwable? = null) : AromaError(reason.name, cause) {
        enum class Reason {
            NotABackup,
            Newer,
            Damaged,
        }
    }

    class Server(val code: Int) : AromaError("HTTP $code")

    class Unknown(cause: Throwable? = null) : AromaError(cause = cause)
}

fun Throwable.toAromaError(): AromaError =
    when (this) {
        is CancellationException, is Error -> throw this
        is AromaError -> this
        is UnknownHostException -> AromaError.HostNotFound(this)
        is SSLHandshakeException, is SSLPeerUnverifiedException -> AromaError.Certificate(this)
        is SSLException if cause is CertificateException -> AromaError.Certificate(this)
        is HttpException -> when (code()) {
            401 -> AromaError.Unauthorized()
            403 -> AromaError.Forbidden()
            404 -> AromaError.NotFound()
            else -> AromaError.Server(code())
        }
        is IOException -> AromaError.Offline(this)
        is SQLiteException if meansFull -> AromaError.DeviceFull(this)
        else -> AromaError.Unknown(this)
    }

private val SQLiteException.meansFull: Boolean
    get() = this is SQLiteFullException || message.orEmpty().contains("no transaction is active")

fun IOException.toFileError(): AromaError =
    if ((cause as? ErrnoException)?.errno == OsConstants.ENOSPC) AromaError.DeviceFull(this) else AromaError.FileFailed(this)

suspend inline fun <T> attempt(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (error: Exception) {
        Result.failure(error.toAromaError())
    }

inline fun <T> Result<T>.onError(handle: (AromaError) -> Unit): Result<T> = onFailure { handle(it.toAromaError()) }

fun AromaError.mayStillFinish(): Boolean =
    when (this) {
        is AromaError.Offline -> cause !is java.net.ConnectException && cause !is java.net.NoRouteToHostException
        is AromaError.Server -> code in ProxyGaveUp
        else -> false
    }

private val ProxyGaveUp = setOf(502, 503, 504, 520, 522, 524)
