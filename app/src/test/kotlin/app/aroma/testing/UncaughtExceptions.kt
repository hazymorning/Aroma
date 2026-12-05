package app.aroma.testing

import kotlinx.coroutines.CoroutineExceptionHandler
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Collects uncaught coroutine exceptions, which would crash the app on a phone.
 * Registered in META-INF/services; [ScreenTest] fails the test on any.
 */
class UncaughtExceptions :
    AbstractCoroutineContextElement(CoroutineExceptionHandler),
    CoroutineExceptionHandler {
    override fun handleException(context: CoroutineContext, exception: Throwable) {
        if (caught.size < KEPT) caught += exception
    }

    companion object {
        val caught = CopyOnWriteArrayList<Throwable>()
        private const val KEPT = 20
    }
}
