package app.aroma.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import java.io.IOException

val JsonMediaType = "application/json".toMediaType()

val JpegMediaType = "image/jpeg".toMediaType()

/**
 * Executes on the IO dispatcher and closes the response after [read].
 * Cancelling the coroutine also cancels the call, even mid-body, and never surfaces as [IOException].
 */
suspend fun <T> Call.await(read: (Response) -> T): T = abortOnCancel(::cancel) { execute().use(read) }

/**
 * Runs blocking I/O on the IO dispatcher. It ignores coroutine cancellation, so cancelling calls [abort] to end it,
 * and the [IOException] that follows surfaces as the cancellation.
 */
suspend fun <T> abortOnCancel(abort: () -> Unit, block: suspend CoroutineScope.() -> T): T =
    coroutineScope {
        val watch = launch { awaitCancellation() }
        watch.invokeOnCompletion { abort() }
        try {
            withContext(Dispatchers.IO, block)
        } catch (error: IOException) {
            ensureActive()
            throw error
        } finally {
            watch.cancel()
        }
    }

/** Whether [address] is plain http beyond the home network, where a password, token or key can be read on the way. */
fun inTheClear(address: String): Boolean {
    val url = address.toHttpUrlOrNull() ?: return false
    return !url.isHttps && !isPrivate(url.host)
}

/** Hosts only reachable at home or through a private tunnel, where plain http is common. Judged without a DNS lookup. */
fun isPrivate(host: String): Boolean {
    val name = host.lowercase().removeSuffix(".")
    if (name == "localhost" || ('.' !in name && ':' !in name)) return true
    if (PrivateSuffixes.any { name.endsWith(it) }) return true
    val v4 = name.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 && name.count { c -> c == '.' } == 3 }
    if (v4 != null) {
        val (a, b) = v4
        return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254) ||
            (a == 100 && b in 64..127)
    }
    return ':' in name && (name == "::1" || name.startsWith("fc") || name.startsWith("fd") || name.startsWith("fe80"))
}

private val PrivateSuffixes = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain", ".fritz.box", ".ts.net")
