package app.aroma.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalTonalFill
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
    val fill = AromaTheme.tonalFill
    Row(
        modifier =
            modifier
                .height(TouchTarget)
                .drawBehind {
                    val height = IconCircle.toPx()
                    drawRoundRect(fill, Offset(0f, (size.height - height) / 2), Size(size.width, height), CornerRadius(height / 2))
                },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalTonalFill provides Color.Transparent) {
            IconButton(R.drawable.ic_remove, stringResource(R.string.action_decrease), onDecrease, enabled = canDecrease)
            Box(Modifier.widthIn(min = ValueWidth), contentAlignment = Alignment.Center) {
                RollingText(label, style = AromaTheme.type.label.tabular())
            }
            IconButton(R.drawable.ic_add, stringResource(R.string.action_increase), onIncrease)
        }
    }
}

private val ValueWidth = 64.dp
