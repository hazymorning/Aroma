package app.aroma.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import app.aroma.ui.theme.ReadingWidth

/**
 * A page's column: the window's width up to [width], centred beyond it by a parent that centres its children.
 * Every item of a page takes the same column, so heads, fields, boxes and grids share their edges.
 */
fun Modifier.pageColumn(width: Dp = ReadingWidth): Modifier = widthIn(max = width).fillMaxWidth()
