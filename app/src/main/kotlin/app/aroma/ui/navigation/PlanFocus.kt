package app.aroma.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate

/** Day for the plan to show when opened from elsewhere, such as Home's week; cleared once shown. */
@Stable
class PlanFocus {
    var day by mutableStateOf<LocalDate?>(null)
}
