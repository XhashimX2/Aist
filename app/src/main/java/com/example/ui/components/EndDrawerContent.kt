package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.MessageTagEntity
import com.example.data.db.PinnedMessageEntity
import com.example.data.db.TextHighlightEntity
import com.example.data.model.ChatMessage
import com.example.ui.i18n.AppStrings
import com.example.ui.markdown.BiDiUtils
import com.example.ui.theme.highlightSwatch
import com.example.ui.theme.LocalReaderColors
import com.example.ui.theme.TagColorsMap

@Composable
fun EndDrawerContent(
    strings: AppStrings,
    messages: List<ChatMessage>,
    totalTokens: Int,
    pins: List<PinnedMessageEntity>,
    tags: List<MessageTagEntity>,
    highlights: List<TextHighlightEntity>,
    indexFilter: String,
    editMode: Boolean,
    selectedIndices: Set<Int>,
    onChangeIndexFilter: (String) -> Unit,
    onJumpToMessage: (Int) -> Unit,
    onToggleSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    val tagsByMsg = remember(tags) { tags.groupBy { it.msgIndex } }
    val tagCounts = remember(tags) {
        tags.groupBy { it.tag }.mapValues { it.value.size }.toSortedMap()
    }
    val highlightsByMsg = remember(highlights) { highlights.groupBy { it.msgIndex } }
    val filteredMsgs = remember(messages, indexFilter) {
        when (indexFilter) {
            "user" -> messages.filter { it.role == "user" }
            "model" -> messages.filter { it.role == "model" }
            else -> messages
        }
    }

    Column(
        modifier = modifier
            .width(292.dp)
            .fillMaxHeight()
            .background(colors.bgSidebar)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = strings.messageIndex,
                color = colors.textBright,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${messages.size} ${strings.messages} • ${BiDiUtils.formatCompactTokens(totalTokens)} ${strings.tokens}",
                color = colors.textDim,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "all" to strings.indexAll,
                    "user" to strings.indexQuestions,
                    "model" to strings.indexAnswers
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = indexFilter == key,
                        onClick = { onChangeIndexFilter(key) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = colors.bgSurface,
                            labelColor = colors.textSecondary,
                            selectedContainerColor = colors.bgActive,
                            selectedLabelColor = colors.textBright
                        ),
                        border = FilterChipDefaults.filterChipBorder(true, indexFilter == key, borderColor = colors.borderMain),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        // Tag counts strip in this chat
        if (tagCounts.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tagCounts.forEach { (letter, cnt) ->
                    val tc = TagColorsMap[letter] ?: colors.textSecondary
                    val firstMsg = tags.firstOrNull { it.tag == letter }?.msgIndex
                    Surface(
                        color = tc.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, tc.copy(alpha = 0.5f)),
                        onClick = { if (firstMsg != null) onJumpToMessage(firstMsg) }
                    ) {
                        Text(
                            text = "${letter.uppercase()} $cnt",
                            color = tc,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // Pinned messages section
        if (pins.isNotEmpty()) {
            HorizontalDivider(color = colors.borderMain, thickness = 1.dp)
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.PushPin, null, tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("${strings.pinnedMessages} (${pins.size})", color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            pins.forEach { pin ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onJumpToMessage(pin.msgIndex) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "#${pin.msgIndex + 1}",
                        color = colors.textLink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(34.dp)
                    )
                    Text(
                        text = pin.preview.replace("\n", " ").trim().ifBlank { pin.role },
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        HorizontalDivider(color = colors.borderMain, thickness = 1.dp)

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(filteredMsgs, key = { it.index }) { msg ->
                val msgTags = tagsByMsg[msg.index].orEmpty()
                val msgHighlights = highlightsByMsg[msg.index].orEmpty()
                val preview = msg.text.replace(Regex("\\s+"), " ").trim().take(72)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (editMode) onToggleSelect(msg.index) else onJumpToMessage(msg.index)
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (editMode) {
                        Checkbox(
                            checked = msg.index in selectedIndices,
                            onCheckedChange = { onToggleSelect(msg.index) },
                            colors = CheckboxDefaults.colors(checkedColor = colors.textBright, uncheckedColor = colors.textDim)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "#${msg.index + 1} ${if (msg.role == "user") "User" else "Model"}",
                                color = if (msg.role == "user") colors.textBright else colors.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            msgTags.forEach { t ->
                                val tc = TagColorsMap[t.tag] ?: colors.textDim
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(tc)
                                )
                            }
                            if (msgHighlights.isNotEmpty()) {
                                val firstHighlight = msgHighlights.first()
                                val hc = highlightSwatch(firstHighlight.colorId, firstHighlight.customColorArgb)
                                Surface(
                                    color = hc.copy(alpha = 0.25f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = "${msgHighlights.size}",
                                        color = hc,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            if (msg.tokens > 0) {
                                Text(
                                    text = BiDiUtils.formatCompactTokens(msg.tokens),
                                    color = colors.textDim,
                                    fontSize = 10.sp
                                )
                            }
                        }
                        if (preview.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = preview,
                                color = colors.textDim,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                HorizontalDivider(color = colors.borderMain.copy(alpha = 0.4f), thickness = 0.5.dp)
            }
        }
    }
}
