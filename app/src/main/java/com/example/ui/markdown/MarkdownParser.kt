package com.example.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

sealed class MdBlock {
    abstract val blockIndex: Int

    data class Heading(override val blockIndex: Int, val level: Int, val rawText: String) : MdBlock()
    data class Paragraph(override val blockIndex: Int, val rawText: String) : MdBlock()
    data class CodeBlock(override val blockIndex: Int, val lang: String, val code: String) : MdBlock()
    data class MathBlock(override val blockIndex: Int, val tex: String) : MdBlock()
    data class HorizontalRule(override val blockIndex: Int) : MdBlock()
    data class Table(override val blockIndex: Int, val headers: List<String>, val rows: List<List<String>>) : MdBlock()
    data class Blockquote(override val blockIndex: Int, val lines: List<String>) : MdBlock()
    data class Alert(override val blockIndex: Int, val kind: String, val bodyLines: List<String>) : MdBlock()
    data class ListBlock(override val blockIndex: Int, val ordered: Boolean, val items: List<MdListItem>) : MdBlock()
}

data class MdListItem(
    val marker: String,
    val rawText: String,
    val indentLevel: Int
)

object MarkdownParser {
    private val fenceOpenRegex = Regex("^\\s*(`{3,}|~{3,})\\s*([^\\s`]*)\\s*$")
    private val headingRegex = Regex("^(#{1,6})\\s+(.*)$")
    private val hrRegex = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val alertStartRegex = Regex("^\\s*>\\s*\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]\\s*$", RegexOption.IGNORE_CASE)
    private val unorderedListRegex = Regex("^(\\s*)([-*+])\\s+(.*)$")
    private val orderedListRegex = Regex("^(\\s*)(\\d+[.)])\\s+(.*)$")
    private val tableSepRegex = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

