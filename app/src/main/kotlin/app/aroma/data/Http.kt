package app.aroma.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response
import java.io.IOException

/**
 * Executes on the IO dispatcher and closes the response after [read].
 * Cancelling the coroutine also cancels the call, even mid-body, and never surfaces as [IOException].
 */
suspend fun <T> Call.await(read: (Response) -> T): T =
    coroutineScope {
        // Blocking OkHttp calls ignore coroutine cancellation, so cancel the call itself.
        val watch = launch { awaitCancellation() }
        watch.invokeOnCompletion { cancel() }
        try {
            withContext(Dispatchers.IO) { execute().use(read) }
        } catch (error: IOException) {
            ensureActive()
            throw error
        } finally {
            watch.cancel()
        }
    }
