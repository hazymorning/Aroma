package app.aroma.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.tabular

@Composable
fun Stepper(
    label: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    canDecrease: Boolean,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val ticking = { step: () -> Unit ->
        {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            step()
        }
    }
    Row(
        modifier = modifier.height(TouchTarget).surface(CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            R.drawable.ic_remove,
            stringResource(R.string.action_decrease),
            ticking(onDecrease),
            place = IconButtonPlace.Surface,
            enabled = canDecrease,
            repeats = true,
        )
        Box(Modifier.weight(1f, fill = false).widthIn(min = ValueWidth), contentAlignment = Alignment.Center) {
            RollingText(
                text = label,
                style =
                    AromaTheme.type.label
                        .tabular()
                        .copy(fontWeight = FontWeight.SemiBold),
            )
        }
        IconButton(
            R.drawable.ic_add,
            stringResource(R.string.action_increase),
            ticking(onIncrease),
            place = IconButtonPlace.Surface,
            repeats = true,
        )
    }
}

private val ValueWidth = 56.dp
