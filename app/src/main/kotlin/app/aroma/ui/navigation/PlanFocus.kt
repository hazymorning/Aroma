package app.aroma.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate

/**
 * What the plan shows as it comes into view: the [day] asked for from elsewhere, such as Home's week, cleared once
 * shown, and whether the week's past days are open, which lasts while the plan is visited and ends on another tab.
 */
@Stable
class PlanFocus {
    var day by mutableStateOf<LocalDate?>(null)
    var pastOpen by mutableStateOf(false)
}
