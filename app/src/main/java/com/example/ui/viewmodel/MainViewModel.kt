package com.example.ui.viewmodel

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.ChatItemEntity
import com.example.data.db.ChatItemWithHighlightCount
import com.example.data.db.HighlightHubRow
import com.example.data.db.MessageTagEntity
import com.example.data.db.PinnedMessageEntity
import com.example.data.db.PlaylistItemEntity
import com.example.data.db.PlaylistWithCount
import com.example.data.db.ReaderDatabase
import com.example.data.db.SubfolderSummary
import com.example.data.db.TagCountRow
import com.example.data.db.TaggedMessageRow
import com.example.data.db.TextHighlightEntity
import com.example.data.backup.BackupManager
import com.example.data.gemini.GeminiApiException
import com.example.data.gemini.GeminiService
import com.example.data.gemini.GeminiUsageTracker
import com.example.data.gemini.StreamEvent
import com.example.data.model.ChatData
import com.example.data.model.ChatMessage
import com.example.data.model.ComposerImageAttachment
import com.example.data.model.RemoteModelInfo
import com.example.data.model.RunSettings
import com.example.data.model.ToolCodeOutput
import com.example.data.model.UsageSnapshot
import com.example.data.parser.ChatParser
import com.example.data.prefs.AppSettings
import com.example.data.prefs.AppSettingsStore
import com.example.data.repository.ReaderRepository
import com.example.data.saf.SafFolderScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class FilterState(
    val subfolder: String = "ALL", // "ALL", "ROOT", "LOCAL", or subfolder path
    val cacheFilter: String = "all", // "all", "cached", "uncached"
    val playlistId: Int? = null,
    val sort: String = "last_desc",
    val searchQuery: String = "",
    val searchInName: Boolean = true,
    val searchInContent: Boolean = true
)

data class StreamingState(
    val isSending: Boolean = false,
    val text: String = "",
    val thought: String = "",
    val toolCodes: List<ToolCodeOutput> = emptyList(),
    val pendingUserText: String = "",
    val pendingImageCount: Int = 0
)

data class ChatModeDraftState(
    val enabled: Boolean = false,
    val isNewDraft: Boolean = false,
    val modelId: String = "gemini-3.5-flash-lite",
    val thinkingMode: String = "default",
    val thinkingBudget: Int = 1024,
    val streamEnabled: Boolean = true,
    val searchEnabled: Boolean = false,
    val urlContextEnabled: Boolean = false,
    val codeExecutionEnabled: Boolean = false,
    val hiddenMetaEnabled: Boolean = false,
    val systemInstruction: String = "",
    val temperature: String = "",
    val maxOutputTokens: Int = 0,
    val composerText: String = "",
    val attachedImages: List<ComposerImageAttachment> = emptyList(),
    val showAdvancedPanel: Boolean = false,
    val errorBanner: String = ""
)

sealed class ActiveModal {
    data object None : ActiveModal()
    data class Settings(val initialTab: Int = 0) : ActiveModal()
    data class Hub(val initialTab: Int = 0) : ActiveModal() // 0=Tags, 1=Highlights
    data class Playlists(val forChatId: String? = null) : ActiveModal()
    data class ChatDetails(val chatId: String) : ActiveModal()
    data class Branches(val chatId: String) : ActiveModal()
    data class RenameChat(val chatId: String, val currentName: String) : ActiveModal()
    data class MessageActions(val message: ChatMessage) : ActiveModal()
    data class ChatActions(val item: ChatItemWithHighlightCount) : ActiveModal()
}

