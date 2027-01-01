package app.aroma.feature.recipes

import app.aroma.core.model.CookbookCover
import app.aroma.core.model.SavedCover
import app.aroma.data.repository.CookbookRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.flow.StateFlow

class CookbooksViewModel(cookbooks: CookbookRepository) : AromaViewModel<Nothing>() {
    val covers: StateFlow<List<CookbookCover>?> = cookbooks.covers().whileShown(null)
    val saved: StateFlow<SavedCover?> = cookbooks.savedCover().whileShown(null)
}
