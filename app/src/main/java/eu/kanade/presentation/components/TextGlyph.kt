package eu.kanade.presentation.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult

internal data class TextGlyph(val offset: Int, val bounds: Rect)

internal fun TextLayoutResult.glyphAt(
    position: Offset,
    origin: Offset,
    selectOffset: (Int) -> Int? = { it },
): TextGlyph? {
    val text = layoutInput.text
    if (text.isEmpty()) return null
    val offset = selectOffset(getOffsetForPosition(position).coerceIn(0, text.lastIndex)) ?: return null
    return TextGlyph(offset, getBoundingBox(offset).translate(origin))
}
