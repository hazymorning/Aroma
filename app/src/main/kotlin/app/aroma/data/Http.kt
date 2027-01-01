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

suspend fun <T> Call.await(read: (Response) -> T): T = abortOnCancel(::cancel) { execute().use(read) }

fun Response.bytesUpTo(limit: Long): ByteArray? {
    val source = body.source()
    return if (source.request(limit + 1)) null else source.buffer.readByteArray()
}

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

/** Hosts that are only reachable at home or through a private tunnel, where plain http is common. */
fun isPrivate(host: String): Boolean {
    val name = host.removeSuffix(".")
    if (':' in name) return name == "::1" || PrivateV6.any(name::startsWith)
    if ('.' !in name || PrivateSuffixes.any(name::endsWith)) return true
    val numbers = name.split('.').map { it.toIntOrNull() }
    if (numbers.size != 4 || null in numbers) return false
    val (first, second) = numbers.filterNotNull()
    return when (first) {
        10, 127 -> true
        172 -> second in 16..31
        192 -> second == 168
        169 -> second == 254
        100 -> second in 64..127
        else -> false
    }
}

private val PrivateV6 = listOf("fc", "fd", "fe80")

private val PrivateSuffixes = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain", ".fritz.box", ".ts.net")