    fun parse(markdown: String): List<MdBlock> {
        if (markdown.isEmpty()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val blocks = mutableListOf<MdBlock>()
        var i = 0
        var blockIdx = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Fenced code block
            val fenceMatch = fenceOpenRegex.matchEntire(line)
            if (fenceMatch != null) {
                val fenceChars = fenceMatch.groupValues[1]
                val fenceChar = fenceChars[0]
                val fenceLen = fenceChars.length
                val lang = fenceMatch.groupValues[2].trim().lowercase()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size) {
                    val closeLine = lines[i].trim()
                    if (closeLine.length >= fenceLen && closeLine.all { it == fenceChar }) {
                        i++
                        break
                    }
                    codeLines.add(lines[i])
                    i++
                }
                blocks.add(MdBlock.CodeBlock(blockIdx++, lang, codeLines.joinToString("\n")))
                continue
            }

            // Display math block $$ ... $$
            if (trimmed.startsWith("$$")) {
                if (trimmed.endsWith("$$") && trimmed.length > 4) {
                    blocks.add(MdBlock.MathBlock(blockIdx++, trimmed.removeSurrounding("$$").trim()))
                    i++
                    continue
                }
                val mathLines = mutableListOf<String>()
                val afterOpen = trimmed.removePrefix("$$").trim()
                if (afterOpen.isNotEmpty()) mathLines.add(afterOpen)
                i++
                while (i < lines.size) {
                    val ml = lines[i].trim()
                    if (ml.endsWith("$$")) {
                        val beforeClose = ml.removeSuffix("$$").trim()
                        if (beforeClose.isNotEmpty()) mathLines.add(beforeClose)
                        i++
                        break
                    }
                    mathLines.add(lines[i])
                    i++
                }
                blocks.add(MdBlock.MathBlock(blockIdx++, mathLines.joinToString("\n").trim()))
                continue
            }

            // Horizontal rule
            if (hrRegex.matches(line)) {
                blocks.add(MdBlock.HorizontalRule(blockIdx++))
                i++
                continue
            }

            // Heading
            val hMatch = headingRegex.matchEntire(trimmed)
            if (hMatch != null) {
                blocks.add(MdBlock.Heading(blockIdx++, hMatch.groupValues[1].length, hMatch.groupValues[2].trim()))
                i++
                continue
            }

            // GitHub Alert
            val alertMatch = alertStartRegex.matchEntire(line)
            if (alertMatch != null) {
                val kind = alertMatch.groupValues[1].uppercase()
                val body = mutableListOf<String>()
                i++
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    body.add(lines[i].trimStart().removePrefix(">").trimStart())
                    i++
                }
                blocks.add(MdBlock.Alert(blockIdx++, kind, body))
                continue
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                val qLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    qLines.add(lines[i].trimStart().removePrefix(">").trimStart())
                    i++
                }
                blocks.add(MdBlock.Blockquote(blockIdx++, qLines))
                continue
            }

            // Markdown Table
            if (line.contains("|") && i + 1 < lines.size && tableSepRegex.matches(lines[i + 1])) {
                val headers = splitTableRow(line)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].contains("|") && lines[i].trim().isNotEmpty()) {
                    rows.add(splitTableRow(lines[i]))
                    i++
                }
                blocks.add(MdBlock.Table(blockIdx++, headers, rows))
                continue
            }

            // Unordered list
            val ulMatch = unorderedListRegex.matchEntire(line)
            if (ulMatch != null) {
                val items = mutableListOf<MdListItem>()
                while (i < lines.size) {
                    val m = unorderedListRegex.matchEntire(lines[i]) ?: break
                    val indent = (m.groupValues[1].length / 2).coerceIn(0, 4)
                    val text = m.groupValues[3].trim()
                    val marker = when {
                        text.startsWith("[x] ") || text.startsWith("[X] ") -> "☑"
                        text.startsWith("[ ] ") -> "☐"
                        else -> "•"
                    }
                    val cleaned = if (marker == "☑" || marker == "☐") text.substring(4) else text
                    items.add(MdListItem(marker, cleaned, indent))
                    i++
                }
                blocks.add(MdBlock.ListBlock(blockIdx++, ordered = false, items = items))
                continue
            }

            // Ordered list
            val olMatch = orderedListRegex.matchEntire(line)
            if (olMatch != null) {
                val items = mutableListOf<MdListItem>()
                while (i < lines.size) {
                    val m = orderedListRegex.matchEntire(lines[i]) ?: break
                    val indent = (m.groupValues[1].length / 2).coerceIn(0, 4)
                    items.add(MdListItem(m.groupValues[2], m.groupValues[3].trim(), indent))
                    i++
                }
                blocks.add(MdBlock.ListBlock(blockIdx++, ordered = true, items = items))
                continue
            }

            // Paragraph (accumulate consecutive plain lines)
            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i]
                val curTrim = cur.trim()
                if (curTrim.isEmpty()) break
                if (paraLines.isNotEmpty() && (
                        fenceOpenRegex.matches(cur) ||
                            curTrim.startsWith("$$") ||
                            hrRegex.matches(cur) ||
                            headingRegex.matches(curTrim) ||
                            curTrim.startsWith(">") ||
                            unorderedListRegex.matches(cur) ||
                            orderedListRegex.matches(cur) ||
                            (cur.contains("|") && i + 1 < lines.size && tableSepRegex.matches(lines[i + 1]))
                        )
                ) break
                paraLines.add(cur)
                i++
            }
            blocks.add(MdBlock.Paragraph(blockIdx++, paraLines.joinToString("\n")))
        }
        return blocks
    }

    private fun splitTableRow(row: String): List<String> {
        var s = row.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|")) s = s.dropLast(1)
        return s.split("|").map { it.trim() }
    }

    /**
     * Converts inline Markdown (bold, italic, strikethrough, inline code, inline math, links)
     * into an AnnotatedString with stable plain-text character offsets for persistent highlights.
     */
    fun buildInlineAnnotatedString(
        raw: String,
        linkColor: Color,
        inlineCodeBg: Color,
        inlineCodeFg: Color,
        mathFg: Color,
        monoFamily: FontFamily,
        baseFontSize: TextUnit = 14.sp
    ): AnnotatedString = buildAnnotatedString {
        var i = 0
        val n = raw.length
        while (i < n) {
            val ch = raw[i]

            // Escaped character
            if (ch == '\\' && i + 1 < n && raw[i + 1] in "\\`*_{}[]()#+-.!~|$") {
                append(raw[i + 1])
                i += 2
                continue
            }

            // Inline code `...`
            if (ch == '`') {
                val end = raw.indexOf('`', i + 1)
                if (end > i + 1) {
                    val code = raw.substring(i + 1, end)
                    val startPos = length
                    append(code)
                    addStyle(
                        SpanStyle(
                            fontFamily = monoFamily,
                            fontSize = (baseFontSize.value * 0.9f).sp,
                            background = inlineCodeBg,
                            color = inlineCodeFg
                        ),
                        startPos,
                        length
                    )
                    i = end + 1
                    continue
                }
            }

            // Inline math $...$
            if (ch == '$' && i + 1 < n && raw[i + 1] != ' ' && raw[i + 1] != '$') {
                val end = raw.indexOf('$', i + 1)
                if (end > i + 1 && raw[end - 1] != ' ' && !raw.substring(i + 1, end).contains('\n')) {
                    val tex = raw.substring(i + 1, end)
                    val startPos = length
                    append(tex)
                    addStyle(
                        SpanStyle(
                            fontFamily = monoFamily,
                            fontStyle = FontStyle.Italic,
                            color = mathFg
                        ),
                        startPos,
                        length
                    )
                    i = end + 1
                    continue
                }
            }

            // Markdown link [label](url)
            if (ch == '[') {
                val closeBracket = raw.indexOf(']', i + 1)
                if (closeBracket > i + 1 && closeBracket + 1 < n && raw[closeBracket + 1] == '(') {
                    val closeParen = raw.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = raw.substring(i + 1, closeBracket)
                        val url = raw.substring(closeBracket + 2, closeParen).trim()
                        val startPos = length
                        append(label)
                        addStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline
                            ),
                            startPos,
                            length
                        )
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            addStringAnnotation("URL", url, startPos, length)
                        }
                        i = closeParen + 1
                        continue
                    }
                }
            }

            // Bold + Italic ***...***
            if (raw.startsWith("***", i)) {
                val end = raw.indexOf("***", i + 3)
                if (end > i + 3) {
                    val startPos = length
                    append(raw.substring(i + 3, end))
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic), startPos, length)
                    i = end + 3
                    continue
                }
            }

            // Bold **...** or __...__
            if (raw.startsWith("**", i) || raw.startsWith("__", i)) {
                val delim = raw.substring(i, i + 2)
                val end = raw.indexOf(delim, i + 2)
                if (end > i + 2) {
                    val inner = raw.substring(i + 2, end)
                    val startPos = length
                    append(buildInlineAnnotatedString(inner, linkColor, inlineCodeBg, inlineCodeFg, mathFg, monoFamily, baseFontSize))
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), startPos, length)
                    i = end + 2
                    continue
                }
            }

            // Strikethrough ~~...~~
            if (raw.startsWith("~~", i)) {
                val end = raw.indexOf("~~", i + 2)
                if (end > i + 2) {
                    val startPos = length
                    append(raw.substring(i + 2, end))
                    addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), startPos, length)
                    i = end + 2
                    continue
                }
            }

            // Italic *...*
            if (ch == '*' && i + 1 < n && raw[i + 1] != ' ' && raw[i + 1] != '*') {
                val end = raw.indexOf('*', i + 1)
                if (end > i + 1 && raw[end - 1] != ' ' && !raw.substring(i + 1, end).contains('\n')) {
                    val startPos = length
                    append(raw.substring(i + 1, end))
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), startPos, length)
                    i = end + 1
                    continue
                }
            }

            append(ch)
            i++
        }
    }
}
