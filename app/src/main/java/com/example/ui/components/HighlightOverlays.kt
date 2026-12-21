package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.TextHighlightEntity
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.HighlightPaletteColor
import com.example.ui.theme.LocalReaderColors

/**
 * Compact bar shown below the top bar when Highlight Mode is active (normal reading mode).
 */
@Composable
fun HighlightModeBar(
    strings: AppStrings,
    activeColorId: Int,
    onSelectColor: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    Surface(
        color = colors.bgSurfaceHigh,
        border = BorderStroke(1.dp, colors.borderStrong),
        shape = RoundedCornerShape(0.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HighlightPaletteColor.entries.forEach { pal ->
                    val selected = pal.id == activeColorId
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onSelectColor(pal.id) }
                            .testTag("hl_swatch_${pal.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (selected) 26.dp else 20.dp)
                                .clip(CircleShape)
                                .background(pal.swatch)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) colors.textBright else Color.Transparent,
                                    shape = CircleShape
                                )
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.testTag("close_highlight_mode_button")) {
                    Icon(Icons.Outlined.Close, contentDescription = strings.close, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
            Text(
                text = strings.highlightHint,
                color = colors.textDim,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)
            )
        }
    }
}

/**
 * In-app floating overlay strip when user taps an existing highlight.
 * Zero Android ActionMode/SelectionContainer — keeps true immersive fullscreen undisturbed.
 */
@Composable
fun HighlightActionPopover(
    strings: AppStrings,
    highlight: TextHighlightEntity,
    onSelectColor: (Int) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    Surface(
        color = colors.bgSurfaceHigh.copy(alpha = 0.96f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.borderStrong),
        shadowElevation = 8.dp,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (highlight.selectedText.isNotBlank()) {
                Text(
                    text = "“${highlight.selectedText}”",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                HighlightPaletteColor.entries.forEach { pal ->
                    val selected = pal.id == highlight.colorId
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onSelectColor(pal.id) }
                            .testTag("popover_hl_color_${pal.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (selected) 24.dp else 18.dp)
                                .clip(CircleShape)
                                .background(pal.swatch)
                                .border(
                                    width = if (selected) 2.5.dp else 0.dp,
                                    color = if (selected) colors.textBright else Color.Transparent,
                                    shape = CircleShape
                                )
                        )
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("popover_hl_delete_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = strings.removeHighlight,
                        tint = colors.danger,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("popover_hl_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = strings.close,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Ultra-minimal translucent corner pill shown inside True Full-Immersion Fullscreen.
 * Lets the user toggle Highlight Mode, switch calm colors, or exit fullscreen without bringing back OS bars.
 */
@Composable
fun FullscreenCornerPill(
    strings: AppStrings,
    highlightModeEnabled: Boolean,
    activeColorId: Int,
    onToggleHighlightMode: () -> Unit,
    onCycleColor: () -> Unit,
    onExitFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    val swatch = HighlightPaletteColor.fromId(activeColorId).swatch

    Surface(
        color = colors.bgTopbar.copy(alpha = 0.58f),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, colors.borderStrong.copy(alpha = 0.5f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 2.dp)
        ) {
            IconButton(
                onClick = onToggleHighlightMode,
                modifier = Modifier.testTag("fs_toggle_highlight_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.BorderColor,
                    contentDescription = strings.highlightMode,
                    tint = if (highlightModeEnabled) swatch else colors.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            if (highlightModeEnabled) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCycleColor)
                        .testTag("fs_cycle_color_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(1.5.dp, colors.textBright.copy(alpha = 0.7f), CircleShape)
                    )
                }
            }
            IconButton(
                onClick = onExitFullscreen,
                modifier = Modifier.testTag("fs_exit_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.FullscreenExit,
                    contentDescription = strings.exitFullscreen,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
