package app.aroma.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.AromaSwitch
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.PageMargin

/** [onSheet] aligns text with the page margin instead of box padding; the press stays edge to edge. */
@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    description: String? = null,
    onSheet: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    SettingsRow(
        title = title,
        icon = icon,
        description = description,
        modifier =
            modifier
                .toggleable(value = checked, role = Role.Switch, onValueChange = {
                    // Same haptics as platform switches.
                    haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                    onCheckedChange(it)
                })
                .padding(horizontal = if (onSheet) PageMargin - BoxPadding else 0.dp),
        trailing = { AromaSwitch(checked = checked) },
    )
}
