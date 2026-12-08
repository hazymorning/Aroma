package app.aroma.feature.recipes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.CookbookCover
import app.aroma.data.repository.CookbookRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** Every cookbook with its cover, for the cookbooks page; null until they are read. */
class CookbooksViewModel(cookbooks: CookbookRepository) : ViewModel() {
    val covers: StateFlow<List<CookbookCover>?> =
        cookbooks.covers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), null)

    private companion object {
        /** Keeps reading through a turn of the device. */
        const val STOP_AFTER_MILLIS = 5_000L
    }
}
