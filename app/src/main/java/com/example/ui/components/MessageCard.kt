package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.MessageTagEntity
import com.example.data.db.TextHighlightEntity
import com.example.data.model.ChatMessage
import com.example.ui.i18n.AppStrings
import com.example.ui.markdown.BiDiUtils
import com.example.ui.markdown.CodeBlockCard
import com.example.ui.markdown.MarkdownRenderer
import com.example.ui.theme.LocalReaderColors
import com.example.ui.theme.TagColorsMap

@Composable
fun MessageCard(
    strings: AppStrings,
    message: ChatMessage,
    fontFamily: FontFamily,
    fontSizeSp: Int,
    showThoughts: Boolean,
    autoExpandThoughts: Boolean,
    smartCollapseCode: Boolean,
    isPinned: Boolean,
    tags: List<MessageTagEntity>,
    highlights: List<TextHighlightEntity>,
    highlightModeEnabled: Boolean,
    activeHighlightColorId: Int,
    activeHighlightCustomColorArgb: Long = 0xFFF3C969,
    editMode: Boolean,
    isSelected: Boolean,
    isFlashing: Boolean,
    isFullscreen: Boolean,
    onCreateHighlight: (section: String, blockIndex: Int, start: Int, end: Int, plain: String, plainOffsetBase: Int) -> Unit,
    onHighlightTapped: (TextHighlightEntity) -> Unit,
    onCopy: (String) -> Unit,
    onMoreClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onToggleTag: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    val uriHandler = LocalUriHandler.current
    val isUser = message.role == "user"
    val msgIsArabic = remember(message.text) { BiDiUtils.isMostlyArabic(message.text) }
    var thoughtsExpanded by remember(message.index, autoExpandThoughts) { mutableStateOf(autoExpandThoughts) }

    val baseBg = when {
        isFlashing -> colors.msgFlash
        isUser -> colors.msgUserBg
        else -> Color.Transparent
    }
    val bgColor by animateColorAsState(baseBg, label = "msg_bg")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bgColor)
            .padding(
                horizontal = if (isFullscreen) 18.dp else 14.dp,
                vertical = if (isFullscreen) 10.dp else 12.dp
            )
    ) {
        // Header row (kept super quiet in fullscreen)
        if (!isFullscreen) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (editMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        colors = CheckboxDefaults.colors(checkedColor = colors.textBright, uncheckedColor = colors.textDim)
                    )
                }
                Text(
                    text = if (isUser) strings.userRole else strings.modelRole,
                    color = if (isUser) colors.textBright else colors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "#${message.index + 1}",
                    color = colors.textDim,
                    fontSize = 11.sp
                )
                if (isPinned) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Outlined.PushPin,
                        contentDescription = strings.pinnedMessages,
                        tint = colors.textLink,
                        modifier = Modifier.size(13.dp)
                    )
                }
                if (message.modelUsed.isNotBlank() && !isUser) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = message.modelUsed,
                        color = colors.textDim,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { onCopy(message.text) },
                    modifier = Modifier.testTag("copy_msg_${message.index}")
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = strings.copyContent, tint = colors.textDim, modifier = Modifier.size(17.dp))
                }
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.testTag("more_msg_${message.index}")
                ) {
                    Icon(Icons.Outlined.MoreHoriz, contentDescription = "Message actions", tint = colors.textDim, modifier = Modifier.size(20.dp))
                }
            }

            // Secondary compact meta line
            val metaParts = buildList {
                if (message.createTime.isNotBlank()) add(BiDiUtils.formatTimestamp(message.createTime))
                if (message.inputTokens > 0) add("In ${BiDiUtils.formatCompactTokens(message.inputTokens)}")
                if (message.thoughtTokens > 0) add("Think ${BiDiUtils.formatCompactTokens(message.thoughtTokens)}")
                if (message.textTokens > 0) add("Out ${BiDiUtils.formatCompactTokens(message.textTokens)}")
                else if (message.tokens > 0 && message.thoughtTokens == 0) add("${BiDiUtils.formatCompactTokens(message.tokens)} tok")
                if (message.cachedTokens > 0) add("Cache ${BiDiUtils.formatCompactTokens(message.cachedTokens)}")
                if (message.latencyMs > 0) add(String.format(java.util.Locale.US, "%.1fs", message.latencyMs / 1000.0))
                if (message.finishReason.isNotBlank() && message.finishReason != "STOP") add(message.finishReason)
            }
            if (metaParts.isNotEmpty() || message.hiddenContextApplied || message.uploadedImageCount > 0 || tags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" • "),
                            color = colors.textDim,
                            fontSize = 10.sp
                        )
                    }
                    if (message.hiddenContextApplied) {
                        Surface(
                            color = colors.bgSurfaceHigh,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, colors.borderMain)
                        ) {
                            Text("Meta", color = colors.textSecondary, fontSize = 9.5.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                    if (message.uploadedImageCount > 0) {
                        Surface(
                            color = colors.bgSurfaceHigh,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, colors.borderMain)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Image, null, tint = colors.textSecondary, modifier = Modifier.size(11.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    "${message.uploadedImageCount} ${strings.cmImagesUploaded}",
                                    color = colors.textSecondary,
                                    fontSize = 9.5.sp
                                )
                            }
                        }
                    }
                    tags.forEach { t ->
                        val tc = TagColorsMap[t.tag] ?: colors.textSecondary
                        Surface(
                            onClick = { onToggleTag(t.tag) },
                            color = tc.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, tc.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = t.tag.uppercase(),
                                color = tc,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        } else {
            // Minimal subtle role marker inside true fullscreen
            Text(
                text = if (isUser) "● ${strings.userRole} #${message.index + 1}" else "○ ${strings.modelRole} #${message.index + 1}",
                color = colors.textDim.copy(alpha = 0.7f),
                fontSize = 10.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }

        // Collapsible Thoughts block
        if (showThoughts && message.thought.isNotBlank()) {
            Surface(
                color = colors.bgSurfaceHigh.copy(alpha = 0.65f),
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, colors.borderMain),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { thoughtsExpanded = !thoughtsExpanded }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, null, tint = colors.textSecondary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (message.thoughtTokens > 0) "${strings.thoughts} (${BiDiUtils.formatCompactTokens(message.thoughtTokens)})" else strings.thoughts,
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (thoughtsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = strings.thoughts,
                            tint = colors.textDim,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    AnimatedVisibility(visible = thoughtsExpanded) {
                        Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                            HorizontalDivider(color = colors.borderMain, modifier = Modifier.padding(bottom = 8.dp))
                            MarkdownRenderer(
                                markdown = message.thought,
                                section = "thought",
                                messageIsArabic = BiDiUtils.isMostlyArabic(message.thought),
                                fontFamily = fontFamily,
                                fontSizeSp = (fontSizeSp - 1).coerceAtLeast(10),
                                smartCollapseCode = smartCollapseCode,
                                highlights = highlights,
                                highlightModeEnabled = highlightModeEnabled,
                                activeHighlightColorId = activeHighlightColorId,
                                activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                                onCreateHighlight = onCreateHighlight,
                                onHighlightTapped = onHighlightTapped,
                                onCopyCode = onCopy
                            )
                        }
                    }
                }
            }
        }

        // Message body Markdown with rounded persistent study highlights
        if (message.text.isNotBlank()) {
            MarkdownRenderer(
                markdown = message.text,
                section = "text",
                messageIsArabic = msgIsArabic,
                fontFamily = fontFamily,
                fontSizeSp = fontSizeSp,
                smartCollapseCode = smartCollapseCode,
                highlights = highlights,
                highlightModeEnabled = highlightModeEnabled,
                activeHighlightColorId = activeHighlightColorId,
                activeHighlightCustomColorArgb = activeHighlightCustomColorArgb,
                onCreateHighlight = onCreateHighlight,
                onHighlightTapped = onHighlightTapped,
                onCopyCode = onCopy
            )
        }

        // Gemini Code Execution tool outputs
        if (message.toolCodes.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                message.toolCodes.forEach { tc ->
                    CodeBlockCard(
                        lang = tc.name + if (tc.lang.isNotBlank()) " (${tc.lang})" else "",
                        code = tc.code,
                        initiallyCollapsed = false,
                        fontSizeSp = (fontSizeSp - 1).coerceAtLeast(10),
                        onCopy = { onCopy(tc.code) }
                    )
                }
            }
        }

        // Grounding Search Sources & Queries
        message.grounding?.let { g ->
            if (g.queries.isNotEmpty() || g.sources.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = colors.bgSurface,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, colors.borderMain),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (g.queries.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Outlined.Search, null, tint = colors.textDim, modifier = Modifier.size(14.dp))
                                g.queries.forEach { q ->
                                    Surface(color = colors.bgSurfaceHigh, shape = RoundedCornerShape(6.dp)) {
                                        Text(q, color = colors.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                    }
                                }
                            }
                        }
                        if (g.sources.isNotEmpty()) {
                            Text(strings.cmSources, color = colors.textDim, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                g.sources.forEach { src ->
                                    Surface(
                                        onClick = {
                                            try { uriHandler.openUri(src.uri) } catch (_: Exception) {}
                                        },
                                        color = colors.bgSurfaceHigh,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, colors.borderMain)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Outlined.Link, null, tint = colors.textLink, modifier = Modifier.size(13.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(src.title, color = colors.textLink, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // URL Context metadata
        if (message.urlContext.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                message.urlContext.forEach { uc ->
                    Surface(
                        color = colors.bgSurfaceHigh,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, colors.borderMain)
                    ) {
                        Text(
                            text = "${uc.url.substringAfter("://").take(28)} (${uc.status.ifBlank { "OK" }})",
                            color = colors.textSecondary,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider(color = colors.borderMain.copy(alpha = if (isFullscreen) 0.35f else 0.7f), thickness = 0.6.dp)
}
