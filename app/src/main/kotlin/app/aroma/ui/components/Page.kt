package app.aroma.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import app.aroma.ui.theme.ReadingWidth

fun Modifier.pageColumn(width: Dp = ReadingWidth): Modifier = widthIn(max = width).fillMaxWidth()
