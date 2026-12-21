package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.gemini.GeminiCatalog
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.LocalReaderColors
import com.example.ui.viewmodel.ChatModeDraftState

@Composable
fun ChatModeBar(
    strings: AppStrings,
    state: ChatModeDraftState,
    isLocalActive: Boolean,
    onUpdate: ((ChatModeDraftState) -> ChatModeDraftState) -> Unit,
    onOpenApiSettings: () -> Unit,
    onExitChatMode: () -> Unit
) {
    val colors = LocalReaderColors.current
    var showModelMenu by remember { mutableStateOf(false) }
    var showThinkMenu by remember { mutableStateOf(false) }
    var showCustomModelInput by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgTopbar)
    ) {
        // Horizontal chips strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val badgeLabel = when {
                state.isNewDraft -> strings.cmDraftNew
                isLocalActive -> strings.cmLocalActive
                else -> strings.cmDraftBranchNotice
            }
            Surface(
                color = colors.bgSurfaceHigh,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, colors.borderMain)
            ) {
                Text(badgeLabel, color = colors.textSecondary, fontSize = 10.5.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
            }

            // Model selector
            Box {
                FilterChip(
                    selected = false,
                    onClick = { showModelMenu = true },
                    label = { Text(state.modelId, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = FilterChipDefaults.filterChipColors(containerColor = colors.bgSurface, labelColor = colors.textBright),
                    border = FilterChipDefaults.filterChipBorder(true, false, borderColor = colors.borderStrong),
                    modifier = Modifier.height(48.dp)
                )
                DropdownMenu(
                    expanded = showModelMenu,
                    onDismissRequest = { showModelMenu = false },
                    containerColor = colors.bgSurfaceHigh
                ) {
                    GeminiCatalog.FREE_MODELS.forEach { m ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(m.label, color = colors.textBright, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                                    Text("${m.id} • ${m.rpm} RPM / ${m.rpd} RPD", color = colors.textDim, fontSize = 10.sp)
                                }
                            },
                            onClick = {
                                showModelMenu = false
                                showCustomModelInput = false
                                onUpdate { it.copy(modelId = m.id) }
                            }
                        )
                    }
                    HorizontalDivider(color = colors.borderMain)
                    DropdownMenuItem(
                        text = { Text(strings.customModelOption, color = colors.textLink) },
                        onClick = { showModelMenu = false; showCustomModelInput = true }
                    )
                }
            }

            // Thinking selector
            Box {
                val thinkLabel = GeminiCatalog.THINKING_MODES.firstOrNull { it.id == state.thinkingMode }?.label ?: state.thinkingMode
                FilterChip(
                    selected = state.thinkingMode != "default",
                    onClick = { showThinkMenu = true },
                    label = { Text("Think: $thinkLabel", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = colors.bgSurface,
                        labelColor = colors.textSecondary,
                        selectedContainerColor = colors.bgActive,
                        selectedLabelColor = colors.textBright
                    ),
                    border = FilterChipDefaults.filterChipBorder(true, state.thinkingMode != "default", borderColor = colors.borderMain),
                    modifier = Modifier.height(48.dp)
                )
                DropdownMenu(
                    expanded = showThinkMenu,
                    onDismissRequest = { showThinkMenu = false },
                    containerColor = colors.bgSurfaceHigh
                ) {
                    GeminiCatalog.THINKING_MODES.forEach { tm ->
                        DropdownMenuItem(
                            text = { Text(tm.label, color = colors.textPrimary) },
                            onClick = { showThinkMenu = false; onUpdate { it.copy(thinkingMode = tm.id) } }
                        )
                    }
                }
            }

            ToggleChipItem(if (state.streamEnabled) strings.cmStreamOn else strings.cmStreamOff, state.streamEnabled) {
                onUpdate { it.copy(streamEnabled = !it.streamEnabled) }
            }
            ToggleChipItem("Search", state.searchEnabled) { onUpdate { it.copy(searchEnabled = !it.searchEnabled) } }
            ToggleChipItem("URL", state.urlContextEnabled) { onUpdate { it.copy(urlContextEnabled = !it.urlContextEnabled) } }
            ToggleChipItem("Code", state.codeExecutionEnabled) { onUpdate { it.copy(codeExecutionEnabled = !it.codeExecutionEnabled) } }
            ToggleChipItem(strings.cmBtnHiddenMeta, state.hiddenMetaEnabled) { onUpdate { it.copy(hiddenMetaEnabled = !it.hiddenMetaEnabled) } }
            ToggleChipItem("Sys / Params", state.showAdvancedPanel) { onUpdate { it.copy(showAdvancedPanel = !it.showAdvancedPanel) } }

            TextButton(onClick = onOpenApiSettings, modifier = Modifier.height(48.dp)) {
                Text("Usage", color = colors.textLink, fontSize = 11.5.sp)
            }
            TextButton(onClick = onExitChatMode, modifier = Modifier.height(48.dp)) {
                Text(strings.cmBtnExit, color = colors.danger, fontSize = 11.5.sp)
            }
        }

        AnimatedVisibility(visible = showCustomModelInput) {
            OutlinedTextField(
                value = state.modelId,
                onValueChange = { id -> onUpdate { it.copy(modelId = id) } },
                label = { Text(strings.customModelOption, fontSize = 11.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.bgInput,
                    unfocusedContainerColor = colors.bgInput,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        AnimatedVisibility(visible = state.thinkingMode == "budget") {
            OutlinedTextField(
                value = state.thinkingBudget.toString(),
                onValueChange = { v -> onUpdate { it.copy(thinkingBudget = v.filter { c -> c.isDigit() }.toIntOrNull() ?: 0) } },
                label = { Text("Thinking Budget (tokens)", fontSize = 11.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.bgInput,
                    unfocusedContainerColor = colors.bgInput,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        AnimatedVisibility(visible = state.showAdvancedPanel) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = state.systemInstruction,
                    onValueChange = { s -> onUpdate { it.copy(systemInstruction = s) } },
                    label = { Text(strings.cmSysPlaceholder, fontSize = 11.sp) },
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.bgInput,
                        unfocusedContainerColor = colors.bgInput,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.temperature,
                        onValueChange = { t -> onUpdate { it.copy(temperature = t) } },
                        label = { Text("Temp", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.bgInput,
                            unfocusedContainerColor = colors.bgInput,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = if (state.maxOutputTokens > 0) state.maxOutputTokens.toString() else "",
                        onValueChange = { m -> onUpdate { it.copy(maxOutputTokens = m.filter { c -> c.isDigit() }.toIntOrNull() ?: 0) } },
                        label = { Text("Max Output", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.bgInput,
                            unfocusedContainerColor = colors.bgInput,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        HorizontalDivider(color = colors.borderMain, thickness = 1.dp)
    }
}

@Composable
private fun ToggleChipItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalReaderColors.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 11.sp, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = colors.textSecondary,
            selectedContainerColor = colors.bgActive,
            selectedLabelColor = colors.textBright
        ),
        border = FilterChipDefaults.filterChipBorder(true, selected, borderColor = if (selected) colors.borderStrong else colors.borderMain),
        modifier = Modifier.height(48.dp)
    )
}
