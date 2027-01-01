package app.aroma.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aroma.AppContainer
import app.aroma.appContainer
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSummary
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.onError
import app.aroma.data.repository.RecipeRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.time.Duration.Companion.minutes

abstract class AromaViewModel<Event> : ViewModel() {
    private val outbox = Channel<Event>(Channel.UNLIMITED)
    private val failed = Channel<AromaError>(Channel.UNLIMITED)

    val events: Flow<Event> = outbox.receiveAsFlow()
    val failures: Flow<AromaError> = failed.receiveAsFlow()

    protected fun send(event: Event) {
        outbox.trySend(event)
    }

    protected fun change(block: suspend () -> Unit): Job =
        viewModelScope.launch {
            attempt { block() }.onError { failed.trySend(it) }
        }

    protected fun <T> Flow<T>.whileShown(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), initial)

    protected fun <S> MutableStateFlow<S>.fedBy(vararg sources: Flow<*>): StateFlow<S> =
        channelFlow {
            sources.forEach { source -> launch { source.collect() } }
            collect(::send)
        }.whileShown(value)

    @OptIn(FlowPreview::class)
    protected fun <T : String?> Flow<T>.settled(): Flow<T> = debounce { if (it.isNullOrEmpty()) 0L else 150L }

    /** Searches once the typing pauses, and lists everything again as soon as the field is empty. */
    @OptIn(ExperimentalCoroutinesApi::class)
    protected fun RecipeRepository.search(text: Flow<String>, query: RecipeQuery): Flow<List<RecipeSummary>> =
        text.settled().flatMapLatest { recipes(query.copy(search = it)) }

    /** Read again every minute, so a page that stays open moves on to the next hour or day. */
    protected fun <T> everyMinute(read: () -> T): Flow<T> =
        flow {
            while (true) {
                emit(read())
                delay(1.minutes)
            }
        }.distinctUntilChanged()

    protected fun days(): Flow<LocalDate> = everyMinute { LocalDate.now() }
}

@Composable
@ReadOnlyComposable
fun appContainer(): AppContainer = LocalContext.current.appContainer

@Composable
inline fun <reified VM : ViewModel> aromaViewModel(key: String? = null, crossinline create: AppContainer.(SavedStateHandle) -> VM): VM {
    val container = appContainer()
    return viewModel(key = key) { container.create(createSavedStateHandle()) }
}
