package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ChatComposer
import com.example.ui.components.ChatModeBar
import com.example.ui.components.EndDrawerContent
import com.example.ui.components.FullscreenCornerPill
import com.example.ui.components.HighlightActionPopover
import com.example.ui.components.HighlightModeBar
import com.example.ui.components.MessageCard
import com.example.ui.components.ReaderTopBar
import com.example.ui.components.StartDrawerContent
import com.example.ui.i18n.stringsForLanguage
import com.example.ui.markdown.BiDiUtils
import com.example.ui.markdown.CodeBlockCard
import com.example.ui.markdown.MarkdownRenderer
import com.example.ui.modals.BranchesDialog
import com.example.ui.modals.ChatActionsDialog
import com.example.ui.modals.ChatDetailsDialog
import com.example.ui.modals.MessageActionsDialog
import com.example.ui.modals.PlaylistsDialog
import com.example.ui.modals.RenameChatDialog
import com.example.ui.modals.SettingsModal
import com.example.ui.modals.TagsAndHighlightsHubModal
import com.example.ui.theme.LocalReaderColors
import com.example.ui.theme.StudioReaderTheme
import com.example.ui.theme.fontFamilyForId
import com.example.ui.viewmodel.ActiveModal
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val isDark = state.settings.theme != "light"
            val isRtl = state.settings.language == "ar"

            // True Full-Immersion Fullscreen: hide BOTH status & navigation bars when fullscreen is ON
            LaunchedEffect(state.isFullscreen, isDark) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (state.isFullscreen) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            CompositionLocalProvider(
                LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                StudioReaderTheme(darkTheme = isDark) {
                    StudioReaderApp(viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun StudioReaderApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalReaderColors.current

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filteredItems by viewModel.filteredItems.collectAsStateWithLifecycle()
    val subfolders by viewModel.subfolders.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val allTaggedRows by viewModel.allTaggedRows.collectAsStateWithLifecycle()
    val tagCounts by viewModel.tagCounts.collectAsStateWithLifecycle()
    val allHighlights by viewModel.allHighlights.collectAsStateWithLifecycle()
    val usageSnapshot by viewModel.usageSnapshot.collectAsStateWithLifecycle()

    val strings = remember(state.settings.language) { stringsForLanguage(state.settings.language) }
    val fontFamily = remember(state.settings.fontId) { fontFamilyForId(state.settings.fontId) }
    val isRtl = state.settings.language == "ar"

    val startDrawerState = rememberDrawerState(DrawerValue.Closed)
    var endDrawerOpen by remember { mutableStateOf(false) }
    var showFullscreenControls by remember { mutableStateOf(true) }

    LaunchedEffect(state.isFullscreen) {
        if (state.isFullscreen) showFullscreenControls = true
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var sysInstExpanded by remember { mutableStateOf(false) }

    // Launchers
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.onFolderSelected(uri)
    }

    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) viewModel.saveMarkdownToUri(uri)
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportFullBackup(uri)
    }

    var pendingBackupImportUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingBackupImportUri = uri
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addPickedImages(uris)
    }

    // Toast / Snackbar listener
    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Restore the last reading position when opening a chat; animate explicit jumps.
    LaunchedEffect(
        state.pendingScrollToMsgIndex,
        state.pendingScrollOffset,
        state.pendingScrollInstant,
        state.activeChatItem?.id,
        state.activeChatData?.messages?.size,
        state.isFullscreen
    ) {
        val target = state.pendingScrollToMsgIndex ?: return@LaunchedEffect
        val data = state.activeChatData ?: return@LaunchedEffect
        val systemItemVisible = data.systemInstruction.isNotBlank() && !state.isFullscreen
        val offset = if (systemItemVisible) 1 else 0
        val idx = (target + offset).coerceIn(0, (data.messages.size + offset - 1).coerceAtLeast(0))
        if (state.pendingScrollInstant) {
            listState.scrollToItem(idx, state.pendingScrollOffset.coerceAtLeast(0))
        } else {
            listState.animateScrollToItem(idx)
        }
        viewModel.clearPendingScroll()
    }

    // Persist the visible message and pixel offset so reopening resumes here.
    LaunchedEffect(state.activeChatItem?.id, state.activeChatData?.messages?.size, state.isFullscreen) {
        val chatId = state.activeChatItem?.id ?: return@LaunchedEffect
        val data = state.activeChatData ?: return@LaunchedEffect
        if (data.messages.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .debounce(450L)
            .collect { (visibleIndex, visibleOffset) ->
                val current = state
                if (
                    current.activeChatItem?.id == chatId &&
                    !current.isLoadingChat &&
                    current.pendingScrollToMsgIndex == null
                ) {
                    val systemItemVisible = data.systemInstruction.isNotBlank() && !current.isFullscreen
                    val msgIndex = (visibleIndex - if (systemItemVisible) 1 else 0)
                        .coerceIn(0, data.messages.lastIndex)
                    viewModel.saveReadingPosition(chatId, msgIndex, visibleOffset)
                }
            }
    }

    // Auto-clear flash highlight after 1.5s
    LaunchedEffect(state.flashMsgIndex) {
        if (state.flashMsgIndex != null) {
            delay(1500L)
            viewModel.clearFlashMsg()
        }
    }

    // Hierarchical BackHandler
    BackHandler(
        enabled = state.selectedHighlightPopover != null ||
            state.isFullscreen ||
            endDrawerOpen ||
            startDrawerState.isOpen ||
            state.editMode ||
            state.activeModal !is ActiveModal.None
    ) {
        when {
            state.selectedHighlightPopover != null -> viewModel.dismissHighlightPopover()
            state.activeModal !is ActiveModal.None -> viewModel.closeModal()
            endDrawerOpen -> endDrawerOpen = false
            startDrawerState.isOpen -> scope.launch { startDrawerState.close() }
            state.editMode -> viewModel.toggleEditMode(false)
            state.isFullscreen -> viewModel.setFullscreen(false)
        }
    }

    val pinsSet = remember(state.pins) { state.pins.map { it.msgIndex }.toSet() }
    val tagsByMsg = remember(state.tags) { state.tags.groupBy { it.msgIndex } }
    val highlightsByMsg = remember(state.highlights) { state.highlights.groupBy { it.msgIndex } }
    val hasActiveChat = state.activeChatItem != null && state.activeChatData != null

    ModalNavigationDrawer(
        drawerState = startDrawerState,
        gesturesEnabled = !state.isFullscreen && !endDrawerOpen,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        drawerContent = {
            StartDrawerContent(
                strings = strings,
                items = filteredItems,
                subfolders = subfolders,
                playlists = playlists,
                filter = state.filter,
                activeChatId = state.activeChatItem?.id,
                rootFolderName = state.settings.rootFolderName,
                isScanning = state.isScanning,
                onSelectChat = { chatId ->
                    scope.launch { startDrawerState.close() }
                    viewModel.openChat(chatId)
                },
                onChatLongPress = { item ->
                    viewModel.openModal(ActiveModal.ChatActions(item))
                },
                onUpdateFilter = viewModel::updateFilter,
                onPickFolder = { folderPicker.launch(null) },
                onRescan = viewModel::rescanFolder,
                onNewApiChat = {
                    scope.launch { startDrawerState.close() }
                    viewModel.startNewApiChat()
                },
                onOpenHub = { tab ->
                    scope.launch { startDrawerState.close() }
                    viewModel.openModal(ActiveModal.Hub(tab))
                },
                onOpenPlaylists = {
                    scope.launch { startDrawerState.close() }
                    viewModel.openModal(ActiveModal.Playlists(null))
                },
                onOpenSettings = {
                    scope.launch { startDrawerState.close() }
                    viewModel.openModal(ActiveModal.Settings(0))
                }
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bgApp)
                .then(
                    if (state.isFullscreen) {
                        Modifier.pointerInput(Unit) {
                            var downTime = 0L
                            var downPosition = Offset.Zero
                            var lastTapTime = 0L
                            var lastTapPosition = Offset.Zero
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull() ?: continue
                                    if (change.changedToDown()) {
                                        downTime = change.uptimeMillis
                                        downPosition = change.position
                                    } else if (change.changedToUp()) {
                                        val duration = change.uptimeMillis - downTime
                                        val movement = hypot(
                                            change.position.x - downPosition.x,
                                            change.position.y - downPosition.y
                                        )
                                        if (duration <= 250L && movement <= 40f) {
                                            val sinceLastTap = change.uptimeMillis - lastTapTime
                                            val tapDistance = hypot(
                                                change.position.x - lastTapPosition.x,
                                                change.position.y - lastTapPosition.y
                                            )
                                            if (sinceLastTap in 1..350L && tapDistance <= 120f) {
                                                showFullscreenControls = !showFullscreenControls
                                                lastTapTime = 0L
                                            } else {
                                                lastTapTime = change.uptimeMillis
                                                lastTapPosition = change.position
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            Scaffold(
                containerColor = colors.bgApp,
                snackbarHost = {
                    if (!state.isFullscreen) SnackbarHost(snackbarHostState)
                },
                topBar = {
                    if (!state.isFullscreen) {
                        Column {
                            ReaderTopBar(
                                strings = strings,
                                title = state.activeChatItem?.effectiveName
                                    ?: if (state.chatMode.isNewDraft) strings.cmNewChatTitle else strings.appTitle,
                                subtitle = buildString {
                                    state.activeChatItem?.let { item ->
                                        append(if (item.subfolder == "ROOT") strings.rootFolder else item.subfolder)
                                        if (item.messageCount > 0) append(" • ${item.messageCount} ${strings.messages}")
                                        if (item.totalTokens > 0) append(" • ${BiDiUtils.formatCompactTokens(item.totalTokens)}")
                                    }
                                },
                                hasActiveChat = hasActiveChat,
                                isDark = colors.isDark,
                                highlightModeEnabled = state.highlightModeEnabled,
                                activeHighlightColorId = state.settings.activeHighlightColorId,
                                activeHighlightCustomColorArgb = state.settings.activeHighlightCustomColorArgb,
                                onOpenStartDrawer = { scope.launch { startDrawerState.open() } },
                                onOpenEndDrawer = { endDrawerOpen = true },
                                onTitleClick = {
                                    state.activeChatItem?.let {
                                        viewModel.openModal(ActiveModal.RenameChat(it.id, it.effectiveName))
                                    }
                                },
                                onToggleHighlightMode = viewModel::toggleHighlightMode,
                                onEnterFullscreen = { viewModel.setFullscreen(true) },
                                onToggleSelectMode = { viewModel.toggleEditMode() },
                                onExportMarkdown = {
                                    val pair = viewModel.buildActiveMarkdown()
                                    if (pair != null) exportMdLauncher.launch(pair.first)
                                },
                                onShareMarkdown = {
                                    val pair = viewModel.buildActiveMarkdown()
                                    if (pair != null) {
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, pair.first)
                                            putExtra(Intent.EXTRA_TEXT, pair.second)
                                        }
                                        context.startActivity(Intent.createChooser(sendIntent, strings.shareMd))
                                    }
                                },
                                onToggleTheme = viewModel::toggleTheme,
                                onToggleLanguage = viewModel::toggleLanguage,
                                onOpenSettings = { viewModel.openModal(ActiveModal.Settings(0)) },
                                onOpenHub = { viewModel.openModal(ActiveModal.Hub(0)) }
                            )

                            AnimatedVisibility(visible = state.highlightModeEnabled && hasActiveChat) {
                                HighlightModeBar(
                                    strings = strings,
                                    activeColorId = state.settings.activeHighlightColorId,
                                    activeCustomColorArgb = state.settings.activeHighlightCustomColorArgb,
                                    canUndo = state.canUndoHighlight,
                                    onSelectColor = viewModel::setActiveHighlightColor,
                                    onUndo = viewModel::undoHighlight,
                                    onClose = viewModel::toggleHighlightMode
                                )
                            }

                            AnimatedVisibility(visible = state.chatMode.enabled) {
                                ChatModeBar(
                                    strings = strings,
                                    state = state.chatMode,
                                    isLocalActive = state.activeChatItem?.itemType == "local_chat",
                                    onUpdate = viewModel::updateChatMode,
                                    onOpenApiSettings = { viewModel.openModal(ActiveModal.Settings(4)) },
                                    onExitChatMode = viewModel::toggleChatMode
                                )
                            }
                        }
                    }
                },
                bottomBar = {
                    if (!state.isFullscreen) {
                        when {
                            state.editMode -> {
                                EditSelectionBottomBar(
                                    strings = strings,
                                    selectedCount = state.selectedMsgIndices.size,
                                    onSelectAll = viewModel::selectAllMessages,
                                    onClear = viewModel::clearSelectedMessages,
                                    onDelete = { viewModel.deleteMessages(state.selectedMsgIndices) },
                                    onDone = { viewModel.toggleEditMode(false) }
                                )
                            }
                            state.chatMode.enabled -> {
                                ChatComposer(
                                    strings = strings,
                                    state = state.chatMode,
                                    isSending = state.streaming.isSending,
                                    onTextChange = { txt -> viewModel.updateChatMode { it.copy(composerText = txt) } },
                                    onPickImages = {
                                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    onRemoveImage = viewModel::removeAttachedImage,
                                    onSend = viewModel::sendChatMessage,
                                    onStop = viewModel::stopStreaming,
                                    onOpenApiSettings = { viewModel.openModal(ActiveModal.Settings(4)) },
                                    onDismissError = { viewModel.updateChatMode { it.copy(errorBanner = "") } }
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (state.isFullscreen) PaddingValues(0.dp) else innerPadding)
                        .pointerInput(hasActiveChat, state.isFullscreen) {
                            if (!hasActiveChat || state.isFullscreen) return@pointerInput
                            var totalDrag = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { totalDrag = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    totalDrag += dragAmount
                                    // Swipe from end edge inward opens End Index drawer
                                    val threshold = 110f
                                    if (!isRtl && totalDrag < -threshold && change.position.x > size.width * 0.65f) {
                                        endDrawerOpen = true
                                        totalDrag = 0f
                                    } else if (isRtl && totalDrag > threshold && change.position.x < size.width * 0.35f) {
                                        endDrawerOpen = true
                                        totalDrag = 0f
                                    }
                                }
                            )
                        }
                ) {
                    when {
                        state.isLoadingChat -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(color = colors.textBright)
                                Spacer(Modifier.height(12.dp))
                                Text(strings.loadingChat, color = colors.textSecondary, fontSize = 13.sp)
                            }
                        }

                        !hasActiveChat && state.chatMode.isNewDraft -> {
                            // Empty new API chat draft state
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, null, tint = colors.textSecondary, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(strings.cmNewChatTitle, color = colors.textBright, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    strings.cmNewChatSub,
                                    color = colors.textDim,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        !hasActiveChat -> {
                            // Welcome state
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    color = colors.bgSurfaceHigh,
                                    shape = RoundedCornerShape(18.dp),
                                    border = BorderStroke(1.dp, colors.borderStrong),
                                    modifier = Modifier.size(64.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.FolderOpen, null, tint = colors.textBright, modifier = Modifier.size(30.dp))
                                    }
                                }
                                Spacer(Modifier.height(18.dp))
                                Text(
                                    strings.welcomeTitle,
                                    color = colors.textBright,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    strings.welcomeSub,
                                    color = colors.textSecondary,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 20.sp
                                )
                                Spacer(Modifier.height(22.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = { folderPicker.launch(null) },
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.textBright, contentColor = colors.bgApp),
                                        modifier = Modifier.height(48.dp).testTag("welcome_pick_folder_button")
                                    ) {
                                        Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (state.settings.rootFolderUri.isBlank()) strings.selectFolderBtn else strings.changeFolderBtn,
                                            fontSize = 13.sp
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::startNewApiChat,
                                        border = BorderStroke(1.dp, colors.borderStrong),
                                        modifier = Modifier.height(48.dp).testTag("welcome_new_api_chat_button")
                                    ) {
                                        Icon(Icons.Outlined.Add, null, tint = colors.textBright, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(strings.newChat, color = colors.textBright, fontSize = 13.sp)
                                    }
                                }
                                if (state.settings.rootFolderUri.isNotBlank()) {
                                    Spacer(Modifier.height(12.dp))
                                    TextButton(onClick = { scope.launch { startDrawerState.open() } }) {
                                        Text("${strings.chats} (${filteredItems.size})", color = colors.textLink)
                                    }
                                }
                            }
                        }

                        else -> {
                            val chatData = state.activeChatData!!
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    top = if (state.isFullscreen) 12.dp else 4.dp,
                                    bottom = if (state.isFullscreen) 56.dp else 84.dp
                                ),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                // Collapsible System Instruction card
                                if (chatData.systemInstruction.isNotBlank() && !state.isFullscreen) {
                                    item(key = "sys_inst") {
                                        Surface(
                                            color = colors.bgSurface,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, colors.borderMain),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                        ) {
                                            Column {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { sysInstExpanded = !sysInstExpanded }
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        strings.systemInstruction,
                                                        color = colors.textSecondary,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Icon(
                                                        if (sysInstExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                        contentDescription = strings.systemInstruction,
                                                        tint = colors.textDim,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                AnimatedVisibility(visible = sysInstExpanded) {
                                                    Text(
                                                        text = chatData.systemInstruction,
                                                        color = colors.textPrimary,
                                                        fontFamily = fontFamily,
                                                        fontSize = (state.settings.fontSizeSp - 1).coerceAtLeast(10).sp,
                                                        lineHeight = (state.settings.fontSizeSp * 1.5f).sp,
                                                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                items(chatData.messages, key = { "${chatData.id}_${it.index}" }) { msg ->
                                    MessageCard(
                                        strings = strings,
                                        message = msg,
                                        fontFamily = fontFamily,
                                        fontSizeSp = state.settings.fontSizeSp,
                                        showThoughts = state.settings.showThoughts,
                                        autoExpandThoughts = state.settings.autoExpandThoughts,
                                        smartCollapseCode = state.settings.smartCollapseCode,
                                        isPinned = msg.index in pinsSet,
                                        tags = tagsByMsg[msg.index].orEmpty(),
                                        highlights = highlightsByMsg[msg.index].orEmpty(),
                                        highlightModeEnabled = state.highlightModeEnabled,
                                        activeHighlightColorId = state.settings.activeHighlightColorId,
                                        activeHighlightCustomColorArgb = state.settings.activeHighlightCustomColorArgb,
                                        editMode = state.editMode,
                                        isSelected = msg.index in state.selectedMsgIndices,
                                        isFlashing = state.flashMsgIndex == msg.index,
                                        isFullscreen = state.isFullscreen,
                                        onCreateHighlight = { section, blockIdx, s, e, plain, plainOffsetBase ->
                                            viewModel.createHighlight(msg.index, section, blockIdx, s, e, plain, plainOffsetBase)
                                        },
                                        onHighlightTapped = viewModel::onHighlightTapped,
                                        onCopy = { viewModel.copyText(it, strings.copied) },
                                        onMoreClick = { viewModel.openModal(ActiveModal.MessageActions(msg)) },
                                        onToggleSelect = { viewModel.toggleSelectMessage(msg.index) },
                                        onToggleTag = { letter -> viewModel.toggleTag(msg, letter) }
                                    )
                                }

                                // Live SSE Streaming card
                                if (state.streaming.isSending) {
                                    item(key = "streaming_live") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(colors.bgSurfaceHigh.copy(alpha = 0.45f))
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (state.streaming.pendingUserText.isNotBlank()) {
                                                Text(
                                                    text = "${strings.userRole}: ${state.streaming.pendingUserText}",
                                                    color = colors.textBright,
                                                    fontSize = state.settings.fontSizeSp.sp,
                                                    fontFamily = fontFamily
                                                )
                                                HorizontalDivider(color = colors.borderMain)
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.textBright)
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    if (state.streaming.text.isEmpty() && state.streaming.thought.isEmpty()) strings.cmWaiting else strings.cmStreaming,
                                                    color = colors.textSecondary,
                                                    fontSize = 11.5.sp
                                                )
                                            }
                                            if (state.streaming.thought.isNotBlank()) {
                                                Surface(color = colors.bgCode, shape = RoundedCornerShape(8.dp)) {
                                                    Text(
                                                        text = state.streaming.thought,
                                                        color = colors.textDim,
                                                        fontFamily = fontFamily,
                                                        fontSize = (state.settings.fontSizeSp - 1).coerceAtLeast(10).sp,
                                                        modifier = Modifier.padding(10.dp)
                                                    )
                                                }
                                            }
                                            if (state.streaming.text.isNotBlank()) {
                                                MarkdownRenderer(
                                                    markdown = state.streaming.text,
                                                    section = "text",
                                                    messageIsArabic = BiDiUtils.isMostlyArabic(state.streaming.text),
                                                    fontFamily = fontFamily,
                                                    fontSizeSp = state.settings.fontSizeSp,
                                                    smartCollapseCode = false,
                                                    highlights = emptyList(),
                                                    highlightModeEnabled = false,
                                                    activeHighlightColorId = 1,
                                                    activeHighlightCustomColorArgb = state.settings.activeHighlightCustomColorArgb,
                                                    onCreateHighlight = { _, _, _, _, _, _ -> },
                                                    onHighlightTapped = {},
                                                    onCopyCode = { viewModel.copyText(it, strings.copied) }
                                                )
                                            }
                                            state.streaming.toolCodes.forEach { tc ->
                                                CodeBlockCard(
                                                    lang = tc.name,
                                                    code = tc.code,
                                                    initiallyCollapsed = false,
                                                    fontSizeSp = (state.settings.fontSizeSp - 1).coerceAtLeast(10),
                                                    onCopy = { viewModel.copyText(tc.code, strings.copied) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Floating scroll-to-top / bottom pills (normal mode only)
                            if (!state.isFullscreen && chatData.messages.size > 4) {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 12.dp, bottom = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FloatingActionButton(
                                        onClick = { scope.launch { listState.animateScrollToItem(0) } },
                                        containerColor = colors.bgSurfaceHigh.copy(alpha = 0.88f),
                                        contentColor = colors.textPrimary,
                                        elevation = FloatingActionButtonDefaults.elevation(2.dp),
                                        shape = CircleShape,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = strings.scrollTop, modifier = Modifier.size(22.dp))
                                    }
                                    FloatingActionButton(
                                        onClick = {
                                            val last = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                            scope.launch { listState.animateScrollToItem(last) }
                                        },
                                        containerColor = colors.bgSurfaceHigh.copy(alpha = 0.88f),
                                        contentColor = colors.textPrimary,
                                        elevation = FloatingActionButtonDefaults.elevation(2.dp),
                                        shape = CircleShape,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = strings.scrollBottom, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = state.isFullscreen && showFullscreenControls,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp)
                    ) {
                        FullscreenCornerPill(
                            strings = strings,
                            highlightModeEnabled = state.highlightModeEnabled,
                            activeColorId = state.settings.activeHighlightColorId,
                            activeCustomColorArgb = state.settings.activeHighlightCustomColorArgb,
                            canUndo = state.canUndoHighlight,
                            onToggleHighlightMode = viewModel::toggleHighlightMode,
                            onUndo = viewModel::undoHighlight,
                            onCycleColor = {
                                val next = (state.settings.activeHighlightColorId % 6) + 1
                                viewModel.setActiveHighlightColor(next)
                            },
                            onExitFullscreen = { viewModel.setFullscreen(false) }
                        )
                    }

                    // In-app highlight color/delete floating strip (works inside normal & true fullscreen!)
                    state.selectedHighlightPopover?.let { hl ->
                        HighlightActionPopover(
                            strings = strings,
                            highlight = hl,
                            canUndo = state.canUndoHighlight,
                            onSelectColor = viewModel::recolorSelectedHighlight,
                            onUndo = viewModel::undoHighlight,
                            onDelete = viewModel::deleteSelectedHighlight,
                            onDismiss = viewModel::dismissHighlightPopover,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 18.dp, start = 16.dp, end = 16.dp)
                        )
                    }
                }
            }

            // End Drawer (Message Index + Pins + Tags) with scrim & slide animation
            AnimatedVisibility(
                visible = endDrawerOpen && !state.isFullscreen,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { endDrawerOpen = false }
                )
            }

            AnimatedVisibility(
                visible = endDrawerOpen && !state.isFullscreen,
                enter = slideInHorizontally { if (isRtl) -it else it },
                exit = slideOutHorizontally { if (isRtl) -it else it },
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                EndDrawerContent(
                    strings = strings,
                    messages = state.activeChatData?.messages.orEmpty(),
                    totalTokens = state.activeChatData?.totalTokens ?: 0,
                    pins = state.pins,
                    tags = state.tags,
                    highlights = state.highlights,
                    indexFilter = state.indexFilter,
                    editMode = state.editMode,
                    selectedIndices = state.selectedMsgIndices,
                    onChangeIndexFilter = viewModel::setIndexFilter,
                    onJumpToMessage = { idx ->
                        endDrawerOpen = false
                        viewModel.jumpToMessage(idx)
                    },
                    onToggleSelect = viewModel::toggleSelectMessage
                )
            }
        }
    }

    // Active Modals & Dialogs
    when (val modal = state.activeModal) {
        ActiveModal.None -> Unit

        is ActiveModal.Settings -> SettingsModal(
            strings = strings,
            initialTab = modal.initialTab,
            settings = state.settings,
            subfolders = subfolders,
            usage = usageSnapshot,
            remoteModels = state.remoteModels,
            remoteModelsLoading = state.remoteModelsLoading,
            remoteModelsMessage = state.remoteModelsMessage,
            onUpdateSettings = viewModel::updateSettings,
            onPickFolder = { folderPicker.launch(null) },
            onRescan = viewModel::rescanFolder,
            onTestApiKey = viewModel::testAndListRemoteModels,
            onResetUsageToday = viewModel::resetUsageToday,
            onRefreshUsage = viewModel::refreshUsageSnapshot,
            backupBusy = state.backupBusy,
            backupMessage = state.backupMessage,
            onExportBackup = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                exportBackupLauncher.launch("studio-reader-backup-$stamp.zip")
            },
            onImportBackup = { importBackupLauncher.launch(arrayOf("*/*")) },
            onDismiss = viewModel::closeModal
        )

        is ActiveModal.Hub -> TagsAndHighlightsHubModal(
            strings = strings,
            initialTab = modal.initialTab,
            taggedRows = allTaggedRows,
            tagCounts = tagCounts,
            highlights = allHighlights,
            onJumpToChatMessage = { chatId, msgIdx ->
                viewModel.closeModal()
                viewModel.openChat(chatId, scrollToMsgIndex = msgIdx)
            },
            onDismiss = viewModel::closeModal
        )

        is ActiveModal.Playlists -> PlaylistsDialog(
            strings = strings,
            playlists = playlists,
            forChatId = modal.forChatId,
            loadChatPlaylistIds = { viewModel.repository.getPlaylistIdsForChat(it) },
            onCreate = viewModel::createPlaylist,
            onDelete = viewModel::deletePlaylist,
            onToggleMembership = viewModel::setChatInPlaylist,
            onDismiss = viewModel::closeModal
        )

        is ActiveModal.RenameChat -> RenameChatDialog(
            strings = strings,
            currentName = modal.currentName,
            onSave = { newName -> viewModel.renameChat(modal.chatId, newName) },
            onDismiss = viewModel::closeModal
        )

        is ActiveModal.ChatDetails -> {
            val active = state.activeChatItem?.takeIf { it.id == modal.chatId }
            if (active != null) {
                ChatDetailsDialog(
                    strings = strings,
                    item = active,
                    onSaveUrl = { url -> viewModel.saveAiStudioUrl(active.id, url) },
                    onDismiss = viewModel::closeModal
                )
            } else viewModel.closeModal()
        }

        is ActiveModal.Branches -> BranchesDialog(
            strings = strings,
            chatId = modal.chatId,
            loadBranches = { viewModel.repository.getBranches(it) },
            onOpenChat = { id -> viewModel.openChat(id) },
            onDismiss = viewModel::closeModal
        )

        is ActiveModal.MessageActions -> {
            val msg = modal.message
            val activeTags = state.tags.filter { it.msgIndex == msg.index }.map { it.tag }.toSet()
            MessageActionsDialog(
                strings = strings,
                message = msg,
                isPinned = msg.index in pinsSet,
                activeTags = activeTags,
                rangeStartIndex = state.rangeStartIndex,
                totalMessages = state.activeChatData?.messages?.size ?: 0,
                onCopyContent = { viewModel.copyText(msg.text, strings.copied) },
                onCopyFull = {
                    val full = buildString {
                        append("[${msg.role.uppercase()} #${msg.index + 1}]\n")
                        if (msg.thought.isNotBlank()) append("<thoughts>\n${msg.thought}\n</thoughts>\n\n")
                        append(msg.text)
                    }
                    viewModel.copyText(full, strings.copied)
                },
                onTogglePin = { viewModel.togglePin(msg) },
                onToggleTag = { letter -> viewModel.toggleTag(msg, letter) },
                onBranchHere = { viewModel.branchUpTo(msg.index) },
                onEnterSelectMode = { viewModel.toggleEditMode(true) },
                onSetRangeStart = { viewModel.setRangeStart(msg.index) },
                onDeleteRangeToHere = { viewModel.deleteRangeTo(msg.index) },
                onDeleteThis = { viewModel.deleteMessages(setOf(msg.index)) },
                onDeleteAbove = { viewModel.deleteMessages((0..msg.index).toSet()) },
                onDeleteBelow = {
                    val last = (state.activeChatData?.messages?.lastIndex ?: msg.index)
                    viewModel.deleteMessages((msg.index..last).toSet())
                },
                onDismiss = viewModel::closeModal
            )
        }

        is ActiveModal.ChatActions -> ChatActionsDialog(
            strings = strings,
            item = modal.item,
            onDetails = {
                viewModel.openChat(modal.item.id)
                viewModel.openModal(ActiveModal.ChatDetails(modal.item.id))
            },
            onBranches = { viewModel.openModal(ActiveModal.Branches(modal.item.id)) },
            onPlaylists = { viewModel.openModal(ActiveModal.Playlists(modal.item.id)) },
            onRefreshCache = { viewModel.openChat(modal.item.id, forceRefresh = true) },
            onEvictCache = { viewModel.evictChatCache(modal.item.id) },
            onDeleteLocal = { viewModel.deleteLocalChat(modal.item.id) },
            onDismiss = viewModel::closeModal
        )
    }

    pendingBackupImportUri?.let { importUri ->
        val arabic = state.settings.language == "ar"
        AlertDialog(
            onDismissRequest = { pendingBackupImportUri = null },
            title = {
                Text(
                    text = if (arabic) "استبدال كل البيانات الحالية؟" else "Replace all current data?",
                    color = colors.textBright
                )
            },
            text = {
                Text(
                    text = if (arabic) {
                        "سيستبدل الاستيراد قاعدة البيانات والإعدادات والمحادثات والملفات الحالية بمحتويات النسخة الاحتياطية، ثم يعيد تشغيل التطبيق. لا يمكن التراجع بعد بدء الاستيراد."
                    } else {
                        "Import will replace the current database, settings, chats and files with the backup contents, then restart the app. This cannot be undone once import starts."
                    },
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingBackupImportUri = null
                        viewModel.importFullBackup(importUri)
                    }
                ) {
                    Text(
                        text = if (arabic) "استيراد واستبدال" else "Import and replace",
                        color = colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBackupImportUri = null }) {
                    Text(
                        text = if (arabic) "إلغاء" else "Cancel",
                        color = colors.textSecondary
                    )
                }
            },
            containerColor = colors.bgSurface
        )
    }
}

@Composable
private fun EditSelectionBottomBar(
    strings: com.example.ui.i18n.AppStrings,
    selectedCount: Int,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit
) {
    val colors = LocalReaderColors.current
    Surface(
        color = colors.bgTopbar,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = colors.borderStrong)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "$selectedCount ${strings.selectedMsgs}",
                    color = colors.textBright,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onSelectAll, modifier = Modifier.height(48.dp)) {
                    Text(strings.selectAll, color = colors.textSecondary, fontSize = 12.sp)
                }
                TextButton(onClick = onClear, modifier = Modifier.height(48.dp)) {
                    Text(strings.clear, color = colors.textSecondary, fontSize = 12.sp)
                }
                TextButton(
                    onClick = onDelete,
                    enabled = selectedCount > 0,
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = if (selectedCount > 0) colors.danger else colors.textDim, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.deleteSelected, color = if (selectedCount > 0) colors.danger else colors.textDim, fontSize = 12.sp)
                }
                TextButton(onClick = onDone, modifier = Modifier.height(48.dp)) {
                    Text(strings.done, color = colors.textLink, fontSize = 12.sp)
                }
            }
        }
    }
}
