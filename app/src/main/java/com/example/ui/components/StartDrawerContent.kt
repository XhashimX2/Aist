package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.ChatItemWithHighlightCount
import com.example.data.db.PlaylistWithCount
import com.example.data.db.SubfolderSummary
import com.example.ui.i18n.AppStrings
import com.example.ui.markdown.BiDiUtils
import com.example.ui.theme.AccentWarn
import com.example.ui.theme.LocalReaderColors
import com.example.ui.viewmodel.FilterState

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StartDrawerContent(
    strings: AppStrings,
    items: List<ChatItemWithHighlightCount>,
    subfolders: List<SubfolderSummary>,
    playlists: List<PlaylistWithCount>,
    filter: FilterState,
    activeChatId: String?,
    rootFolderName: String,
    isScanning: Boolean,
    onSelectChat: (String) -> Unit,
    onChatLongPress: (ChatItemWithHighlightCount) -> Unit,
    onUpdateFilter: ((FilterState) -> FilterState) -> Unit,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onNewApiChat: () -> Unit,
    onOpenHub: (Int) -> Unit,
    onOpenPlaylists: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    var showFolderMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showPlaylistMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(308.dp)
            .fillMaxHeight()
            .background(colors.bgSidebar)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Brand & quick actions header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.appTitle,
                    color = colors.textBright,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = rootFolderName.ifBlank { strings.noFolderSelected },
                    color = colors.textDim,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onPickFolder,
                modifier = Modifier.testTag("drawer_pick_folder_button")
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = strings.selectFolderBtn, tint = colors.textSecondary)
            }
            IconButton(
                onClick = onRescan,
                modifier = Modifier.testTag("drawer_rescan_button")
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = strings.refresh, tint = colors.textSecondary)
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("drawer_settings_button")
            ) {
                Icon(Icons.Outlined.Settings, contentDescription = strings.settings, tint = colors.textSecondary)
            }
        }

        if (isScanning) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = colors.textBright,
                trackColor = colors.borderMain
            )
        }

        // Primary action row: New API Chat + Hubs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onNewApiChat,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, colors.borderStrong),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("new_api_chat_button")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(17.dp), tint = colors.textBright)
                Spacer(Modifier.width(6.dp))
                Text(strings.newChat, color = colors.textBright, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Surface(
                onClick = { onOpenHub(0) },
                color = colors.bgSurfaceHigh,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, colors.borderMain),
                modifier = Modifier.size(48.dp).testTag("open_tags_hub_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Label, contentDescription = strings.tagsHub, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                }
            }
            Surface(
                onClick = { onOpenHub(1) },
                color = colors.bgSurfaceHigh,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, colors.borderMain),
                modifier = Modifier.size(48.dp).testTag("open_highlights_hub_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = strings.highlightsHub, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = filter.searchQuery,
            onValueChange = { q -> onUpdateFilter { it.copy(searchQuery = q) } },
            placeholder = { Text(strings.searchPlaceholder, fontSize = 12.5.sp, color = colors.textDim) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = colors.textDim, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (filter.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onUpdateFilter { it.copy(searchQuery = "") } }) {
                        Icon(Icons.Outlined.Close, contentDescription = strings.clear, tint = colors.textDim, modifier = Modifier.size(18.dp))
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.bgInput,
                unfocusedContainerColor = colors.bgInput,
                focusedBorderColor = colors.borderStrong,
                unfocusedBorderColor = colors.borderMain,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary
            ),
            shape = RoundedCornerShape(9.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag("drawer_search_input")
        )

        if (filter.searchQuery.isNotBlank()) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = filter.searchInName,
                    onCheckedChange = { c -> onUpdateFilter { it.copy(searchInName = c) } },
                    colors = CheckboxDefaults.colors(checkedColor = colors.textBright, uncheckedColor = colors.textDim)
                )
                Text(strings.searchInNames, fontSize = 11.sp, color = colors.textSecondary)
                Spacer(Modifier.width(8.dp))
                Checkbox(
                    checked = filter.searchInContent,
                    onCheckedChange = { c -> onUpdateFilter { it.copy(searchInContent = c) } },
                    colors = CheckboxDefaults.colors(checkedColor = colors.textBright, uncheckedColor = colors.textDim)
                )
                Text(strings.searchInContent, fontSize = 11.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        // Filter dropdown chips row (Subfolder, Sort, Playlist)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                val folderLabel = when (filter.subfolder) {
                    "ALL" -> strings.allFolders
                    "ROOT" -> strings.rootFolder
                    "LOCAL" -> strings.localCopies
                    else -> filter.subfolder.substringAfterLast("/")
                }
                FilterChip(
                    selected = filter.subfolder != "ALL",
                    onClick = { showFolderMenu = true },
                    label = { Text(folderLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = colors.bgSurface,
                        labelColor = colors.textSecondary,
                        selectedContainerColor = colors.bgActive,
                        selectedLabelColor = colors.textBright
                    ),
                    border = FilterChipDefaults.filterChipBorder(true, filter.subfolder != "ALL", borderColor = colors.borderMain),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                )
                DropdownMenu(
                    expanded = showFolderMenu,
                    onDismissRequest = { showFolderMenu = false },
                    containerColor = colors.bgSurfaceHigh
                ) {
                    DropdownMenuItem(
                        text = { Text(strings.allFolders, color = colors.textPrimary) },
                        onClick = { showFolderMenu = false; onUpdateFilter { it.copy(subfolder = "ALL") } }
                    )
                    subfolders.forEach { sf ->
                        val label = when (sf.subfolder) {
                            "ROOT" -> strings.rootFolder
                            "LOCAL" -> strings.localCopies
                            else -> sf.subfolder
                        }
                        DropdownMenuItem(
                            text = { Text("$label (${sf.chatCount})", color = colors.textPrimary) },
                            onClick = { showFolderMenu = false; onUpdateFilter { it.copy(subfolder = sf.subfolder) } }
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                val sortLabel = when (filter.sort) {
                    "recent" -> strings.sortRecent
                    "last_asc" -> strings.sortLastAsc
                    "first_desc" -> strings.sortFirstDesc
                    "first_asc" -> strings.sortFirstAsc
                    "name_asc" -> strings.sortNameAsc
                    else -> strings.sortLastDesc
                }
                FilterChip(
                    selected = false,
                    onClick = { showSortMenu = true },
                    label = { Text(sortLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = colors.bgSurface,
                        labelColor = colors.textSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(true, false, borderColor = colors.borderMain),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                )
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    containerColor = colors.bgSurfaceHigh
                ) {
                    listOf(
                        "recent" to strings.sortRecent,
                        "last_desc" to strings.sortLastDesc,
                        "last_asc" to strings.sortLastAsc,
                        "first_desc" to strings.sortFirstDesc,
                        "first_asc" to strings.sortFirstAsc,
                        "name_asc" to strings.sortNameAsc
                    ).forEach { (key, lbl) ->
                        DropdownMenuItem(
                            text = { Text(lbl, color = colors.textPrimary) },
                            onClick = { showSortMenu = false; onUpdateFilter { it.copy(sort = key) } }
                        )
                    }
                }
            }
        }

        // Cache filter + playlist row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("all" to strings.allCacheStates, "cached" to strings.cachedOnly).forEach { (key, label) ->
                FilterChip(
                    selected = filter.cacheFilter == key,
                    onClick = { onUpdateFilter { it.copy(cacheFilter = key) } },
                    label = { Text(label, fontSize = 10.5.sp, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.Transparent,
                        labelColor = colors.textDim,
                        selectedContainerColor = colors.bgActive,
                        selectedLabelColor = colors.textBright
                    ),
                    border = FilterChipDefaults.filterChipBorder(true, filter.cacheFilter == key, borderColor = colors.borderMain),
                    modifier = Modifier.height(48.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(
                    onClick = { showPlaylistMenu = true },
                    modifier = Modifier.testTag("drawer_playlists_button")
                ) {
                    Icon(
                        Icons.Outlined.BookmarkBorder,
                        contentDescription = strings.playlistsMenu,
                        tint = if (filter.playlistId != null) colors.textBright else colors.textSecondary
                    )
                }
                DropdownMenu(
                    expanded = showPlaylistMenu,
                    onDismissRequest = { showPlaylistMenu = false },
                    containerColor = colors.bgSurfaceHigh
                ) {
                    DropdownMenuItem(
                        text = { Text(strings.allPlaylists, color = colors.textPrimary) },
                        onClick = { showPlaylistMenu = false; onUpdateFilter { it.copy(playlistId = null) } }
                    )
                    playlists.forEach { pl ->
                        DropdownMenuItem(
                            text = { Text("${pl.name} (${pl.itemCount})", color = colors.textPrimary) },
                            onClick = { showPlaylistMenu = false; onUpdateFilter { it.copy(playlistId = pl.id) } }
                        )
                    }
                    HorizontalDivider(color = colors.borderMain)
                    DropdownMenuItem(
                        text = { Text(strings.managePlaylists, color = colors.textLink) },
                        onClick = { showPlaylistMenu = false; onOpenPlaylists() }
                    )
                }
            }
        }

        HorizontalDivider(color = colors.borderMain, thickness = 1.dp)

        Text(
            text = "${items.size} ${strings.chats}",
            color = colors.textDim,
            fontSize = 10.5.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )

        if (items.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(strings.noItems, color = colors.textDim, fontSize = 13.sp)
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(items, key = { it.id }) { item ->
                    val isActive = item.id == activeChatId
                    val isLocal = item.itemType == "local_chat"
                    val needsUpdate = item.itemType == "chat" && item.isCached && item.sourceAvailable &&
                        (item.fileSize != item.cachedSize || kotlin.math.abs(item.mtime - item.cachedMtime) > 1500L)
                    val title = item.displayName?.takeIf { it.isNotBlank() } ?: item.fileName
                    val textColor = when {
                        isActive -> colors.textBright
                        item.isCached || isLocal -> colors.textPrimary
                        else -> colors.textDim
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isActive) colors.bgActive else Color.Transparent)
                            .combinedClickable(
                                onClick = { onSelectChat(item.id) },
                                onLongClick = { onChatLongPress(item) }
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (needsUpdate) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(AccentWarn)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = title,
                                    color = textColor,
                                    fontSize = 13.sp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    fontStyle = if (isLocal) FontStyle.Italic else FontStyle.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val subLabel = when (item.subfolder) {
                                    "ROOT" -> strings.rootFolder
                                    "LOCAL" -> "LOCAL"
                                    else -> item.subfolder.substringAfterLast("/")
                                }
                                Text(subLabel, color = colors.textDim, fontSize = 10.5.sp, maxLines = 1)
                                if (item.messageCount > 0) {
                                    Text("${item.messageCount} msg", color = colors.textDim, fontSize = 10.5.sp)
                                }
                                if (item.totalTokens > 0) {
                                    Text(BiDiUtils.formatCompactTokens(item.totalTokens) + " tok", color = colors.textDim, fontSize = 10.5.sp)
                                }
                                if (item.highlightCount > 0) {
                                    Surface(
                                        color = colors.bgActive,
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "★ ${item.highlightCount}",
                                            color = colors.textSecondary,
                                            fontSize = 9.5.sp,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.borderMain.copy(alpha = 0.45f), thickness = 0.5.dp)
                }
            }
        }
    }
}
