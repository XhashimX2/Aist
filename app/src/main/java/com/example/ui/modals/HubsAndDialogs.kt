package com.example.ui.modals

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.ChatItemEntity
import com.example.data.db.ChatItemWithHighlightCount
import com.example.data.db.HighlightHubRow
import com.example.data.db.PlaylistWithCount
import com.example.data.db.TagCountRow
import com.example.data.db.TaggedMessageRow
import com.example.data.model.ChatMessage
import com.example.ui.i18n.AppStrings
import com.example.ui.markdown.BiDiUtils
import com.example.ui.theme.HighlightPaletteColor
import com.example.ui.theme.highlightFill
import com.example.ui.theme.highlightSwatch
import com.example.ui.theme.LocalReaderColors
import com.example.ui.theme.TagColorsMap

@Composable
fun TagsAndHighlightsHubModal(
    strings: AppStrings,
    initialTab: Int,
    taggedRows: List<TaggedMessageRow>,
    tagCounts: List<TagCountRow>,
    highlights: List<HighlightHubRow>,
    onJumpToChatMessage: (chatId: String, msgIndex: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    var tab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var activeTagFilter by remember { mutableStateOf<String?>(null) }
    var activeColorFilter by remember { mutableStateOf<Int?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.bgSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, colors.borderStrong),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 640.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        label = { Text("${strings.tagsHub} (${taggedRows.size})") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = colors.bgActive, selectedLabelColor = colors.textBright),
                        modifier = Modifier.height(48.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilterChip(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        label = { Text("${strings.highlightsHub} (${highlights.size})") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = colors.bgActive, selectedLabelColor = colors.textBright),
                        modifier = Modifier.height(48.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = strings.close, tint = colors.textSecondary)
                    }
                }
                HorizontalDivider(color = colors.borderMain)

                if (tab == 0) {
                    if (tagCounts.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = activeTagFilter == null,
                                onClick = { activeTagFilter = null },
                                label = { Text(strings.indexAll) },
                                modifier = Modifier.height(48.dp)
                            )
                            tagCounts.forEach { tc ->
                                val col = TagColorsMap[tc.tag] ?: colors.textSecondary
                                FilterChip(
                                    selected = activeTagFilter == tc.tag,
                                    onClick = { activeTagFilter = if (activeTagFilter == tc.tag) null else tc.tag },
                                    label = { Text("${tc.tag.uppercase()} (${tc.cnt})", color = col) },
                                    modifier = Modifier.height(48.dp)
                                )
                            }
                        }
                    }
                    val shown = if (activeTagFilter == null) taggedRows else taggedRows.filter { it.tag == activeTagFilter }
                    if (shown.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(strings.noTags, color = colors.textDim, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
                            items(shown) { row ->
                                val tc = TagColorsMap[row.tag] ?: colors.textSecondary
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToChatMessage(row.chatId, row.msgIndex) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Surface(color = tc.copy(alpha = 0.22f), shape = RoundedCornerShape(4.dp)) {
                                            Text(row.tag.uppercase(), color = tc, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                        Text(row.chatName, color = colors.textBright, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text("#${row.msgIndex + 1}", color = colors.textDim, fontSize = 11.sp)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(row.preview, color = colors.textSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                HorizontalDivider(color = colors.borderMain.copy(alpha = 0.5f))
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = activeColorFilter == null,
                            onClick = { activeColorFilter = null },
                            label = { Text(strings.indexAll) },
                            modifier = Modifier.height(48.dp)
                        )
                        HighlightPaletteColor.entries.forEach { pal ->
                            FilterChip(
                                selected = activeColorFilter == pal.id,
                                onClick = { activeColorFilter = if (activeColorFilter == pal.id) null else pal.id },
                                leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(pal.swatch)) },
                                label = { Text(if (strings.isArabic) pal.labelAr else pal.labelEn) },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                    val shown = if (activeColorFilter == null) highlights else highlights.filter { it.colorId == activeColorFilter }
                    if (shown.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(strings.noHighlights, color = colors.textDim, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
                            items(shown, key = { it.id }) { h ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToChatMessage(h.chatId, h.msgIndex) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.size(10.dp).clip(CircleShape).background(highlightSwatch(h.colorId, h.customColorArgb)))
                                        Text(h.chatName, color = colors.textBright, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text("#${h.msgIndex + 1}", color = colors.textDim, fontSize = 11.sp)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Surface(
                                        color = highlightFill(h.colorId, h.customColorArgb, colors.isDark),
                                        shape = RoundedCornerShape(7.dp)
                                    ) {
                                        Text(
                                            text = h.selectedText,
                                            color = colors.textPrimary,
                                            fontSize = 12.5.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = colors.borderMain.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RenameChatDialog(
    strings: AppStrings,
    currentName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    var text by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = { Text(strings.rename, color = colors.textBright, fontSize = 16.sp) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.bgInput,
                    unfocusedContainerColor = colors.bgInput,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(text) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.textBright, contentColor = colors.bgApp)
            ) { Text(strings.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel, color = colors.textSecondary) }
        }
    )
}

@Composable
fun PlaylistsDialog(
    strings: AppStrings,
    playlists: List<PlaylistWithCount>,
    forChatId: String?,
    loadChatPlaylistIds: suspend (String) -> Set<Int>,
    onCreate: (String, String) -> Unit,
    onDelete: (Int) -> Unit,
    onToggleMembership: (playlistId: Int, chatId: String, included: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    var newName by remember { mutableStateOf("") }
    var memberIds by remember(forChatId) { mutableStateOf<Set<Int>>(emptySet()) }

    LaunchedEffect(forChatId) {
        if (forChatId != null) memberIds = loadChatPlaylistIds(forChatId)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = { Text(strings.managePlaylists, color = colors.textBright, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text(strings.add, fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        if (newName.isNotBlank()) {
                            onCreate(newName.trim(), "#6366f1")
                            newName = ""
                        }
                    }) {
                        Icon(Icons.Outlined.Add, contentDescription = strings.add, tint = colors.textBright)
                    }
                }
                HorizontalDivider(color = colors.borderMain)
                playlists.forEach { pl ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (forChatId != null) {
                            val checked = pl.id in memberIds
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { c ->
                                    memberIds = if (c) memberIds + pl.id else memberIds - pl.id
                                    onToggleMembership(pl.id, forChatId, c)
                                },
                                colors = CheckboxDefaults.colors(checkedColor = colors.textBright)
                            )
                        }
                        Text("${pl.name} (${pl.itemCount})", color = colors.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDelete(pl.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = strings.delete, tint = colors.danger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.close, color = colors.textBright) }
        }
    )
}

@Composable
fun ChatDetailsDialog(
    strings: AppStrings,
    item: ChatItemEntity,
    onSaveUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    val uriHandler = LocalUriHandler.current
    var urlDraft by remember(item.aiStudioUrl) { mutableStateOf(item.aiStudioUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = { Text(strings.chatDetails, color = colors.textBright, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.effectiveName, color = colors.textBright, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text("Folder: ${item.subfolder}", color = colors.textSecondary, fontSize = 12.sp)
                Text("Model: ${item.model.ifBlank { "-" }}", color = colors.textSecondary, fontSize = 12.sp)
                Text("Messages: ${item.messageCount} • Tokens: ${BiDiUtils.formatCompactTokens(item.totalTokens)}", color = colors.textSecondary, fontSize = 12.sp)
                if (item.firstMsgTime.isNotBlank()) Text("First: ${BiDiUtils.formatTimestamp(item.firstMsgTime)}", color = colors.textDim, fontSize = 11.sp)
                if (item.lastMsgTime.isNotBlank()) Text("Last: ${BiDiUtils.formatTimestamp(item.lastMsgTime)}", color = colors.textDim, fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    label = { Text("AI Studio URL", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (urlDraft.startsWith("http")) {
                    TextButton(onClick = { try { uriHandler.openUri(urlDraft) } catch (_: Exception) {} }) {
                        Icon(Icons.Outlined.OpenInBrowser, null, tint = colors.textLink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.openOnWeb, color = colors.textLink)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveUrl(urlDraft); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.textBright, contentColor = colors.bgApp)
            ) { Text(strings.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.close, color = colors.textSecondary) }
        }
    )
}

@Composable
fun BranchesDialog(
    strings: AppStrings,
    chatId: String,
    loadBranches: suspend (String) -> List<ChatItemEntity>,
    onOpenChat: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    var branches by remember(chatId) { mutableStateOf<List<ChatItemEntity>>(emptyList()) }
    LaunchedEffect(chatId) { branches = loadBranches(chatId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = { Text(strings.showBranches, color = colors.textBright, fontSize = 16.sp) },
        text = {
            if (branches.isEmpty()) {
                Text(strings.noItems, color = colors.textDim)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    branches.forEach { b ->
                        Surface(
                            onClick = { onOpenChat(b.id); onDismiss() },
                            color = colors.bgSurfaceHigh,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(b.effectiveName, color = colors.textBright, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${b.subfolder} • ${b.messageCount} msg", color = colors.textDim, fontSize = 10.5.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.close, color = colors.textBright) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageActionsDialog(
    strings: AppStrings,
    message: ChatMessage,
    isPinned: Boolean,
    activeTags: Set<String>,
    rangeStartIndex: Int?,
    totalMessages: Int,
    onCopyContent: () -> Unit,
    onCopyFull: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleTag: (String) -> Unit,
    onBranchHere: () -> Unit,
    onEnterSelectMode: () -> Unit,
    onSetRangeStart: () -> Unit,
    onDeleteRangeToHere: () -> Unit,
    onDeleteThis: () -> Unit,
    onDeleteAbove: () -> Unit,
    onDeleteBelow: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    var showTagPicker by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.bgSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, colors.borderStrong),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "#${message.index + 1} • ${if (message.role == "user") strings.userRole else strings.modelRole}",
                        color = colors.textBright,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = strings.close, tint = colors.textSecondary)
                    }
                }
                HorizontalDivider(color = colors.borderMain)

                ActionRow(Icons.Outlined.ContentCopy, strings.copyContent) { onCopyContent(); onDismiss() }
                ActionRow(Icons.Outlined.ContentCopy, strings.copyFull) { onCopyFull(); onDismiss() }
                ActionRow(Icons.Outlined.PushPin, if (isPinned) strings.unpinMessage else strings.pinMessage) { onTogglePin(); onDismiss() }
                ActionRow(Icons.Outlined.BookmarkBorder, strings.tagMessage) { showTagPicker = !showTagPicker }

                if (showTagPicker) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ('a'..'z').forEach { ch ->
                            val letter = ch.toString()
                            val tc = TagColorsMap[letter] ?: colors.textSecondary
                            val active = letter in activeTags
                            Surface(
                                onClick = { onToggleTag(letter) },
                                color = if (active) tc else tc.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        letter.uppercase(),
                                        color = if (active) Color.Black else tc,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.borderMain)
                ActionRow(Icons.Outlined.AccountTree, strings.branchHere, onClick = onBranchHere)
                ActionRow(Icons.Outlined.SelectAll, strings.selectMessagesMode) { onEnterSelectMode(); onDismiss() }
                if (rangeStartIndex == null) {
                    ActionRow(Icons.Outlined.DeleteOutline, strings.rangeStart, onClick = onSetRangeStart)
                } else {
                    ActionRow(Icons.Outlined.DeleteOutline, "${strings.rangeDeleteToHere} (#${rangeStartIndex + 1}–#${message.index + 1})", danger = true, onClick = onDeleteRangeToHere)
                }
                ActionRow(Icons.Outlined.DeleteOutline, strings.deleteMessage, danger = true, onClick = onDeleteThis)
                if (message.index > 0) {
                    ActionRow(Icons.Outlined.DeleteOutline, strings.deleteAbove, danger = true, onClick = onDeleteAbove)
                }
                if (message.index < totalMessages - 1) {
                    ActionRow(Icons.Outlined.DeleteOutline, strings.deleteBelow, danger = true, onClick = onDeleteBelow)
                }
            }
        }
    }
}

@Composable
fun ChatActionsDialog(
    strings: AppStrings,
    item: ChatItemWithHighlightCount,
    onDetails: () -> Unit,
    onBranches: () -> Unit,
    onPlaylists: () -> Unit,
    onRefreshCache: () -> Unit,
    onEvictCache: () -> Unit,
    onDeleteLocal: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    val isLocal = item.itemType == "local_chat"
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = colors.bgSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, colors.borderStrong),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = item.displayName?.takeIf { it.isNotBlank() } ?: item.fileName,
                    color = colors.textBright,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
                HorizontalDivider(color = colors.borderMain)
                ActionRow(Icons.Outlined.Info, strings.chatDetails) { onDismiss(); onDetails() }
                ActionRow(Icons.Outlined.AccountTree, strings.showBranches) { onDismiss(); onBranches() }
                ActionRow(Icons.Outlined.BookmarkBorder, strings.playlistsMenu) { onDismiss(); onPlaylists() }
                if (!isLocal) {
                    ActionRow(Icons.Outlined.Cached, strings.cacheNow) { onDismiss(); onRefreshCache() }
                    if (item.isCached) {
                        ActionRow(Icons.Outlined.DeleteOutline, strings.evictCache) { onDismiss(); onEvictCache() }
                    }
                } else {
                    ActionRow(Icons.Outlined.DeleteOutline, strings.deleteLocalChat, danger = true) { onDismiss(); onDeleteLocal() }
                }
            }
        }
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalReaderColors.current
    val tint = if (danger) colors.danger else colors.textPrimary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) colors.danger else colors.textSecondary, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = tint, fontSize = 13.5.sp)
    }
}
