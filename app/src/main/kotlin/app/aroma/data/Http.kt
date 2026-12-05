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
 * Runs [this] call and hands its response to [read], on a thread that may wait, and closes it. The
 * call stops as soon as the coroutine is cancelled, also while its answer is still being read: a
 * cancelled call throws no [IOException], only the cancellation.
 */
suspend fun <T> Call.await(read: (Response) -> T): T =
    coroutineScope {
        // OkHttp's blocking calls do not notice a cancelled coroutine; cancelling the call ends them.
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
