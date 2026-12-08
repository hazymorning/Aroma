package app.aroma.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.layeredShadow
import app.aroma.ui.theme.reach

/** Bookmark ribbon: a strip with a V notch cut into its bottom edge. */
@Immutable
object RibbonShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(
            Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width, size.height)
                lineTo(size.width / 2, size.height * (1 - NOTCH))
                lineTo(0f, size.height)
                close()
            },
        )
}

/** Notch depth as a fraction of the ribbon's height. */
private const val NOTCH = 0.2f

enum class RibbonSize(val size: DpSize) {
    Card(DpSize(12.dp, 36.dp)),
    Hero(DpSize(16.dp, 52.dp)),
}

/**
 * [hang] extends the ribbon up behind the status bar so its visible length stays the same. The ribbon casts a small
 * shadow, so it stands off the photo beneath it, whatever its colours.
 */
@Composable
fun Ribbon(
    saved: Boolean,
    modifier: Modifier = Modifier,
    size: RibbonSize = RibbonSize.Card,
    animated: Boolean = false,
    hang: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val savedLabel = stringResource(R.string.recipes_saved)
    val tap =
        if (onClick != null) {
            Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
        } else {
            Modifier
        }
    val shadow = AromaTheme.shadows.ribbon
    val strip =
        @Composable {
            Box(
                Modifier
                    .size(size.size.width, size.size.height + hang)
                    .layeredShadow(shadow, RibbonShape)
                    .background(AromaTheme.colors.accent, RibbonShape)
                    .then(tap)
                    .semantics { contentDescription = savedLabel },
            )
        }
    if (!animated) {
        if (saved) Box(modifier) { strip() }
        return
    }
    // It slides out from under the photo's top edge, so nothing shows above that.
    AnimatedVisibility(
        visible = saved,
        modifier = modifier.clipAbove(room = shadow.reach()),
        enter = slideInVertically(Motion.state()) { -it },
        exit = slideOutVertically(Motion.state()) { -it },
    ) { strip() }
}

/** Clips whatever is drawn above the top edge, and leaves [room] at the sides and below, as for a shadow. */
private fun Modifier.clipAbove(room: Dp) =
    drawWithContent {
        val reach = room.toPx()
        clipRect(left = -reach, top = 0f, right = size.width + reach, bottom = size.height + reach) {
            this@drawWithContent.drawContent()
        }
    }
