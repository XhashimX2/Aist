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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.ui.theme.CUSTOM_HIGHLIGHT_COLOR_ID
import com.example.ui.theme.HighlightPaletteColor
import com.example.ui.theme.highlightSwatch
import com.example.ui.theme.LocalReaderColors

/**
 * Compact bar shown below the top bar when Highlight Mode is active (normal reading mode).
 */
@Composable
fun HighlightModeBar(
    strings: AppStrings,
    activeColorId: Int,
    activeCustomColorArgb: Long,
    canUndo: Boolean,
    onSelectColor: (Int, Long?) -> Unit,
    onUndo: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    var showCustomColorPicker by remember { mutableStateOf(false) }
    if (showCustomColorPicker) {
        CustomHighlightColorDialog(
            strings = strings,
            initialColorArgb = activeCustomColorArgb,
            onDismiss = { showCustomColorPicker = false },
            onApply = { argb ->
                showCustomColorPicker = false
                onSelectColor(CUSTOM_HIGHLIGHT_COLOR_ID, argb)
            }
        )
    }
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
                            .clickable { onSelectColor(pal.id, null) }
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
                CustomHighlightSwatch(
                    selected = activeColorId == CUSTOM_HIGHLIGHT_COLOR_ID,
                    customColorArgb = activeCustomColorArgb,
                    contentDescription = strings.customHighlightColor,
                    onClick = { showCustomColorPicker = true }
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.testTag("undo_highlight_button")
                ) {
                    Icon(
                        Icons.Outlined.Undo,
                        contentDescription = strings.undoHighlight,
                        tint = if (canUndo) colors.textSecondary else colors.textDim.copy(alpha = 0.35f),
                        modifier = Modifier.size(19.dp)
                    )
                }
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
    canUndo: Boolean,
    onSelectColor: (Int, Long?) -> Unit,
    onUndo: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    var showCustomColorPicker by remember { mutableStateOf(false) }
    if (showCustomColorPicker) {
        CustomHighlightColorDialog(
            strings = strings,
            initialColorArgb = highlight.customColorArgb ?: 0xFFF3C969,
            onDismiss = { showCustomColorPicker = false },
            onApply = { argb ->
                showCustomColorPicker = false
                onSelectColor(CUSTOM_HIGHLIGHT_COLOR_ID, argb)
            }
        )
    }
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
                            .clickable { onSelectColor(pal.id, null) }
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
                CustomHighlightSwatch(
                    selected = highlight.colorId == CUSTOM_HIGHLIGHT_COLOR_ID,
                    customColorArgb = highlight.customColorArgb ?: 0xFFF3C969,
                    contentDescription = strings.customHighlightColor,
                    onClick = { showCustomColorPicker = true }
                )
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.testTag("popover_undo_highlight_button")
                ) {
                    Icon(
                        Icons.Outlined.Undo,
                        contentDescription = strings.undoHighlight,
                        tint = if (canUndo) colors.textSecondary else colors.textDim.copy(alpha = 0.35f),
                        modifier = Modifier.size(19.dp)
                    )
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
    activeCustomColorArgb: Long,
    canUndo: Boolean,
    onToggleHighlightMode: () -> Unit,
    onUndo: () -> Unit,
    onCycleColor: () -> Unit,
    onExitFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalReaderColors.current
    val swatch = highlightSwatch(activeColorId, activeCustomColorArgb)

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
                    tint = if (highlightModeEnabled) colors.textBright else colors.textSecondary,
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
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.testTag("fs_undo_highlight_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Undo,
                    contentDescription = strings.undoHighlight,
                    tint = if (canUndo) colors.textSecondary else colors.textDim.copy(alpha = 0.35f),
                    modifier = Modifier.size(19.dp)
                )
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


@Composable
private fun CustomHighlightSwatch(
    selected: Boolean,
    customColorArgb: Long,
    contentDescription: String,
    onClick: () -> Unit
) {
    val colors = LocalReaderColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("hl_custom_swatch")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(if (selected) 26.dp else 20.dp)
                .clip(CircleShape)
                .background(Color(customColorArgb))
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) colors.textBright else colors.borderStrong,
                    shape = CircleShape
                )
        ) {
            Icon(
                Icons.Outlined.Add,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun CustomHighlightColorDialog(
    strings: AppStrings,
    initialColorArgb: Long,
    onDismiss: () -> Unit,
    onApply: (Long) -> Unit
) {
    val colors = LocalReaderColors.current
    var red by remember(initialColorArgb) {
        mutableFloatStateOf(((initialColorArgb shr 16) and 0xFF).toFloat())
    }
    var green by remember(initialColorArgb) {
        mutableFloatStateOf(((initialColorArgb shr 8) and 0xFF).toFloat())
    }
    var blue by remember(initialColorArgb) {
        mutableFloatStateOf((initialColorArgb and 0xFF).toFloat())
    }
    var hex by remember(initialColorArgb) {
        mutableStateOf(String.format("%06X", initialColorArgb and 0xFFFFFF))
    }

    fun currentArgb(): Long =
        0xFF000000L or (red.toInt().toLong() shl 16) or
            (green.toInt().toLong() shl 8) or blue.toInt().toLong()

    fun syncHex() {
        hex = String.format("%06X", currentArgb() and 0xFFFFFF)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = { Text(strings.customHighlightColor, color = colors.textBright) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(currentArgb()))
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(8.dp))
                )
                Text("R ${red.toInt()}", color = colors.textSecondary, fontSize = 12.sp)
                Slider(
                    value = red,
                    onValueChange = { red = it; syncHex() },
                    valueRange = 0f..255f
                )
                Text("G ${green.toInt()}", color = colors.textSecondary, fontSize = 12.sp)
                Slider(
                    value = green,
                    onValueChange = { green = it; syncHex() },
                    valueRange = 0f..255f
                )
                Text("B ${blue.toInt()}", color = colors.textSecondary, fontSize = 12.sp)
                Slider(
                    value = blue,
                    onValueChange = { blue = it; syncHex() },
                    valueRange = 0f..255f
                )
                OutlinedTextField(
                    value = hex,
                    onValueChange = { input ->
                        val cleaned = input.removePrefix("#").filter {
                            it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
                        }.take(6)
                        hex = cleaned
                        if (cleaned.length == 6) {
                            val value = cleaned.toLong(16)
                            red = ((value shr 16) and 0xFF).toFloat()
                            green = ((value shr 8) and 0xFF).toFloat()
                            blue = (value and 0xFF).toFloat()
                        }
                    },
                    label = { Text("HEX") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(currentArgb()) }) {
                Text(strings.applyColor)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}
