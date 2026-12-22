package com.example.ui.markdown

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.example.data.db.TextHighlightEntity
import com.example.ui.theme.highlightBorder
import com.example.ui.theme.highlightFill
import com.example.ui.theme.LocalReaderColors
import kotlin.math.max
import kotlin.math.min

/**
 * Custom text renderer with rounded-pill study highlights and zero OS SelectionContainer/ActionMode interference.
 * Works identically inside normal reader and true immersive fullscreen.
 *
 * When highlightModeEnabled is true:
 * - Long-press any word -> instant haptic tick + rounded highlight preview; release to commit that word.
 * - Long-press and drag across words -> live rounded highlight preview across the full range; release to commit.
 * Tapping an existing highlight (in any mode) calls onHighlightTapped to show the in-app color/delete strip.
 */
@Composable
fun HighlightableTextBlock(
    text: AnnotatedString,
    style: TextStyle,
    highlights: List<TextHighlightEntity>,
    highlightModeEnabled: Boolean,
    activeHighlightColorId: Int,
    activeHighlightCustomColorArgb: Long = 0xFFF3C969,
    onCreateHighlight: (startOffset: Int, endOffset: Int, plainText: String) -> Unit,
    onHighlightTapped: (highlight: TextHighlightEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    val uriHandler = LocalUriHandler.current
    val haptics = LocalHapticFeedback.current

    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    var dragStartOffset by remember { mutableStateOf<Int?>(null) }
    var dragEndOffset by remember { mutableStateOf<Int?>(null) }

    val latestText by rememberUpdatedState(text)
    val latestHighlights by rememberUpdatedState(highlights)
    val latestHighlightMode by rememberUpdatedState(highlightModeEnabled)
    val latestActiveColor by rememberUpdatedState(activeHighlightColorId)
    val latestActiveCustomColor by rememberUpdatedState(activeHighlightCustomColorArgb)
    val latestOnCreate by rememberUpdatedState(onCreateHighlight)
    val latestOnTap by rememberUpdatedState(onHighlightTapped)

    val plain = text.text

    val gestureModifier = Modifier
        .pointerInput(Unit) {
            detectTapGestures { pos ->
                val layout = layoutResult ?: return@detectTapGestures
                val offset = layout.getOffsetForPosition(pos).coerceIn(0, latestText.length)
                // 1) Check if tap hit an existing highlight (highest priority for quick color/delete)
                val hitHighlight = latestHighlights.firstOrNull { h ->
                    val lo = h.startOffset.coerceIn(0, latestText.length)
                    val hi = h.endOffset.coerceIn(0, latestText.length)
                    hi > lo && offset in lo..hi && isPointInRange(layout, pos, lo, hi)
                }
                if (hitHighlight != null) {
                    latestOnTap(hitHighlight)
                    return@detectTapGestures
                }
                // 2) Otherwise open clicked URL link if any
                val urlAnn = latestText.getStringAnnotations(tag = "URL", start = offset, end = offset).firstOrNull()
                if (urlAnn != null) {
                    try {
                        uriHandler.openUri(urlAnn.item)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        .pointerInput(latestHighlightMode) {
            if (!latestHighlightMode) return@pointerInput
            detectDragGesturesAfterLongPress(
                onDragStart = { startPos ->
                    val layout = layoutResult ?: return@detectDragGesturesAfterLongPress
                    val rawOffset = layout.getOffsetForPosition(startPos).coerceIn(0, latestText.length)
                    val (wStart, wEnd) = wordBoundsAt(latestText.text, rawOffset)
                    if (wEnd > wStart) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        dragStartOffset = wStart
                        dragEndOffset = wEnd
                    }
                },
                onDrag = { change, _ ->
                    val layout = layoutResult ?: return@detectDragGesturesAfterLongPress
                    val s = dragStartOffset ?: return@detectDragGesturesAfterLongPress
                    change.consume()
                    val curOffset = layout.getOffsetForPosition(change.position).coerceIn(0, latestText.length)
                    val (wStart, wEnd) = wordBoundsAt(latestText.text, curOffset)
                    dragEndOffset = if (curOffset >= s) wEnd else wStart
                },
                onDragEnd = {
                    val s = dragStartOffset
                    val e = dragEndOffset
                    dragStartOffset = null
                    dragEndOffset = null
                    if (s != null && e != null) {
                        val lo = min(s, e).coerceIn(0, latestText.length)
                        val hi = max(s, e).coerceIn(0, latestText.length)
                        if (hi > lo) {
                            // Expand to full word boundaries on both ends for clean visual pills
                            val (fullStart, _) = wordBoundsAt(latestText.text, lo)
                            val (_, fullEnd) = wordBoundsAt(latestText.text, (hi - 1).coerceAtLeast(lo))
                            val finalLo = min(lo, fullStart)
                            val finalHi = max(hi, fullEnd)
                            latestOnCreate(finalLo, finalHi, latestText.text)
                        }
                    }
                },
                onDragCancel = {
                    dragStartOffset = null
                    dragEndOffset = null
                }
            )
        }

    BasicText(
        text = text,
        style = style,
        onTextLayout = { layoutResult = it },
        modifier = modifier
            .drawWithContent {
                drawContent()
                val layout = layoutResult ?: return@drawWithContent
                val maxLen = plain.length
                if (maxLen == 0) return@drawWithContent

                // Saved persistent highlights
                for (h in highlights) {
                    val lo = h.startOffset.coerceIn(0, maxLen)
                    val hi = h.endOffset.coerceIn(0, maxLen)
                    if (hi <= lo) continue
                    drawRoundedHighlightRange(
                        layout = layout,
                        start = lo,
                        end = hi,
                        fillColor = highlightFill(h.colorId, h.customColorArgb, colors.isDark),
                        borderColor = null
                    )
                }

                // Active live drag preview pill
                val ds = dragStartOffset
                val de = dragEndOffset
                if (ds != null && de != null) {
                    val lo = min(ds, de).coerceIn(0, maxLen)
                    val hi = max(ds, de).coerceIn(0, maxLen)
                    if (hi > lo) {
                        drawRoundedHighlightRange(
                            layout = layout,
                            start = lo,
                            end = hi,
                            fillColor = highlightFill(
                                latestActiveColor,
                                latestActiveCustomColor.takeIf { latestActiveColor == 6 },
                                colors.isDark
                            ),
                            borderColor = highlightBorder(
                                latestActiveColor,
                                latestActiveCustomColor.takeIf { latestActiveColor == 6 },
                                colors.isDark
                            )
                        )
                    }
                }
            }
            .then(gestureModifier)
    )
}

private fun isPointInRange(layout: TextLayoutResult, pos: Offset, start: Int, end: Int): Boolean {
    val lineRects = computeMergedLineRects(layout, start, end)
    val slop = 6f
    return lineRects.any { rect ->
        pos.x >= rect.left - slop && pos.x <= rect.right + slop &&
            pos.y >= rect.top - slop && pos.y <= rect.bottom + slop
    }
}

private fun wordBoundsAt(text: String, offset: Int): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    var idx = offset.coerceIn(0, text.lastIndex)
    // If tapping on whitespace, peek one char left
    if (text[idx].isWhitespace() && idx > 0 && !text[idx - 1].isWhitespace()) {
        idx -= 1
    }
    if (text[idx].isWhitespace()) {
        return idx to (idx + 1).coerceAtMost(text.length)
    }
    var s = idx
    while (s > 0 && !isWordBoundaryChar(text[s - 1])) s--
    var e = idx
    while (e < text.length && !isWordBoundaryChar(text[e])) e++
    return s to e
}

private fun isWordBoundaryChar(ch: Char): Boolean =
    ch.isWhitespace() || ch in ".,;:!?()[]{}\"'«»“”‘’—–|/\\<>"

private fun DrawScope.drawRoundedHighlightRange(
    layout: TextLayoutResult,
    start: Int,
    end: Int,
    fillColor: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color?
) {
    val padH = 3.5.dp.toPx()
    val padV = 1.dp.toPx()
    val radius = 6.dp.toPx()
    val corner = CornerRadius(radius, radius)
    val lineRects = computeMergedLineRects(layout, start, end)
    for (r in lineRects) {
        val left = (r.left - padH).coerceAtLeast(0f)
        val top = r.top - padV
        val width = (r.right - r.left + padH * 2f).coerceAtLeast(4f)
        val height = (r.bottom - r.top + padV * 2f).coerceAtLeast(8f)
        drawRoundRect(
            color = fillColor,
            topLeft = Offset(left, top),
            size = Size(width, height),
            cornerRadius = corner
        )
        if (borderColor != null) {
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(left, top),
                size = Size(width, height),
                cornerRadius = corner,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2.dp.toPx())
            )
        }
    }
}

/**
 * Merges character bounding boxes per visual line so both LTR English and RTL Arabic
 * multi-line selections produce smooth, continuous rounded pills without vertical gaps.
 */
private fun computeMergedLineRects(layout: TextLayoutResult, start: Int, end: Int): List<Rect> {
    val maxIdx = (layout.layoutInput.text.length - 1).coerceAtLeast(0)
    val lo = start.coerceIn(0, maxIdx)
    val hi = (end - 1).coerceIn(lo, maxIdx)
    if (layout.layoutInput.text.isEmpty()) return emptyList()

    val startLine = layout.getLineForOffset(lo)
    val endLine = layout.getLineForOffset(hi)
    val rects = mutableListOf<Rect>()

    for (line in startLine..endLine) {
        val lineTop = layout.getLineTop(line)
        val lineBottom = layout.getLineBottom(line)
        val lineStartOff = layout.getLineStart(line)
        val lineEndOff = (layout.getLineEnd(line, visibleEnd = true) - 1).coerceAtLeast(lineStartOff)
        val segStart = max(lo, lineStartOff)
        val segEnd = min(hi, lineEndOff)
        if (segEnd < segStart) continue

        var minLeft = Float.MAX_VALUE
        var maxRight = Float.MIN_VALUE
        for (off in segStart..segEnd) {
            val box = try {
                layout.getBoundingBox(off)
            } catch (_: Exception) {
                null
            } ?: continue
            if (box.width > 0f || segStart == segEnd) {
                if (box.left < minLeft) minLeft = box.left
                if (box.right > maxRight) maxRight = box.right
            }
        }
        if (minLeft < maxRight) {
            rects.add(Rect(minLeft, lineTop, maxRight, lineBottom))
        }
    }
    return rects
}