data class ReaderUiState(
    val settings: AppSettings = AppSettings(),
    val isScanning: Boolean = false,
    val isLoadingChat: Boolean = false,
    val activeChatItem: ChatItemEntity? = null,
    val activeChatData: ChatData? = null,
    val activeChatWarning: String = "",
    val pins: List<PinnedMessageEntity> = emptyList(),
    val tags: List<MessageTagEntity> = emptyList(),
    val highlights: List<TextHighlightEntity> = emptyList(),
    val indexFilter: String = "all", // "all", "user", "model"
    val editMode: Boolean = false,
    val selectedMsgIndices: Set<Int> = emptySet(),
    val rangeStartIndex: Int? = null,
    val highlightModeEnabled: Boolean = false,
    val selectedHighlightPopover: TextHighlightEntity? = null,
    val canUndoHighlight: Boolean = false,
    val isFullscreen: Boolean = false,
    val activeModal: ActiveModal = ActiveModal.None,
    val filter: FilterState = FilterState(),
    val chatMode: ChatModeDraftState = ChatModeDraftState(),
    val streaming: StreamingState = StreamingState(),
    val pendingScrollToMsgIndex: Int? = null,
    val pendingScrollOffset: Int = 0,
    val pendingScrollInstant: Boolean = false,
    val flashMsgIndex: Int? = null,
    val remoteModels: List<RemoteModelInfo> = emptyList(),
    val remoteModelsLoading: Boolean = false,
    val remoteModelsMessage: String = "",
    val backupBusy: Boolean = false,
    val backupMessage: String = ""
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    val settingsStore = AppSettingsStore(appContext)
    private val db = ReaderDatabase.getInstance(appContext)
    private val scanner = SafFolderScanner(appContext, db.chatItemDao())
    val repository = ReaderRepository(appContext, db, scanner)
    private val backupManager = BackupManager(appContext, db)
    val usageTracker = GeminiUsageTracker(appContext)
    val geminiService = GeminiService(appContext, usageTracker)

    private val _uiState = MutableStateFlow(
        ReaderUiState(
            settings = settingsStore.settings.value,
            filter = FilterState(sort = settingsStore.settings.value.defaultSort),
            chatMode = ChatModeDraftState(
                modelId = settingsStore.settings.value.chatDefaultModel,
                thinkingMode = settingsStore.settings.value.chatThinkingMode,
                thinkingBudget = settingsStore.settings.value.chatThinkingBudget,
                streamEnabled = settingsStore.settings.value.chatStreamEnabled,
                searchEnabled = settingsStore.settings.value.chatToolSearch,
                urlContextEnabled = settingsStore.settings.value.chatToolUrlContext,
                codeExecutionEnabled = settingsStore.settings.value.chatToolCodeExecution,
                hiddenMetaEnabled = settingsStore.settings.value.chatHiddenContext,
                temperature = settingsStore.settings.value.chatTemperature,
                maxOutputTokens = settingsStore.settings.value.chatMaxOutputTokens
            )
        )
    )
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    val usageSnapshot: StateFlow<UsageSnapshot> = usageTracker.snapshot

    val allItems: StateFlow<List<ChatItemWithHighlightCount>> =
        repository.observeItemsLightweight()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val subfolders: StateFlow<List<SubfolderSummary>> =
        repository.observeSubfolders()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistWithCount>> =
        repository.observePlaylists()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val allPlaylistLinks: StateFlow<List<PlaylistItemEntity>> =
        repository.observeAllPlaylistLinks()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTaggedRows: StateFlow<List<TaggedMessageRow>> =
        repository.observeAllTaggedRows()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tagCounts: StateFlow<List<TagCountRow>> =
        repository.observeTagCounts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allHighlights: StateFlow<List<HighlightHubRow>> =
        repository.observeAllHighlights()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val searchHitIds = MutableStateFlow<Set<String>?>(null)

    val filteredItems: StateFlow<List<ChatItemWithHighlightCount>> =
        combine(
            allItems,
            allPlaylistLinks,
            searchHitIds,
            _uiState
        ) { items, links, hits, state ->
            val f = state.filter
            val allowedByPlaylist = if (f.playlistId != null) {
                links.filter { it.playlistId == f.playlistId }.map { it.chatId }.toSet()
            } else null

            items.asSequence()
                .filter { item ->
                    when (f.subfolder) {
                        "ALL" -> true
                        else -> item.subfolder == f.subfolder
                    }
                }
                .filter { item ->
                    when (f.cacheFilter) {
                        "cached" -> item.isCached
                        "uncached" -> !item.isCached
                        else -> true
                    }
                }
                .filter { item ->
                    allowedByPlaylist == null || item.id in allowedByPlaylist
                }
                .filter { item ->
                    hits == null || item.id in hits
                }
                .sortedWith(
                    when (f.sort) {
                        "recent" -> compareByDescending<ChatItemWithHighlightCount> { it.lastOpenedAt }
                            .thenByDescending { chatSortTimeMillis(it.lastMsgTime, it.mtime, it.createdAt) }
                            .thenBy { it.effectiveSortName() }
                        "last_asc" -> compareBy<ChatItemWithHighlightCount> {
                            chatSortTimeMillis(it.lastMsgTime, it.mtime, it.createdAt)
                        }.thenBy { it.effectiveSortName() }
                        "first_desc" -> compareByDescending<ChatItemWithHighlightCount> {
                            chatSortTimeMillis(it.firstMsgTime, it.mtime, it.createdAt)
                        }.thenBy { it.effectiveSortName() }
                        "first_asc" -> compareBy<ChatItemWithHighlightCount> {
                            chatSortTimeMillis(it.firstMsgTime, it.mtime, it.createdAt)
                        }.thenBy { it.effectiveSortName() }
                        "name_asc" -> compareBy { it.effectiveSortName() }
                        else -> compareByDescending<ChatItemWithHighlightCount> {
                            chatSortTimeMillis(it.lastMsgTime, it.mtime, it.createdAt)
                        }.thenBy { it.effectiveSortName() }
                    }
                )
                .toList()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastEvents = _toastEvents.asSharedFlow()

    private var chatObserversJob: Job? = null
    private var searchJob: Job? = null
    private var streamJob: Job? = null
    private var cancelStreamFlag = AtomicBoolean(false)

    private fun ChatItemWithHighlightCount.effectiveSortName(): String =
        (displayName?.takeIf { it.isNotBlank() } ?: fileName).lowercase()

    private fun chatSortTimeMillis(value: String, fileMtime: Long, createdAt: Long): Long {
        val parsed = parseChatTimestampMillis(value)
        if (parsed > 0L) return parsed
        // Scanned but never-opened chats have no first/last message metadata yet.
        // Like the Python app, fall back to the source file modification time.
        return when {
            fileMtime > 0L -> fileMtime
            createdAt > 0L -> createdAt
            else -> 0L
        }
    }

    private fun parseChatTimestampMillis(value: String): Long {
        val text = value.trim()
        if (text.isEmpty()) return 0L
        text.toLongOrNull()?.let { return if (it in 1..9_999_999_999L) it * 1000L else it }
        runCatching { return Instant.parse(text).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        runCatching {
            return LocalDateTime.parse(text.replace(' ', 'T'))
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        }
        return 0L
    }

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { s ->
                _uiState.update { it.copy(settings = s) }
            }
        }
    }

    private fun emitToast(msg: String) {
        _toastEvents.tryEmit(msg)
    }

    // Settings & Theme & Language
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsStore.update(transform)
    }

    fun toggleTheme() {
        updateSettings { it.copy(theme = if (it.theme == "dark") "light" else "dark") }
    }

    fun toggleLanguage() {
        updateSettings { it.copy(language = if (it.language == "ar") "en" else "ar") }
    }

    // SAF Root Folder
    fun onFolderSelected(treeUri: Uri) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: Exception) {
        }
        val name = repository.resolveFolderName(treeUri)
        settingsStore.update { it.copy(rootFolderUri = treeUri.toString(), rootFolderName = name) }
        rescanFolder()
    }

    fun rescanFolder() {
        val uriStr = settingsStore.settings.value.rootFolderUri
        if (uriStr.isBlank()) {
            emitToast("Select a chats folder first")
            return
        }
        if (_uiState.value.isScanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            try {
                val res = repository.scanRootFolder(uriStr)
                emitToast("Found ${res.totalSeen} chats (${res.added} new)")
                // Refresh active chat item metadata if present
                val activeId = _uiState.value.activeChatItem?.id
                if (activeId != null) {
                    val refreshed = repository.getChatItem(activeId)
                    if (refreshed != null) _uiState.update { it.copy(activeChatItem = refreshed) }
                }
            } catch (e: Exception) {
                emitToast("Scan failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isScanning = false) }
            }
        }
    }

    // Filters & Search
    fun updateFilter(transform: (FilterState) -> FilterState) {
        val next = transform(_uiState.value.filter)
        _uiState.update { it.copy(filter = next) }
        runSearchIfNeeded(next)
    }

    private fun runSearchIfNeeded(f: FilterState) {
        searchJob?.cancel()
        if (f.searchQuery.isBlank()) {
            searchHitIds.value = null
            return
        }
        searchJob = viewModelScope.launch {
            delay(180L)
            val hits = repository.searchItemIds(f.searchQuery, f.searchInName, f.searchInContent)
            searchHitIds.value = hits
        }
    }

    fun setIndexFilter(filter: String) {
        _uiState.update { it.copy(indexFilter = filter) }
    }

    // Open & Load Chat
    fun openChat(chatId: String, scrollToMsgIndex: Int? = null, forceRefresh: Boolean = false) {
        streamJob?.cancel()
        chatObserversJob?.cancel()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingChat = true,
                    activeChatWarning = "",
                    editMode = false,
                    selectedMsgIndices = emptySet(),
                    rangeStartIndex = null,
                    selectedHighlightPopover = null,
                    chatMode = it.chatMode.copy(isNewDraft = false, errorBanner = "")
                )
            }
            try {
                val (loadedItem, data) = repository.loadChat(chatId, forceRefresh)
                val openedAt = System.currentTimeMillis()
                repository.markChatOpened(chatId, openedAt)
                val item = loadedItem.copy(lastOpenedAt = openedAt)
                val warn = if (item.itemType == "chat" && !item.sourceAvailable) {
                    "Source file unavailable — reading from cache."
                } else ""
                _uiState.update {
                    it.copy(
                        isLoadingChat = false,
                        activeChatItem = item,
                        activeChatData = data,
                        activeChatWarning = warn,
                        pendingScrollToMsgIndex = scrollToMsgIndex
                            ?: item.lastScrollMsgIndex.coerceIn(0, data.messages.lastIndex.coerceAtLeast(0)),
                        pendingScrollOffset = if (scrollToMsgIndex == null) item.lastScrollOffset else 0,
                        pendingScrollInstant = scrollToMsgIndex == null,
                        flashMsgIndex = scrollToMsgIndex,
                        chatMode = it.chatMode.copy(
                            systemInstruction = if (it.chatMode.enabled) data.systemInstruction else it.chatMode.systemInstruction
                        )
                    )
                }
                observeChatRelations(chatId)
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoadingChat = false) }
                emitToast(e.message ?: "Failed to load chat")
            }
        }
    }

    private fun observeChatRelations(chatId: String) {
        chatObserversJob?.cancel()
        chatObserversJob = viewModelScope.launch {
            launch {
                repository.observePinsForChat(chatId).collect { p ->
                    _uiState.update { it.copy(pins = p) }
                }
            }
            launch {
                repository.observeTagsForChat(chatId).collect { t ->
                    _uiState.update { it.copy(tags = t) }
                }
            }
            launch {
                repository.observeHighlightsForChat(chatId).collect { h ->
                    _uiState.update { it.copy(highlights = h) }
                }
            }
        }
    }

    fun clearPendingScroll() {
        _uiState.update {
            it.copy(
                pendingScrollToMsgIndex = null,
                pendingScrollOffset = 0,
                pendingScrollInstant = false
            )
        }
    }

    fun saveReadingPosition(chatId: String, msgIndex: Int, offset: Int) {
        viewModelScope.launch {
            repository.saveReadingPosition(chatId, msgIndex, offset)
        }
    }

    fun clearFlashMsg() {
        _uiState.update { it.copy(flashMsgIndex = null) }
    }

    fun jumpToMessage(msgIndex: Int) {
        _uiState.update {
            it.copy(
                pendingScrollToMsgIndex = msgIndex,
                pendingScrollOffset = 0,
                pendingScrollInstant = false,
                flashMsgIndex = msgIndex,
                activeModal = ActiveModal.None
            )
        }
    }

    // Study Highlights
    private data class HighlightUndoSnapshot(
        val chatId: String,
        val highlights: List<TextHighlightEntity>
    )

    private val highlightUndoStack = ArrayDeque<HighlightUndoSnapshot>()

    private fun pushHighlightUndoSnapshot() {
        val chatId = _uiState.value.activeChatItem?.id ?: return
        highlightUndoStack.addLast(
            HighlightUndoSnapshot(chatId, _uiState.value.highlights.toList())
        )
        while (highlightUndoStack.size > 30) highlightUndoStack.removeFirst()
        _uiState.update { it.copy(canUndoHighlight = true) }
    }

    fun undoHighlight() {
        val snapshot = highlightUndoStack.removeLastOrNull() ?: return
        _uiState.update {
            it.copy(
                canUndoHighlight = highlightUndoStack.isNotEmpty(),
                selectedHighlightPopover = null
            )
        }
        viewModelScope.launch {
            repository.replaceHighlightsForChat(snapshot.chatId, snapshot.highlights)
        }
    }

    fun toggleHighlightMode() {
        _uiState.update {
            it.copy(
                highlightModeEnabled = !it.highlightModeEnabled,
                selectedHighlightPopover = null
            )
        }
    }

    fun setActiveHighlightColor(colorId: Int, customColorArgb: Long? = null) {
        settingsStore.update {
            it.copy(
                activeHighlightColorId = colorId.coerceIn(1, 6),
                activeHighlightCustomColorArgb = customColorArgb ?: it.activeHighlightCustomColorArgb
            )
        }
    }

    fun createHighlight(
        msgIndex: Int,
        section: String,
        blockIndex: Int,
        startOffset: Int,
        endOffset: Int,
        plainText: String,
        plainOffsetBase: Int = 0
    ) {
        val chatId = _uiState.value.activeChatItem?.id ?: return
        val colorId = _uiState.value.settings.activeHighlightColorId
        val customColorArgb = _uiState.value.settings.activeHighlightCustomColorArgb.takeIf { colorId == 6 }
        pushHighlightUndoSnapshot()
        viewModelScope.launch {
            repository.addOrMergeHighlight(
                chatId = chatId,
                msgIndex = msgIndex,
                section = section,
                blockIndex = blockIndex,
                startOffset = startOffset,
                endOffset = endOffset,
                colorId = colorId,
                customColorArgb = customColorArgb,
                blockPlainText = plainText,
                plainOffsetBase = plainOffsetBase
            )
        }
    }

    fun onHighlightTapped(highlight: TextHighlightEntity) {
        _uiState.update { it.copy(selectedHighlightPopover = highlight) }
    }

    fun dismissHighlightPopover() {
        _uiState.update { it.copy(selectedHighlightPopover = null) }
    }

    fun recolorSelectedHighlight(colorId: Int, customColorArgb: Long? = null) {
        val target = _uiState.value.selectedHighlightPopover ?: return
        if (target.colorId == colorId && target.customColorArgb == customColorArgb) return
        pushHighlightUndoSnapshot()
        viewModelScope.launch {
            repository.updateHighlightColor(target.id, colorId, customColorArgb)
            _uiState.update {
                it.copy(
                    selectedHighlightPopover = target.copy(
                        colorId = colorId,
                        customColorArgb = customColorArgb
                    )
                )
            }
        }
    }

    fun deleteSelectedHighlight() {
        val target = _uiState.value.selectedHighlightPopover ?: return
        pushHighlightUndoSnapshot()
        viewModelScope.launch {
            repository.deleteHighlight(target.id)
            _uiState.update { it.copy(selectedHighlightPopover = null) }
        }
    }

    // Fullscreen
    fun toggleFullscreen() {
        _uiState.update { it.copy(isFullscreen = !it.isFullscreen, selectedHighlightPopover = null) }
    }

    fun setFullscreen(enabled: Boolean) {
        _uiState.update { it.copy(isFullscreen = enabled, selectedHighlightPopover = null) }
    }

    // Modals
    fun openModal(modal: ActiveModal) {
        _uiState.update { it.copy(activeModal = modal, selectedHighlightPopover = null) }
    }

    fun closeModal() {
        _uiState.update { it.copy(activeModal = ActiveModal.None) }
    }

    // Chat Rename, Details, Branches, Cache, Delete
    fun renameChat(chatId: String, newName: String) {
        viewModelScope.launch {
            repository.setDisplayName(chatId, newName)
            val refreshed = repository.getChatItem(chatId)
            if (refreshed != null && _uiState.value.activeChatItem?.id == chatId) {
                _uiState.update { it.copy(activeChatItem = refreshed) }
            }
            closeModal()
        }
    }

    fun saveAiStudioUrl(chatId: String, url: String) {
        viewModelScope.launch {
            try {
                repository.setAiStudioUrl(chatId, url)
                val refreshed = repository.getChatItem(chatId)
                if (refreshed != null && _uiState.value.activeChatItem?.id == chatId) {
                    _uiState.update { it.copy(activeChatItem = refreshed) }
                }
                emitToast("URL saved")
            } catch (e: Exception) {
                emitToast(e.message ?: "Invalid URL")
            }
        }
    }

    fun evictChatCache(chatId: String) {
        viewModelScope.launch {
            repository.evictCache(chatId)
            emitToast("Removed from cache")
        }
    }

    fun deleteLocalChat(chatId: String) {
        viewModelScope.launch {
            repository.deleteLocalChat(chatId)
            if (_uiState.value.activeChatItem?.id == chatId) {
                chatObserversJob?.cancel()
                _uiState.update {
                    it.copy(
                        activeChatItem = null,
                        activeChatData = null,
                        pins = emptyList(),
                        tags = emptyList(),
                        highlights = emptyList(),
                        chatMode = it.chatMode.copy(enabled = false, isNewDraft = false)
                    )
                }
            }
            emitToast("Local chat deleted")
        }
    }

    // Pins & Tags
    fun togglePin(msg: ChatMessage) {
        val chatId = _uiState.value.activeChatItem?.id ?: return
        viewModelScope.launch {
            val pinned = repository.togglePin(chatId, msg.index, msg.text, msg.role)
            emitToast(if (pinned) "Pinned #${msg.index + 1}" else "Unpinned #${msg.index + 1}")
        }
    }

    fun toggleTag(msg: ChatMessage, letter: String) {
        val chatId = _uiState.value.activeChatItem?.id ?: return
        viewModelScope.launch {
            repository.toggleTag(chatId, msg.index, letter, msg.text, msg.role, msg.createTime)
        }
    }

    // Branch & Safe Delete / Multi-select
    fun branchUpTo(msgIndex: Int) {
        val chatId = _uiState.value.activeChatItem?.id ?: return
        viewModelScope.launch {
            try {
                val (newItem, newData) = repository.createLocalBranch(chatId, msgIndex)
                _uiState.update {
                    it.copy(
                        activeChatItem = newItem,
                        activeChatData = newData,
                        activeModal = ActiveModal.None
                    )
                }
                observeChatRelations(newItem.id)
                emitToast("Local branch created: ${newItem.effectiveName}")
            } catch (e: Exception) {
                emitToast(e.message ?: "Branch failed")
            }
        }
    }

    fun toggleEditMode(enabled: Boolean? = null) {
        _uiState.update {
            val next = enabled ?: !it.editMode
            it.copy(
                editMode = next,
                selectedMsgIndices = if (!next) emptySet() else it.selectedMsgIndices,
                rangeStartIndex = if (!next) null else it.rangeStartIndex
            )
        }
    }

    fun toggleSelectMessage(msgIndex: Int) {
        _uiState.update { st ->
            val next = st.selectedMsgIndices.toMutableSet()
            if (!next.add(msgIndex)) next.remove(msgIndex)
            st.copy(selectedMsgIndices = next)
        }
    }

    fun selectAllMessages() {
        val indices = _uiState.value.activeChatData?.messages?.map { it.index }?.toSet().orEmpty()
        _uiState.update { it.copy(selectedMsgIndices = indices) }
    }

    fun clearSelectedMessages() {
        _uiState.update { it.copy(selectedMsgIndices = emptySet(), rangeStartIndex = null) }
    }

    fun setRangeStart(msgIndex: Int) {
        _uiState.update { it.copy(rangeStartIndex = msgIndex, activeModal = ActiveModal.None) }
        emitToast("Range start set at #${msgIndex + 1}")
    }

    fun deleteRangeTo(endIndex: Int) {
        val start = _uiState.value.rangeStartIndex ?: return
        val lo = minOf(start, endIndex)
        val hi = maxOf(start, endIndex)
        val indices = (lo..hi).toSet()
        deleteMessages(indices)
    }

    fun deleteMessages(indices: Set<Int>) {
        val chatId = _uiState.value.activeChatItem?.id ?: return
        if (indices.isEmpty()) return
        viewModelScope.launch {
            try {
                val (newItem, newData, cloned) = repository.deleteMessagesSafely(chatId, indices)
                _uiState.update {
                    it.copy(
                        activeChatItem = newItem,
                        activeChatData = newData,
                        editMode = false,
                        selectedMsgIndices = emptySet(),
                        rangeStartIndex = null,
                        activeModal = ActiveModal.None
                    )
                }
                observeChatRelations(newItem.id)
                emitToast(if (cloned) "Created Local copy: ${newItem.effectiveName}" else "Deleted ${indices.size} message(s)")
            } catch (e: Exception) {
                emitToast(e.message ?: "Delete failed")
            }
        }
    }

    // Playlists
    fun createPlaylist(name: String, color: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                repository.createPlaylist(name, color)
            } catch (e: Exception) {
                emitToast("Playlist exists or invalid")
            }
        }
    }

    fun renamePlaylist(id: Int, name: String, color: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.renamePlaylist(id, name, color) }
    }

    fun deletePlaylist(id: Int) {
        viewModelScope.launch {
            repository.deletePlaylist(id)
            if (_uiState.value.filter.playlistId == id) {
                updateFilter { it.copy(playlistId = null) }
            }
        }
    }

    fun setChatInPlaylist(playlistId: Int, chatId: String, included: Boolean) {
        viewModelScope.launch { repository.setChatInPlaylist(playlistId, chatId, included) }
    }

    // Clipboard & Export Markdown
    fun copyText(text: String, toastLabel: String = "Copied") {
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Studio Reader", text))
        emitToast(toastLabel)
    }

    fun buildActiveMarkdown(): Pair<String, String>? {
        val item = _uiState.value.activeChatItem ?: return null
        val data = _uiState.value.activeChatData ?: return null
        val md = ChatParser.exportChatToMarkdown(data, item.effectiveName, _uiState.value.settings.showThoughts)
        val safeName = item.effectiveName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "chat" }
        return "$safeName.md" to md
    }

    fun saveMarkdownToUri(uri: Uri) {
        val (_, md) = buildActiveMarkdown() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(md.toByteArray(Charsets.UTF_8))
                }
                emitToast("Markdown exported")
            } catch (e: Exception) {
                emitToast("Export failed: ${e.message}")
            }
        }
    }

    // Live Gemini API Chat Mode
    fun startNewApiChat() {
        val s = settingsStore.settings.value
        chatObserversJob?.cancel()
        _uiState.update {
            it.copy(
                activeChatItem = null,
                activeChatData = null,
                pins = emptyList(),
                tags = emptyList(),
                highlights = emptyList(),
                editMode = false,
                selectedMsgIndices = emptySet(),
                chatMode = it.chatMode.copy(
                    enabled = true,
                    isNewDraft = true,
                    modelId = s.chatDefaultModel,
                    thinkingMode = s.chatThinkingMode,
                    thinkingBudget = s.chatThinkingBudget,
                    streamEnabled = s.chatStreamEnabled,
                    searchEnabled = s.chatToolSearch,
                    urlContextEnabled = s.chatToolUrlContext,
                    codeExecutionEnabled = s.chatToolCodeExecution,
                    hiddenMetaEnabled = s.chatHiddenContext,
                    temperature = s.chatTemperature,
                    maxOutputTokens = s.chatMaxOutputTokens,
                    errorBanner = ""
                )
            )
        }
    }

    fun toggleChatMode() {
        val s = settingsStore.settings.value
        _uiState.update { st ->
            val enabling = !st.chatMode.enabled
            val hasChat = st.activeChatItem != null
            st.copy(
                chatMode = st.chatMode.copy(
                    enabled = enabling,
                    isNewDraft = enabling && !hasChat,
                    modelId = if (enabling) s.chatDefaultModel else st.chatMode.modelId,
                    systemInstruction = if (enabling && hasChat) st.activeChatData?.systemInstruction.orEmpty() else st.chatMode.systemInstruction,
                    errorBanner = ""
                )
            )
        }
    }

    fun updateChatMode(transform: (ChatModeDraftState) -> ChatModeDraftState) {
        _uiState.update { it.copy(chatMode = transform(it.chatMode)) }
    }

    fun addPickedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val newOnes = uris.mapNotNull { uri ->
                var name = "image.jpg"
                var size = 0L
                val mime = appContext.contentResolver.getType(uri) ?: "image/jpeg"
                try {
                    appContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (c.moveToFirst()) {
                            if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                            if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                        }
                    }
                } catch (_: Exception) {
                }
                ComposerImageAttachment(
                    id = UUID.randomUUID().toString(),
                    uri = uri,
                    name = name,
                    mimeType = mime,
                    sizeBytes = size
                )
            }
            _uiState.update { st ->
                st.copy(chatMode = st.chatMode.copy(attachedImages = st.chatMode.attachedImages + newOnes))
            }
        }
    }

    fun removeAttachedImage(id: String) {
        _uiState.update { st ->
            st.copy(chatMode = st.chatMode.copy(attachedImages = st.chatMode.attachedImages.filterNot { it.id == id }))
        }
    }

    fun stopStreaming() {
        cancelStreamFlag.set(true)
        streamJob?.cancel()
    }

    fun sendChatMessage() {
        val st = _uiState.value
        val cm = st.chatMode
        if (st.streaming.isSending) return

        val promptText = cm.composerText.trim()
        val images = cm.attachedImages
        if (promptText.isEmpty() && images.isEmpty()) return

        val apiKey = settingsStore.settings.value.geminiApiKey.trim()
        if (apiKey.isEmpty()) {
            _uiState.update { it.copy(chatMode = it.chatMode.copy(errorBanner = "Gemini API key is not set. Open Settings → API & Usage.")) }
            return
        }

        val modelId = cm.modelId.trim().ifEmpty { settingsStore.settings.value.chatDefaultModel }
        val runSettings = RunSettings(
            model = modelId,
            temperature = cm.temperature.trim().toDoubleOrNull(),
            maxOutputTokens = cm.maxOutputTokens.takeIf { it > 0 },
            thinkingBudget = if (cm.thinkingMode == "budget") cm.thinkingBudget else if (cm.thinkingMode == "off") 0 else null,
            thinkingLevel = if (cm.thinkingMode in listOf("minimal", "low", "medium", "high", "extra_high")) cm.thinkingMode.uppercase() else null,
            enableCodeExecution = cm.codeExecutionEnabled,
            enableSearchAsATool = cm.searchEnabled,
            enableBrowseAsATool = cm.urlContextEnabled
        )

        cancelStreamFlag.set(false)
        streamJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    chatMode = it.chatMode.copy(errorBanner = "", composerText = "", attachedImages = emptyList()),
                    streaming = StreamingState(
                        isSending = true,
                        pendingUserText = promptText,
                        pendingImageCount = images.size
                    )
                )
            }
            try {
                // 1) Prepare image parts (inline <= 15 MB or Files API > 15 MB)
                val imgParts = images.map { geminiService.prepareImagePart(apiKey, it) }

                // 2) Ensure we have a safe local chat
                val existingItem = _uiState.value.activeChatItem
                val (localItem, localData) = when {
                    existingItem == null || cm.isNewDraft -> {
                        repository.createEmptyLocalChat(
                            titleHint = repository.deriveLocalTitle(promptText.ifBlank { "Image Chat" }),
                            runSettings = runSettings,
                            systemInstruction = cm.systemInstruction
                        )
                    }
                    existingItem.itemType != "local_chat" -> {
                        val (clonedItem, clonedData, _) = repository.cloneChatToLocalCopy(
                            existingItem.id,
                            runSettingsOverride = runSettings,
                            systemInstructionOverride = cm.systemInstruction
                        )
                        emitToast("Created Local copy: ${clonedItem.effectiveName}")
                        clonedItem to clonedData
                    }
                    else -> existingItem to (_uiState.value.activeChatData ?: repository.loadChat(existingItem.id).second)
                }

                _uiState.update {
                    it.copy(
                        activeChatItem = localItem,
                        activeChatData = localData,
                        chatMode = it.chatMode.copy(isNewDraft = false)
                    )
                }
                observeChatRelations(localItem.id)

                val hiddenLine = if (cm.hiddenMetaEnabled) {
                    geminiService.buildHiddenContextLine(
                        model = modelId,
                        thinkingMode = cm.thinkingMode,
                        thinkingBudget = cm.thinkingBudget,
                        searchEnabled = cm.searchEnabled,
                        urlContextEnabled = cm.urlContextEnabled,
                        codeExecutionEnabled = cm.codeExecutionEnabled,
                        streamEnabled = cm.streamEnabled
                    )
                } else ""

                val userMsg = ChatMessage(
                    index = localData.messages.size,
                    role = "user",
                    text = promptText,
                    createTime = ChatParser.utcIsoNow(),
                    hiddenContextApplied = hiddenLine.isNotEmpty(),
                    hiddenContextText = hiddenLine,
                    uploadedImageCount = images.size
                )

                val contents = geminiService.buildContents(
                    historyMessages = localData.messages,
                    newUserText = promptText,
                    newUserImageParts = imgParts,
                    hiddenContextLine = hiddenLine
                )
                val body = geminiService.buildRequestBody(
                    contents = contents,
                    systemInstruction = cm.systemInstruction,
                    thinkingMode = cm.thinkingMode,
                    thinkingBudget = cm.thinkingBudget,
                    temperature = cm.temperature,
                    maxOutputTokens = cm.maxOutputTokens,
                    searchEnabled = cm.searchEnabled,
                    urlContextEnabled = cm.urlContextEnabled,
                    codeExecutionEnabled = cm.codeExecutionEnabled
                )

                val finalModelMsg: ChatMessage = if (cm.streamEnabled) {
                    var resultMsg: ChatMessage? = null
                    geminiService.generateStream(apiKey, modelId, body, cancelStreamFlag).collect { ev ->
                        when (ev) {
                            is StreamEvent.TextDelta -> _uiState.update {
                                it.copy(streaming = it.streaming.copy(text = it.streaming.text + ev.delta))
                            }
                            is StreamEvent.ThoughtDelta -> _uiState.update {
                                it.copy(streaming = it.streaming.copy(thought = it.streaming.thought + ev.delta))
                            }
                            is StreamEvent.ToolOutput -> _uiState.update {
                                it.copy(streaming = it.streaming.copy(toolCodes = it.streaming.toolCodes + ev.output))
                            }
                            is StreamEvent.Cancelled -> resultMsg = ev.partialMessage
                            is StreamEvent.Done -> resultMsg = ev.message
                        }
                    }
                    resultMsg ?: ChatMessage(index = 0, role = "model", text = _uiState.value.streaming.text)
                } else {
                    geminiService.generate(apiKey, modelId, body)
                }

                val (updatedItem, updatedData) = repository.appendMessagesToLocalChat(
                    chatId = localItem.id,
                    newMessages = listOf(userMsg, finalModelMsg),
                    runSettingsUpdate = runSettings,
                    systemInstruction = cm.systemInstruction
                )
                _uiState.update {
                    it.copy(
                        activeChatItem = updatedItem,
                        activeChatData = updatedData,
                        pendingScrollToMsgIndex = updatedData.messages.lastIndex.coerceAtLeast(0),
                        streaming = StreamingState()
                    )
                }
            } catch (e: GeminiApiException) {
                _uiState.update {
                    it.copy(
                        streaming = StreamingState(),
                        chatMode = it.chatMode.copy(
                            composerText = promptText,
                            attachedImages = images,
                            errorBanner = e.message ?: "Gemini API error"
                        )
                    )
                }
            } catch (e: Exception) {
                if (cancelStreamFlag.get()) {
                    _uiState.update { it.copy(streaming = StreamingState()) }
                    emitToast("Generation stopped")
                } else {
                    _uiState.update {
                        it.copy(
                            streaming = StreamingState(),
                            chatMode = it.chatMode.copy(
                                composerText = promptText,
                                attachedImages = images,
                                errorBanner = e.message ?: "Request failed"
                            )
                        )
                    }
                }
            }
        }
    }

    fun testAndListRemoteModels(apiKey: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(remoteModelsLoading = true, remoteModelsMessage = "") }
            try {
                val list = geminiService.listRemoteModels(apiKey)
                _uiState.update {
                    it.copy(
                        remoteModelsLoading = false,
                        remoteModels = list,
                        remoteModelsMessage = "Key valid — ${list.size} models available"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        remoteModelsLoading = false,
                        remoteModels = emptyList(),
                        remoteModelsMessage = e.message ?: "Failed to verify key"
                    )
                }
            }
        }
    }

    fun resetUsageToday() {
        viewModelScope.launch(Dispatchers.IO) {
            usageTracker.resetToday()
            emitToast("Today's usage reset")
        }
    }

    fun refreshUsageSnapshot() {
        viewModelScope.launch(Dispatchers.IO) {
            usageTracker.refreshSnapshot()
        }
    }

    // Full backup export / import
    fun exportFullBackup(uri: Uri) {
        if (_uiState.value.backupBusy) return
        val arabic = settingsStore.settings.value.language == "ar"
        _uiState.update {
            it.copy(
                backupBusy = true,
                backupMessage = if (arabic) "جارٍ إنشاء النسخة الاحتياطية الكاملة…" else "Creating full backup…"
            )
        }
        viewModelScope.launch {
            try {
                stopStreaming()
                withContext(Dispatchers.IO) { settingsStore.flush() }
                val result = backupManager.exportTo(uri)
                val sizeMb = result.totalBytes / (1024.0 * 1024.0)
                val message = if (arabic) {
                    "اكتمل التصدير: ${result.fileCount} ملفًا، %.1f MB قبل الضغط".format(sizeMb)
                } else {
                    "Backup exported: ${result.fileCount} files, %.1f MB before compression".format(sizeMb)
                }
                _uiState.update { it.copy(backupBusy = false, backupMessage = message) }
                emitToast(message)
            } catch (e: Exception) {
                val message = if (arabic) {
                    "فشل التصدير: ${e.message ?: "خطأ غير معروف"}"
                } else {
                    "Backup export failed: ${e.message ?: "Unknown error"}"
                }
                _uiState.update { it.copy(backupBusy = false, backupMessage = message) }
                emitToast(message)
            }
        }
    }

    fun importFullBackup(uri: Uri) {
        if (_uiState.value.backupBusy) return
        val arabic = settingsStore.settings.value.language == "ar"
        _uiState.update {
            it.copy(
                backupBusy = true,
                backupMessage = if (arabic) {
                    "جارٍ استيراد النسخة الاحتياطية… سيُعاد تشغيل التطبيق بعد الانتهاء"
                } else {
                    "Importing backup… The app will restart when finished"
                }
            )
        }
        viewModelScope.launch {
            try {
                stopStreaming()
                chatObserversJob?.cancel()
                searchJob?.cancel()
                backupManager.importFrom(uri)
                restartApp()
            } catch (e: Exception) {
                val message = if (arabic) {
                    "فشل الاستيراد: ${e.message ?: "خطأ غير معروف"}"
                } else {
                    "Backup import failed: ${e.message ?: "Unknown error"}"
                }
                _uiState.update { it.copy(backupBusy = false, backupMessage = message) }
                emitToast(message)
            }
        }
    }

    private fun restartApp() {
        val launchIntent = appContext.packageManager
            .getLaunchIntentForPackage(appContext.packageName)
            ?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        if (launchIntent != null) {
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                9911,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.set(
                AlarmManager.RTC,
                System.currentTimeMillis() + 350L,
                pendingIntent
            )
        }
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(0)
    }
}
