package com.example.ui.modals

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.SubfolderSummary
import com.example.data.model.RemoteModelInfo
import com.example.data.model.UsageSnapshot
import com.example.data.prefs.AppSettings
import com.example.ui.i18n.AppStrings
import com.example.ui.markdown.BiDiUtils
import com.example.ui.theme.AccentGreen
import com.example.ui.theme.AccentWarn
import com.example.ui.theme.AvailableFonts
import com.example.ui.theme.LocalReaderColors
import com.example.ui.theme.SampleArabic
import com.example.ui.theme.SampleEnglish
import com.example.ui.theme.fontFamilyForId

@Composable
fun SettingsModal(
    strings: AppStrings,
    initialTab: Int,
    settings: AppSettings,
    subfolders: List<SubfolderSummary>,
    usage: UsageSnapshot,
    remoteModels: List<RemoteModelInfo>,
    remoteModelsLoading: Boolean,
    remoteModelsMessage: String,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onTestApiKey: (String) -> Unit,
    onResetUsageToday: () -> Unit,
    onRefreshUsage: () -> Unit,
    backupBusy: Boolean,
    backupMessage: String,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalReaderColors.current
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 5)) }
    val tabs = listOf(
        strings.tabGeneral,
        strings.tabFonts,
        strings.tabFolder,
        strings.tabReading,
        strings.tabApiUsage,
        if (strings.isArabic) "النسخ الاحتياطي" else "Backup"
    )

    LaunchedEffect(selectedTab) {
        if (selectedTab == 4) onRefreshUsage()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.bgSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, colors.borderStrong),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp)
        ) {
            Column {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.settings,
                        color = colors.textBright,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_settings_button")) {
                        Icon(Icons.Outlined.Close, contentDescription = strings.close, tint = colors.textSecondary)
                    }
                }

                // Tabs row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tabs.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.Transparent,
                                labelColor = colors.textSecondary,
                                selectedContainerColor = colors.bgActive,
                                selectedLabelColor = colors.textBright
                            ),
                            border = FilterChipDefaults.filterChipBorder(true, selectedTab == idx, borderColor = colors.borderMain),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                HorizontalDivider(color = colors.borderMain)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (selectedTab) {
                        0 -> GeneralSettingsTab(strings, settings, onUpdateSettings)
                        1 -> FontsSettingsTab(strings, settings, onUpdateSettings)
                        2 -> FolderSettingsTab(strings, settings, subfolders, onPickFolder, onRescan)
                        3 -> ReadingSettingsTab(strings, settings, onUpdateSettings)
                        4 -> ApiUsageSettingsTab(
                            strings = strings,
                            settings = settings,
                            usage = usage,
                            remoteModels = remoteModels,
                            remoteModelsLoading = remoteModelsLoading,
                            remoteModelsMessage = remoteModelsMessage,
                            onUpdateSettings = onUpdateSettings,
                            onTestApiKey = onTestApiKey,
                            onResetUsageToday = onResetUsageToday
                        )
                        5 -> BackupSettingsTab(
                            strings = strings,
                            backupBusy = backupBusy,
                            backupMessage = backupMessage,
                            onExportBackup = onExportBackup,
                            onImportBackup = onImportBackup
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneralSettingsTab(
    strings: AppStrings,
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    val colors = LocalReaderColors.current
    Text(if (strings.isArabic) "اللغة" else "Language", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("en" to "English (LTR)", "ar" to "العربية (RTL)").forEach { (code, lbl) ->
            FilterChip(
                selected = settings.language == code,
                onClick = { onUpdateSettings { it.copy(language = code) } },
                label = { Text(lbl) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.bgActive,
                    selectedLabelColor = colors.textBright,
                    labelColor = colors.textSecondary
                ),
                modifier = Modifier.height(48.dp)
            )
        }
    }

    Text(if (strings.isArabic) "المظهر" else "Theme", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("dark" to (if (strings.isArabic) "داكن" else "Dark"), "light" to (if (strings.isArabic) "فاتح" else "Light")).forEach { (code, lbl) ->
            FilterChip(
                selected = settings.theme == code,
                onClick = { onUpdateSettings { it.copy(theme = code) } },
                label = { Text(lbl) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.bgActive,
                    selectedLabelColor = colors.textBright,
                    labelColor = colors.textSecondary
                ),
                modifier = Modifier.height(48.dp)
            )
        }
    }

    Text(if (strings.isArabic) "الترتيب الافتراضي" else "Default Sort", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            "recent" to strings.sortRecent,
            "last_desc" to strings.sortLastDesc,
            "last_asc" to strings.sortLastAsc,
            "first_desc" to strings.sortFirstDesc,
            "first_asc" to strings.sortFirstAsc,
            "name_asc" to strings.sortNameAsc
        ).forEach { (k, lbl) ->
            Surface(
                color = if (settings.defaultSort == k) colors.bgActive else colors.bgSurfaceHigh,
                shape = RoundedCornerShape(8.dp),
                onClick = { onUpdateSettings { it.copy(defaultSort = k) } },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = lbl,
                    color = if (settings.defaultSort == k) colors.textBright else colors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun FontsSettingsTab(
    strings: AppStrings,
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    val colors = LocalReaderColors.current
    val currentFamily = fontFamilyForId(settings.fontId)

    // Live EN + AR Preview
    Surface(
        color = colors.bgInput,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.borderMain),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(strings.previewLabel, color = colors.textDim, fontSize = 10.5.sp)
            Text(SampleEnglish, fontFamily = currentFamily, fontSize = settings.fontSizeSp.sp, color = colors.textPrimary)
            Text(SampleArabic, fontFamily = currentFamily, fontSize = settings.fontSizeSp.sp, color = colors.textPrimary)
        }
    }

    // Font Size Slider 10..28sp
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (strings.isArabic) "حجم الخط" else "Font Size", color = colors.textSecondary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
        Text("${settings.fontSizeSp} sp", color = colors.textBright, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
    Slider(
        value = settings.fontSizeSp.toFloat(),
        onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v.toInt()) } },
        valueRange = 10f..28f,
        steps = 17,
        colors = SliderDefaults.colors(
            thumbColor = colors.textBright,
            activeTrackColor = colors.textBright,
            inactiveTrackColor = colors.borderStrong
        )
    )

    // Bundled Google Fonts + System
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AvailableFonts.forEach { f ->
            val selected = settings.fontId.equals(f.id, ignoreCase = true)
            Surface(
                onClick = { onUpdateSettings { it.copy(fontId = f.id) } },
                color = if (selected) colors.bgActive else colors.bgSurfaceHigh,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, if (selected) colors.borderStrong else colors.borderMain),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = f.label,
                    fontFamily = f.family,
                    fontSize = 14.sp,
                    color = if (selected) colors.textBright else colors.textPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun FolderSettingsTab(
    strings: AppStrings,
    settings: AppSettings,
    subfolders: List<SubfolderSummary>,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit
) {
    val colors = LocalReaderColors.current
    Surface(
        color = colors.bgSurfaceHigh,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.borderMain),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = settings.rootFolderName.ifBlank { strings.noFolderSelected },
                color = colors.textBright,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = strings.welcomeSub,
                color = colors.textDim,
                fontSize = 11.5.sp
            )
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onPickFolder,
            colors = ButtonDefaults.buttonColors(containerColor = colors.textBright, contentColor = colors.bgApp),
            modifier = Modifier.weight(1f).height(48.dp)
        ) {
            Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (settings.rootFolderUri.isBlank()) strings.selectFolderBtn else strings.changeFolderBtn, fontSize = 12.sp)
        }
        OutlinedButton(
            onClick = onRescan,
            border = BorderStroke(1.dp, colors.borderStrong),
            modifier = Modifier.height(48.dp)
        ) {
            Icon(Icons.Outlined.Refresh, null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(strings.rescanNow, color = colors.textPrimary, fontSize = 12.sp)
        }
    }

    if (subfolders.isNotEmpty()) {
        Text(
            text = if (strings.isArabic) "المجلدات المفحوصة" else "Scanned Subfolders",
            color = colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        subfolders.forEach { sf ->
            val name = when (sf.subfolder) {
                "ROOT" -> strings.rootFolder
                "LOCAL" -> strings.localCopies
                else -> sf.subfolder
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgSurfaceHigh, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(name, color = colors.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("${sf.chatCount} chats (${sf.cachedCount} cached)", color = colors.textDim, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ReadingSettingsTab(
    strings: AppStrings,
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    ToggleRow(
        title = if (strings.isArabic) "إظهار الأفكار (Thoughts)" else "Show Thoughts",
        checked = settings.showThoughts
    ) { v -> onUpdateSettings { it.copy(showThoughts = v) } }

    ToggleRow(
        title = if (strings.isArabic) "توسيع الأفكار تلقائياً" else "Auto-expand Thoughts",
        checked = settings.autoExpandThoughts
    ) { v -> onUpdateSettings { it.copy(autoExpandThoughts = v) } }

    ToggleRow(
        title = if (strings.isArabic) "طي كتل الكود في الرسائل الإنجليزية تلقائياً" else "Smart-collapse code blocks (EN collapsed, AR expanded)",
        checked = settings.smartCollapseCode
    ) { v -> onUpdateSettings { it.copy(smartCollapseCode = v) } }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    val colors = LocalReaderColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = colors.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedThumbColor = colors.bgApp, checkedTrackColor = colors.textBright)
        )
    }
}

@Composable
private fun BackupSettingsTab(
    strings: AppStrings,
    backupBusy: Boolean,
    backupMessage: String,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val colors = LocalReaderColors.current
    val arabic = strings.isArabic

    Text(
        text = if (arabic) "نسخة احتياطية كاملة" else "Full backup",
        color = colors.textBright,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = if (arabic) {
            "يُصدَّر ملف ZIP واحد يضم قاعدة البيانات كاملة: المحادثات وروابط AI Studio والهايلايت والوسوم والتثبيتات وقوائم التشغيل، إضافة إلى الإعدادات والمحادثات المحلية والمخزنة مؤقتًا والملفات الداخلية والخارجية الخاصة بالتطبيق وسجل الاستخدام ومفتاح Gemini API."
        } else {
            "Exports one ZIP containing the complete database: chats, AI Studio links, highlights, tags, pins and playlists, plus settings, local and cached chats, app-private internal and external files, usage history and the Gemini API key."
        },
        color = colors.textSecondary,
        fontSize = 12.5.sp
    )

    Surface(
        color = colors.bgSurfaceHigh,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.borderMain),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = if (arabic) {
                "تنبيه: النسخة تحتوي مفتاح API، فاحتفظ بها في مكان خاص. الاستيراد يستبدل بيانات التطبيق الحالية كلها ثم يعيد تشغيل التطبيق. إذن مجلد المصدر الخارجي لا ينتقل بين الأجهزة أو بعد إعادة التثبيت، وقد تحتاج إلى اختيار المجلد مجددًا؛ أما المحادثات المحلية والمخزنة داخل النسخة فتُستعاد كما هي."
            } else {
                "Warning: the backup contains your API key, so keep it private. Import replaces all current app data and restarts the app. External source-folder permission does not transfer between devices or after reinstalling, so you may need to select that folder again; local and cached chats inside the backup are restored as-is."
            },
            color = colors.textDim,
            fontSize = 11.5.sp,
            modifier = Modifier.padding(12.dp)
        )
    }

    Button(
        onClick = onExportBackup,
        enabled = !backupBusy,
        colors = ButtonDefaults.buttonColors(containerColor = colors.textBright, contentColor = colors.bgApp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        if (backupBusy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.bgApp
            )
            Spacer(Modifier.width(8.dp))
        } else {
            Icon(Icons.Outlined.Download, null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = if (arabic) "تصدير نسخة احتياطية كاملة" else "Export full backup",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }

    OutlinedButton(
        onClick = onImportBackup,
        enabled = !backupBusy,
        border = BorderStroke(1.dp, colors.borderStrong),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Icon(Icons.Outlined.Upload, null, tint = colors.textPrimary, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (arabic) "استيراد نسخة احتياطية" else "Import backup",
            color = colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }

    if (backupMessage.isNotBlank()) {
        Text(
            text = backupMessage,
            color = colors.textSecondary,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun ApiUsageSettingsTab(
    strings: AppStrings,
    settings: AppSettings,
    usage: UsageSnapshot,
    remoteModels: List<RemoteModelInfo>,
    remoteModelsLoading: Boolean,
    remoteModelsMessage: String,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestApiKey: (String) -> Unit,
    onResetUsageToday: () -> Unit
) {
    val colors = LocalReaderColors.current
    var keyDraft by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var showKey by remember { mutableStateOf(false) }

    Text(strings.apiKeyLabel, color = colors.textBright, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    Text(strings.apiKeyDesc, color = colors.textDim, fontSize = 11.sp)

    OutlinedTextField(
        value = keyDraft,
        onValueChange = { keyDraft = it },
        singleLine = true,
        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { showKey = !showKey }) {
                Icon(
                    if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (showKey) "Hide key" else "Show key",
                    tint = colors.textSecondary
                )
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.bgInput,
            unfocusedContainerColor = colors.bgInput,
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary
        ),
        shape = RoundedCornerShape(9.dp),
        modifier = Modifier.fillMaxWidth().testTag("api_key_input")
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { onUpdateSettings { it.copy(geminiApiKey = keyDraft.trim()) } },
            colors = ButtonDefaults.buttonColors(containerColor = colors.textBright, contentColor = colors.bgApp),
            modifier = Modifier.height(48.dp)
        ) {
            Text(strings.save, fontSize = 12.5.sp)
        }
        OutlinedButton(
            onClick = {
                onUpdateSettings { it.copy(geminiApiKey = keyDraft.trim()) }
                onTestApiKey(keyDraft.trim())
            },
            border = BorderStroke(1.dp, colors.borderStrong),
            enabled = !remoteModelsLoading,
            modifier = Modifier.weight(1f).height(48.dp)
        ) {
            if (remoteModelsLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.textBright)
            } else {
                Text(strings.testAndListModels, color = colors.textPrimary, fontSize = 12.sp)
            }
        }
    }

    if (remoteModelsMessage.isNotBlank()) {
        Text(
            text = remoteModelsMessage,
            color = if (remoteModels.isNotEmpty()) AccentGreen else colors.danger,
            fontSize = 12.sp
        )
    }

    if (remoteModels.isNotEmpty()) {
        Surface(
            color = colors.bgInput,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, colors.borderMain),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                remoteModels.take(15).forEach { rm ->
                    Text("${rm.id} (${rm.displayName})", color = colors.textSecondary, fontSize = 10.5.sp)
                }
            }
        }
    }

    HorizontalDivider(color = colors.borderMain)

    // Local Pacific-Day Quota & Usage Tracker
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(strings.quotaUsageTitle, color = colors.textBright, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            val hrs = usage.secondsToReset / 3600
            val mins = (usage.secondsToReset % 3600) / 60
            Text("Pacific Day: ${usage.dayKey} • Reset in ${hrs}h ${mins}m", color = colors.textDim, fontSize = 10.5.sp)
        }
        TextButton(onClick = onResetUsageToday, modifier = Modifier.height(48.dp)) {
            Text(strings.resetToday, color = colors.danger, fontSize = 12.sp)
        }
    }

    Surface(
        color = colors.bgSurfaceHigh,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.borderMain),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatCol("Reqs", usage.totals.requests.toString())
            StatCol("429", usage.totals.errors429.toString())
            StatCol("In", BiDiUtils.formatCompactTokens(usage.totals.inputTokens))
            StatCol("Think", BiDiUtils.formatCompactTokens(usage.totals.thoughtTokens))
            StatCol("Out", BiDiUtils.formatCompactTokens(usage.totals.outputTokens))
        }
    }

    usage.models.forEach { m ->
        Surface(
            color = colors.bgInput,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, colors.borderMain),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.label, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(
                        if (m.rpdLimit > 0) "RPD ${m.rpdUsed}/${m.rpdLimit}" else "Reqs ${m.rpdUsed}",
                        color = if (m.rpdLimit > 0 && m.rpdUsed >= m.rpdLimit) colors.danger else colors.textSecondary,
                        fontSize = 10.5.sp
                    )
                }
                if (m.rpdLimit > 0) {
                    val frac = (m.rpdUsed.toFloat() / m.rpdLimit.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { frac },
                        color = when {
                            frac >= 0.9f -> colors.danger
                            frac >= 0.65f -> AccentWarn
                            else -> AccentGreen
                        },
                        trackColor = colors.borderMain,
                        modifier = Modifier.fillMaxWidth().height(4.dp)
                    )
                }
                Text(
                    "RPM ${m.rpmUsed}/${m.rpmLimit} • TPM ${BiDiUtils.formatCompactTokens(m.tpmUsed)}/${BiDiUtils.formatCompactTokens(m.tpmLimit)} • Err ${m.errors}",
                    color = colors.textDim,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun StatCol(label: String, value: String) {
    val colors = LocalReaderColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = colors.textBright, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = colors.textDim, fontSize = 10.sp)
    }
}
