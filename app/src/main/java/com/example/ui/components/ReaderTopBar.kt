package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Toc
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.highlightSwatch
import com.example.ui.theme.LocalReaderColors

@Composable
fun ReaderTopBar(
    strings: AppStrings,
    title: String,
    subtitle: String,
    hasActiveChat: Boolean,
    isDark: Boolean,
    highlightModeEnabled: Boolean,
    activeHighlightColorId: Int,
    activeHighlightCustomColorArgb: Long = 0xFFF3C969,
    onOpenStartDrawer: () -> Unit,
    onOpenEndDrawer: () -> Unit,
    onTitleClick: () -> Unit,
    onToggleHighlightMode: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onToggleSelectMode: () -> Unit,
    onExportMarkdown: () -> Unit,
    onShareMarkdown: () -> Unit,
    onToggleTheme: () -> Unit,
    onToggleLanguage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHub: () -> Unit
) {
    val colors = LocalReaderColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val activeSwatch = highlightSwatch(activeHighlightColorId, activeHighlightCustomColorArgb)

    Surface(
        color = colors.bgTopbar,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenStartDrawer,
                    modifier = Modifier.testTag("open_chats_drawer_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Menu,
                        contentDescription = strings.chats,
                        tint = colors.textPrimary
                    )
                }

                // Tappable center title (display-only rename when chat is active)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = hasActiveChat, onClick = onTitleClick)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("topbar_chat_title")
                ) {
                    Text(
                        text = title.ifBlank { strings.appTitle },
                        color = colors.textBright,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            color = colors.textDim,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (hasActiveChat) {
                    // Study Highlight Mode toggle with active color dot
                    Surface(
                        color = if (highlightModeEnabled) activeSwatch.copy(alpha = 0.22f) else colors.bgTopbar,
                        shape = RoundedCornerShape(10.dp),
                        border = if (highlightModeEnabled) BorderStroke(1.dp, activeSwatch.copy(alpha = 0.7f)) else null
                    ) {
                        IconButton(
                            onClick = onToggleHighlightMode,
                            modifier = Modifier.testTag("toggle_highlight_mode_button")
                        ) {
                            Box(contentAlignment = Alignment.BottomEnd) {
                                Icon(
                                    imageVector = Icons.Outlined.BorderColor,
                                    contentDescription = strings.highlightMode,
                                    tint = if (highlightModeEnabled) colors.textBright else colors.textSecondary,
                                    modifier = Modifier.size(21.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(activeSwatch)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onEnterFullscreen,
                        modifier = Modifier.testTag("fullscreen_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fullscreen,
                            contentDescription = strings.fullscreen,
                            tint = colors.textSecondary
                        )
                    }

                    IconButton(
                        onClick = onOpenEndDrawer,
                        modifier = Modifier.testTag("open_index_drawer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Toc,
                            contentDescription = strings.messageIndex,
                            tint = colors.textSecondary
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("topbar_overflow_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = strings.settings,
                            tint = colors.textSecondary
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = colors.bgSurfaceHigh
                    ) {
                        if (hasActiveChat) {
                            DropdownMenuItem(
                                text = { Text(strings.selectMode, color = colors.textPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.SelectAll, null, tint = colors.textSecondary) },
                                onClick = { menuExpanded = false; onToggleSelectMode() }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.exportMd, color = colors.textPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.SaveAlt, null, tint = colors.textSecondary) },
                                onClick = { menuExpanded = false; onExportMarkdown() }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.shareMd, color = colors.textPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.IosShare, null, tint = colors.textSecondary) },
                                onClick = { menuExpanded = false; onShareMarkdown() }
                            )
                            HorizontalDivider(color = colors.borderMain)
                        }
                        DropdownMenuItem(
                            text = { Text("${strings.tagsHub} / ${strings.highlightsHub}", color = colors.textPrimary) },
                            leadingIcon = { Icon(Icons.Outlined.BorderColor, null, tint = colors.textSecondary) },
                            onClick = { menuExpanded = false; onOpenHub() }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.toggleTheme, color = colors.textPrimary) },
                            leadingIcon = {
                                Icon(
                                    if (isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                    null,
                                    tint = colors.textSecondary
                                )
                            },
                            onClick = { menuExpanded = false; onToggleTheme() }
                        )
                        DropdownMenuItem(
                            text = { Text(if (strings.isArabic) "English (LTR)" else "العربية (RTL)", color = colors.textPrimary) },
                            leadingIcon = { Icon(Icons.Outlined.Translate, null, tint = colors.textSecondary) },
                            onClick = { menuExpanded = false; onToggleLanguage() }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.settings, color = colors.textPrimary) },
                            leadingIcon = { Icon(Icons.Outlined.Settings, null, tint = colors.textSecondary) },
                            onClick = { menuExpanded = false; onOpenSettings() }
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.borderMain, thickness = 1.dp)
        }
    }
}
