package app.aroma.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.NO_BREAK_SPACE

/** How to add a recipe from another app. The share menu's label stays on one line. */
@Composable
fun shareTip(): String = stringResource(R.string.share_tip, stringResource(R.string.share_import_label).replace(' ', NO_BREAK_SPACE))
