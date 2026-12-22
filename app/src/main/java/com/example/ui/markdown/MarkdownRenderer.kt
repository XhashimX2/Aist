package com.example.ui.markdown

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.TextHighlightEntity
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalReaderColors

@Composable
fun MarkdownRenderer(
    markdown: String,
    section: String, // "text" or "thought"
    messageIsArabic: Boolean,
    fontFamily: FontFamily,
    fontSizeSp: Int,
    smartCollapseCode: Boolean,
    highlights: List<TextHighlightEntity>,
    highlightModeEnabled: Boolean,
    activeHighlightColorId: Int,
    activeHighlightCustomColorArgb: Long = 0xFFF3C969,
    onCreateHighlight: (section: String, blockIndex: Int, start: Int, end: Int, plain: String, plainOffsetBase: Int) -> Unit,
    onHighlightTapped: (TextHighlightEntity) -> Unit,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    val highlightsByBlock = remember(highlights, section) {
        highlights.filter { it.section == section }.groupBy { it.blockIndex }
    }
    val baseSize = fontSizeSp.sp
    val lineHeight = (fontSizeSp * 1.62f).sp
    val mathFg = if (colors.isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
    val inlineCodeFg = colors.textBright

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            val blockHighlights = highlightsByBlock[block.blockIndex].orEmpty()
            when (block) {
                is MdBlock.Heading -> {
                    val isRtl = BiDiUtils.isRtlText(block.rawText)
                    val scale = when (block.level) {
                        1 -> 1.38f
                        2 -> 1.24f
                        3 -> 1.14f
                        4 -> 1.07f
                        else -> 1.02f
                    }
                    val annotated = remember(block.rawText, colors.isDark, fontSizeSp) {
                        MarkdownParser.buildInlineAnnotatedString(
                            raw = block.rawText,
                            linkColor = colors.textLink,
                            inlineCodeBg = colors.bgInlineCode,
                            inlineCodeFg = inlineCodeFg,
                            mathFg = mathFg,
                            monoFamily = JetBrainsMonoFontFamily,
                            baseFontSize = (fontSizeSp * scale).sp
                        )
                    }
                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    ) {
                        Column(modifier = Modifier.padding(top = if (block.level <= 2) 6.dp else 3.dp)) {
                            HighlightableTextBlock(
                                text = annotated,
                                style = TextStyle(
                                    color = colors.textBright,
                                    fontFamily = fontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = (fontSizeSp * scale).sp,
                                    lineHeight = (fontSizeSp * scale * 1.35f).sp,
                                    textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                                ),
                                highlights = blockHighlights,
                                highlightModeEnabled = highlightModeEnabled,
                                activeHighlightColorId = activeHighlightColorId,
                                activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                onCreateHighlight = { s, e, p -> onCreateHighlight(section, block.blockIndex, s, e, p, 0) },
                                onHighlightTapped = onHighlightTapped,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (block.level <= 2) {
                                Spacer(Modifier.height(4.dp))
                                HorizontalDivider(color = colors.borderMain, thickness = 1.dp)
                            }
                        }
                    }
                }

                is MdBlock.Paragraph -> {
                    val isRtl = BiDiUtils.isRtlText(block.rawText)
                    val annotated = remember(block.rawText, colors.isDark, fontSizeSp) {
                        MarkdownParser.buildInlineAnnotatedString(
                            raw = block.rawText,
                            linkColor = colors.textLink,
                            inlineCodeBg = colors.bgInlineCode,
                            inlineCodeFg = inlineCodeFg,
                            mathFg = mathFg,
                            monoFamily = JetBrainsMonoFontFamily,
                            baseFontSize = baseSize
                        )
                    }
                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    ) {
                        HighlightableTextBlock(
                            text = annotated,
                            style = TextStyle(
                                color = colors.textPrimary,
                                fontFamily = fontFamily,
                                fontSize = baseSize,
                                lineHeight = lineHeight,
                                textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                            ),
                            highlights = blockHighlights,
                            highlightModeEnabled = highlightModeEnabled,
                            activeHighlightColorId = activeHighlightColorId,
                            activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                            onCreateHighlight = { s, e, p -> onCreateHighlight(section, block.blockIndex, s, e, p, 0) },
                            onHighlightTapped = onHighlightTapped,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                is MdBlock.ListBlock -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        block.items.forEachIndexed { idx, item ->
                            val isRtl = BiDiUtils.isRtlText(item.rawText)
                            val itemHighlights = blockHighlights // share blockIndex highlights cleanly
                            val subStart = idx * 1000
                            val annotated = remember(item.rawText, colors.isDark, fontSizeSp) {
                                MarkdownParser.buildInlineAnnotatedString(
                                    raw = item.rawText,
                                    linkColor = colors.textLink,
                                    inlineCodeBg = colors.bgInlineCode,
                                    inlineCodeFg = inlineCodeFg,
                                    mathFg = mathFg,
                                    monoFamily = JetBrainsMonoFontFamily,
                                    baseFontSize = baseSize
                                )
                            }
                            val perItemHighlights = remember(itemHighlights, subStart) {
                                itemHighlights.filter { it.startOffset in subStart until (subStart + 1000) }
                                    .map { it.copy(startOffset = it.startOffset - subStart, endOffset = it.endOffset - subStart) }
                            }
                            CompositionLocalProvider(
                                LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = (item.indentLevel * 16).dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = item.marker,
                                        color = colors.textSecondary,
                                        fontFamily = fontFamily,
                                        fontSize = baseSize,
                                        lineHeight = lineHeight,
                                        modifier = Modifier.width(if (block.ordered) 26.dp else 18.dp)
                                    )
                                    HighlightableTextBlock(
                                        text = annotated,
                                        style = TextStyle(
                                            color = colors.textPrimary,
                                            fontFamily = fontFamily,
                                            fontSize = baseSize,
                                            lineHeight = lineHeight,
                                            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                                        ),
                                        highlights = perItemHighlights,
                                        highlightModeEnabled = highlightModeEnabled,
                                        activeHighlightColorId = activeHighlightColorId,
                                        activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                        onCreateHighlight = { s, e, p ->
                                            // Map list item offset into stable range within blockIndex
                                            onCreateHighlight(section, block.blockIndex, subStart + s, subStart + e, p, subStart)
                                        },
                                        onHighlightTapped = { mapped ->
                                            val orig = blockHighlights.firstOrNull { it.id == mapped.id } ?: mapped
                                            onHighlightTapped(orig)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                is MdBlock.Blockquote -> {
                    val joined = block.lines.joinToString("\n")
                    val isRtl = BiDiUtils.isRtlText(joined)
                    val annotated = remember(joined, colors.isDark, fontSizeSp) {
                        MarkdownParser.buildInlineAnnotatedString(
                            raw = joined,
                            linkColor = colors.textLink,
                            inlineCodeBg = colors.bgInlineCode,
                            inlineCodeFg = inlineCodeFg,
                            mathFg = mathFg,
                            monoFamily = JetBrainsMonoFontFamily,
                            baseFontSize = baseSize
                        )
                    }
                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.bgBlockquote)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(24.dp)
                                    .background(colors.borderStrong)
                            )
                            HighlightableTextBlock(
                                text = annotated,
                                style = TextStyle(
                                    color = colors.textSecondary,
                                    fontFamily = fontFamily,
                                    fontStyle = FontStyle.Normal,
                                    fontSize = baseSize,
                                    lineHeight = lineHeight,
                                    textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                                ),
                                highlights = blockHighlights,
                                highlightModeEnabled = highlightModeEnabled,
                                activeHighlightColorId = activeHighlightColorId,
                                activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                onCreateHighlight = { s, e, p -> onCreateHighlight(section, block.blockIndex, s, e, p, 0) },
                                onHighlightTapped = onHighlightTapped,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                is MdBlock.Alert -> {
                    val accent = when (block.kind) {
                        "TIP" -> Color(0xFF3DDB85)
                        "WARNING" -> Color(0xFFF59E0B)
                        "CAUTION" -> Color(0xFFEF4444)
                        "IMPORTANT" -> Color(0xFFA855F7)
                        else -> colors.textLink
                    }
                    val body = block.bodyLines.joinToString("\n")
                    val isRtl = BiDiUtils.isRtlText(body)
                    Surface(
                        color = accent.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = block.kind,
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                            if (body.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                val annotated = remember(body, colors.isDark, fontSizeSp) {
                                    MarkdownParser.buildInlineAnnotatedString(
                                        raw = body,
                                        linkColor = colors.textLink,
                                        inlineCodeBg = colors.bgInlineCode,
                                        inlineCodeFg = inlineCodeFg,
                                        mathFg = mathFg,
                                        monoFamily = JetBrainsMonoFontFamily,
                                        baseFontSize = baseSize
                                    )
                                }
                                CompositionLocalProvider(
                                    LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                                ) {
                                    HighlightableTextBlock(
                                        text = annotated,
                                        style = TextStyle(
                                            color = colors.textPrimary,
                                            fontFamily = fontFamily,
                                            fontSize = baseSize,
                                            lineHeight = lineHeight,
                                            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                                        ),
                                        highlights = blockHighlights,
                                        highlightModeEnabled = highlightModeEnabled,
                                        activeHighlightColorId = activeHighlightColorId,
                                        activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                        onCreateHighlight = { s, e, p -> onCreateHighlight(section, block.blockIndex, s, e, p, 0) },
                                        onHighlightTapped = onHighlightTapped,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                is MdBlock.CodeBlock -> {
                    val startCollapsed = smartCollapseCode && !messageIsArabic
                    CodeBlockCard(
                        lang = block.lang.ifBlank { "code" },
                        code = block.code,
                        initiallyCollapsed = startCollapsed,
                        fontSizeSp = (fontSizeSp - 1).coerceAtLeast(10),
                        onCopy = { onCopyCode(block.code) },
                        highlights = blockHighlights,
                        highlightModeEnabled = highlightModeEnabled,
                        activeHighlightColorId = activeHighlightColorId,
                        activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                        onCreateHighlight = { s, e, plain ->
                            onCreateHighlight(section, block.blockIndex, s, e, plain, 0)
                        },
                        onHighlightTapped = onHighlightTapped
                    )
                }

                is MdBlock.MathBlock -> {
                    Surface(
                        color = colors.bgCode,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, colors.borderMain),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            HighlightableTextBlock(
                                text = AnnotatedString(block.tex),
                                style = TextStyle(
                                    color = mathFg,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = (fontSizeSp - 0.5f).sp
                                ),
                                highlights = blockHighlights,
                                highlightModeEnabled = highlightModeEnabled,
                                activeHighlightColorId = activeHighlightColorId,
                                activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                onCreateHighlight = { s, e, plain ->
                                    onCreateHighlight(section, block.blockIndex, s, e, plain, 0)
                                },
                                onHighlightTapped = onHighlightTapped
                            )
                        }
                    }
                }

                is MdBlock.Table -> {
                    Surface(
                        color = colors.bgSurface,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, colors.borderMain),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            Row(modifier = Modifier.background(colors.bgSurfaceHigh)) {
                                block.headers.forEachIndexed { cIdx, h ->
                                    val subStart = cIdx * 10000
                                    val annotated = remember(h, colors.isDark, fontSizeSp) {
                                        MarkdownParser.buildInlineAnnotatedString(
                                            raw = h,
                                            linkColor = colors.textLink,
                                            inlineCodeBg = colors.bgInlineCode,
                                            inlineCodeFg = inlineCodeFg,
                                            mathFg = mathFg,
                                            monoFamily = JetBrainsMonoFontFamily,
                                            baseFontSize = (fontSizeSp - 1).coerceAtLeast(10).sp
                                        )
                                    }
                                    val cellHighlights = remember(blockHighlights, subStart) {
                                        blockHighlights.filter {
                                            it.startOffset in subStart until (subStart + 10000)
                                        }.map {
                                            it.copy(
                                                startOffset = it.startOffset - subStart,
                                                endOffset = it.endOffset - subStart
                                            )
                                        }
                                    }
                                    HighlightableTextBlock(
                                        text = annotated,
                                        style = TextStyle(
                                            color = colors.textBright,
                                            fontFamily = fontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = (fontSizeSp - 1).coerceAtLeast(10).sp
                                        ),
                                        highlights = cellHighlights,
                                        highlightModeEnabled = highlightModeEnabled,
                                        activeHighlightColorId = activeHighlightColorId,
                                        activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                        onCreateHighlight = { s, e, plain ->
                                            onCreateHighlight(
                                                section,
                                                block.blockIndex,
                                                subStart + s,
                                                subStart + e,
                                                plain,
                                                subStart
                                            )
                                        },
                                        onHighlightTapped = { mapped ->
                                            val orig = blockHighlights.firstOrNull { it.id == mapped.id } ?: mapped
                                            onHighlightTapped(orig)
                                        },
                                        modifier = Modifier
                                            .width(128.dp)
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = colors.borderStrong, thickness = 1.dp)
                            block.rows.forEachIndexed { rIdx, row ->
                                Row(
                                    modifier = Modifier.background(
                                        if (rIdx % 2 == 1) colors.bgHover else Color.Transparent
                                    )
                                ) {
                                    block.headers.indices.forEach { cIdx ->
                                        val cell = row.getOrNull(cIdx).orEmpty()
                                        val subStart = ((rIdx + 1) * block.headers.size + cIdx) * 10000
                                        val annotated = remember(cell, colors.isDark, fontSizeSp) {
                                            MarkdownParser.buildInlineAnnotatedString(
                                                raw = cell,
                                                linkColor = colors.textLink,
                                                inlineCodeBg = colors.bgInlineCode,
                                                inlineCodeFg = inlineCodeFg,
                                                mathFg = mathFg,
                                                monoFamily = JetBrainsMonoFontFamily,
                                                baseFontSize = (fontSizeSp - 1).coerceAtLeast(10).sp
                                            )
                                        }
                                        val cellHighlights = remember(blockHighlights, subStart) {
                                            blockHighlights.filter {
                                                it.startOffset in subStart until (subStart + 10000)
                                            }.map {
                                                it.copy(
                                                    startOffset = it.startOffset - subStart,
                                                    endOffset = it.endOffset - subStart
                                                )
                                            }
                                        }
                                        HighlightableTextBlock(
                                            text = annotated,
                                            style = TextStyle(
                                                color = colors.textPrimary,
                                                fontFamily = fontFamily,
                                                fontSize = (fontSizeSp - 1).coerceAtLeast(10).sp
                                            ),
                                            highlights = cellHighlights,
                                            highlightModeEnabled = highlightModeEnabled,
                                            activeHighlightColorId = activeHighlightColorId,
                                            activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                            onCreateHighlight = { s, e, plain ->
                                                onCreateHighlight(
                                                    section,
                                                    block.blockIndex,
                                                    subStart + s,
                                                    subStart + e,
                                                    plain,
                                                    subStart
                                                )
                                            },
                                            onHighlightTapped = { mapped ->
                                                val orig = blockHighlights.firstOrNull { it.id == mapped.id } ?: mapped
                                                onHighlightTapped(orig)
                                            },
                                            modifier = Modifier
                                                .width(128.dp)
                                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                                if (rIdx < block.rows.lastIndex) {
                                    HorizontalDivider(color = colors.borderMain, thickness = 0.5.dp)
                                }
                            }
                        }
                    }
                }

                is MdBlock.HorizontalRule -> {
                    HorizontalDivider(
                        color = colors.borderStrong,
                        thickness = 1.dp,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun CodeBlockCard(
    lang: String,
    code: String,
    initiallyCollapsed: Boolean,
    fontSizeSp: Int,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    highlights: List<TextHighlightEntity> = emptyList(),
    highlightModeEnabled: Boolean = false,
    activeHighlightColorId: Int = 1,
    activeHighlightCustomColorArgb: Long = 0xFFF3C969,
    onCreateHighlight: (start: Int, end: Int, plain: String) -> Unit = { _, _, _ -> },
    onHighlightTapped: (TextHighlightEntity) -> Unit = {}
) {
    val colors = LocalReaderColors.current
    var collapsed by remember(code, initiallyCollapsed) { mutableStateOf(initiallyCollapsed) }
    val lineCount = remember(code) { code.count { it == '\n' } + 1 }
    val highlighted = remember(code, colors.isDark) { highlightCodeSyntax(code, colors.isDark) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            color = colors.bgCode,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, colors.borderMain),
            modifier = modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurfaceHigh)
                        .clickable { collapsed = !collapsed }
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$lang  •  $lineCount lines",
                        color = colors.textSecondary,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.testTag("copy_code_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy code",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = { collapsed = !collapsed },
                        modifier = Modifier.testTag("toggle_code_button")
                    ) {
                        Icon(
                            imageVector = if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                            contentDescription = if (collapsed) "Expand code" else "Collapse code",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                AnimatedVisibility(visible = !collapsed) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        HighlightableTextBlock(
                            text = highlighted,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * 1.48f).sp,
                                color = colors.textPrimary
                            ),
                            highlights = highlights,
                            highlightModeEnabled = highlightModeEnabled,
                            activeHighlightColorId = activeHighlightColorId,
                            activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                            onCreateHighlight = onCreateHighlight,
                            onHighlightTapped = onHighlightTapped
                        )
                    }
                }
            }
        }
    }
}

private val codeKeywords = Regex(
    "\\b(val|var|fun|class|object|interface|return|if|else|when|for|while|do|try|catch|finally|import|package|" +
        "def|from|as|async|await|yield|lambda|None|True|False|null|true|false|const|let|function|export|" +
        "public|private|protected|static|final|void|int|float|double|string|boolean|SELECT|FROM|WHERE|INSERT|UPDATE|DELETE)\\b"
)
private val codeStrings = Regex("(\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')")
private val codeComments = Regex("(//[^\\n]*|#[^\\n]*)")
private val codeNumbers = Regex("\\b\\d+(?:\\.\\d+)?\\b")

private fun highlightCodeSyntax(code: String, isDark: Boolean): AnnotatedString = buildAnnotatedString {
    append(code)
    val kwColor = if (isDark) Color(0xFFFCFCFC) else Color(0xFF000000)
    val strColor = if (isDark) Color(0xFFA8A8A8) else Color(0xFF525252)
    val cmtColor = if (isDark) Color(0xFF6F6F6F) else Color(0xFF9A9A9A)
    val numColor = if (isDark) Color(0xFFA8A8A8) else Color(0xFF525252)

    codeNumbers.findAll(code).forEach {
        addStyle(SpanStyle(color = numColor), it.range.first, it.range.last + 1)
    }
    codeKeywords.findAll(code).forEach {
        addStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
    }
    codeStrings.findAll(code).forEach {
        addStyle(SpanStyle(color = strColor), it.range.first, it.range.last + 1)
    }
    codeComments.findAll(code).forEach {
        addStyle(SpanStyle(color = cmtColor, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
    }
}
