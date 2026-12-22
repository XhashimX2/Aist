package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.db.ChatItemEntity
import com.example.data.db.ChatItemWithHighlightCount
import com.example.data.db.HighlightHubRow
import com.example.data.db.MessageTagEntity
import com.example.data.db.PinnedMessageEntity
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistItemEntity
import com.example.data.db.PlaylistWithCount
import com.example.data.db.ReaderDatabase
import com.example.data.db.SubfolderSummary
import com.example.data.db.TagCountRow
import com.example.data.db.TaggedMessageRow
import com.example.data.db.TextHighlightEntity
import com.example.data.model.ChatData
import com.example.data.model.ChatMessage
import com.example.data.model.RunSettings
import com.example.data.parser.ChatParser
import com.example.data.saf.SafFolderScanner
import com.example.data.saf.ScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ReaderRepository(
    private val context: Context,
    private val db: ReaderDatabase,
    private val scanner: SafFolderScanner
) {
    private val cacheDir: File = File(context.filesDir, "chat_cache").apply { mkdirs() }
    private val localChatsDir: File = File(context.filesDir, "local_chats").apply { mkdirs() }

    private val chatLocksGuard = Any()
    private val chatLocks = mutableMapOf<String, Mutex>()

    private fun getChatLock(chatId: String): Mutex = synchronized(chatLocksGuard) {
        chatLocks.getOrPut(chatId) { Mutex() }
    }

    private fun cacheFile(chatId: String): File = File(cacheDir, "$chatId.json")
    private fun localFile(chatId: String): File = File(localChatsDir, "$chatId.json")

    private fun writeAtomic(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    // Reactive streams
    fun observeItemsLightweight(): Flow<List<ChatItemWithHighlightCount>> =
        db.chatItemDao().observeAllItemsLightweight()

    fun observeSubfolders(): Flow<List<SubfolderSummary>> = db.chatItemDao().observeSubfolders()
    fun observePlaylists(): Flow<List<PlaylistWithCount>> = db.playlistDao().observePlaylists()
    fun observeAllPlaylistLinks(): Flow<List<PlaylistItemEntity>> = db.playlistDao().observeAllPlaylistLinks()
    fun observePinsForChat(chatId: String): Flow<List<PinnedMessageEntity>> = db.pinDao().observePinsForChat(chatId)
    fun observeTagsForChat(chatId: String): Flow<List<MessageTagEntity>> = db.tagDao().observeTagsForChat(chatId)
    fun observeAllTaggedRows(): Flow<List<TaggedMessageRow>> = db.tagDao().observeAllTaggedRows()
    fun observeTagCounts(): Flow<List<TagCountRow>> = db.tagDao().observeTagCounts()
    fun observeHighlightsForChat(chatId: String): Flow<List<TextHighlightEntity>> =
        db.highlightDao().observeHighlightsForChat(chatId)
    fun observeAllHighlights(): Flow<List<HighlightHubRow>> = db.highlightDao().observeAllHighlights()

    suspend fun scanRootFolder(treeUriString: String): ScanResult = scanner.scanRootFolder(treeUriString)

    fun resolveFolderName(treeUri: Uri): String = scanner.resolveFolderDisplayName(treeUri)

    suspend fun searchItemIds(query: String, inName: Boolean, inContent: Boolean): Set<String> =
        withContext(Dispatchers.IO) {
            val q = query.trim().lowercase()
            if (q.isEmpty() || (!inName && !inContent)) return@withContext emptySet()
            val pattern = "%$q%"
            val hits = mutableSetOf<String>()
            if (inName) hits.addAll(db.chatItemDao().searchIdsByName(pattern))
            if (inContent) hits.addAll(db.chatItemDao().searchIdsByContent(pattern))
            hits
        }

    suspend fun getChatItem(chatId: String): ChatItemEntity? = withContext(Dispatchers.IO) {
        db.chatItemDao().getItemById(chatId)
    }

    suspend fun markChatOpened(chatId: String, now: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            db.chatItemDao().updateLastOpened(chatId, now)
        }

    suspend fun saveReadingPosition(chatId: String, msgIndex: Int, offset: Int) =
        withContext(Dispatchers.IO) {
            db.chatItemDao().updateReadingPosition(
                chatId,
                msgIndex.coerceAtLeast(0),
                offset.coerceAtLeast(0)
            )
        }

    suspend fun loadChat(chatId: String, forceRefresh: Boolean = false): Pair<ChatItemEntity, ChatData> =
        withContext(Dispatchers.IO) {
            val lock = getChatLock(chatId)
            lock.withLock {
                var item = db.chatItemDao().getItemById(chatId)
                    ?: throw IllegalStateException("Chat not found")

                if (item.itemType == "local_chat") {
                    val f = item.cachePath?.let { File(it) } ?: localFile(chatId)
                    if (!f.exists()) throw IllegalStateException("Local chat file missing")
                    val data = ChatParser.chatDataFromCacheJson(f.readText(Charsets.UTF_8), chatId)
                    return@withLock item to data
                }

                val targetCache = item.cachePath?.let { File(it) } ?: cacheFile(chatId)
                val needsParse = forceRefresh || !item.isCached || !targetCache.exists() || item.needsUpdate
                if (needsParse) {
                    val uri = Uri.parse(item.sourceUri)
                    val rawBytes = try {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    } catch (e: Exception) {
                        if (item.isCached && targetCache.exists()) {
                            val cachedData = ChatParser.chatDataFromCacheJson(targetCache.readText(Charsets.UTF_8), chatId)
                            return@withLock item to cachedData
                        }
                        throw IllegalStateException("Could not read file: ${e.message ?: "Access denied"}")
                    }
                    if (rawBytes == null) {
                        if (item.isCached && targetCache.exists()) {
                            val cachedData = ChatParser.chatDataFromCacheJson(targetCache.readText(Charsets.UTF_8), chatId)
                            return@withLock item to cachedData
                        }
                        throw IllegalStateException("Source file is no longer accessible.")
                    }
                    val rawText = rawBytes.toString(Charsets.UTF_8)
                    val (parsedChat, meta) = ChatParser.parseRawAiStudioJson(rawText, chatId, item.mtime)
                    writeAtomic(targetCache, ChatParser.chatDataToCacheJson(parsedChat))
                    db.chatItemDao().updateCacheMetadata(
                        id = chatId,
                        cachePath = targetCache.absolutePath,
                        cachedSize = item.fileSize,
                        cachedMtime = item.mtime,
                        model = meta.model,
                        totalTokens = meta.totalTokens,
                        messageCount = meta.messageCount,
                        firstMsgTime = meta.firstMsgTime,
                        lastMsgTime = meta.lastMsgTime,
                        searchText = meta.searchText,
                        now = System.currentTimeMillis()
                    )
                    item = db.chatItemDao().getItemById(chatId) ?: item
                    return@withLock item to parsedChat
                }

                val data = ChatParser.chatDataFromCacheJson(targetCache.readText(Charsets.UTF_8), chatId)
                item to data
            }
        }

    suspend fun evictCache(chatId: String) = withContext(Dispatchers.IO) {
        val item = db.chatItemDao().getItemById(chatId) ?: return@withContext
        if (item.itemType == "local_chat") return@withContext
        item.cachePath?.let { File(it).delete() }
        cacheFile(chatId).delete()
        db.chatItemDao().clearCache(chatId, System.currentTimeMillis())
    }

    suspend fun setDisplayName(chatId: String, name: String) = withContext(Dispatchers.IO) {
        val cleaned = name.trim().takeIf { it.isNotEmpty() }
        db.chatItemDao().setDisplayName(chatId, cleaned, System.currentTimeMillis())
    }

    suspend fun setAiStudioUrl(chatId: String, url: String) = withContext(Dispatchers.IO) {
        val cleaned = url.trim()
        if (cleaned.isNotEmpty() && !cleaned.startsWith("http://") && !cleaned.startsWith("https://")) {
            throw IllegalArgumentException("URL must start with http:// or https://")
        }
        db.chatItemDao().setAiStudioUrl(chatId, cleaned, System.currentTimeMillis())
    }

    suspend fun getBranches(chatId: String): List<ChatItemEntity> = withContext(Dispatchers.IO) {
        val target = db.chatItemDao().getItemById(chatId) ?: return@withContext emptyList()
        val base = ChatParser.stripBranchPrefixes(target.fileName)
        if (base.isEmpty()) return@withContext listOf(target)
        db.chatItemDao().getAllItemsOnce()
            .filter {
                ChatParser.stripBranchPrefixes(it.fileName) == base ||
                    it.parentChatId == chatId ||
                    (target.parentChatId.isNotEmpty() && it.id == target.parentChatId)
            }
            .sortedByDescending { it.lastMsgTime.ifEmpty { it.fileName } }
    }

    private suspend fun makeUniqueLocalName(baseName: String): String {
        val existing = db.chatItemDao().getAllItemsOnce()
            .filter { it.itemType == "local_chat" }
            .map { it.fileName.lowercase() }
            .toSet()
        if (baseName.lowercase() !in existing) return baseName
        var n = 2
        while ("$baseName ($n)".lowercase() in existing) n++
        return "$baseName ($n)"
    }

    fun deriveLocalTitle(promptText: String): String {
        val cleaned = promptText.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return "Local Chat"
        val snippet = if (cleaned.length > 44) cleaned.take(44).trimEnd(' ', '.', ',', ';', ':') + "..." else cleaned
        return "Local $snippet"
    }

    suspend fun createEmptyLocalChat(
        titleHint: String,
        runSettings: RunSettings,
        systemInstruction: String
    ): Pair<ChatItemEntity, ChatData> = withContext(Dispatchers.IO) {
        val newId = "local_${UUID.randomUUID().toString().replace("-", "")}"
        val name = makeUniqueLocalName(titleHint.ifBlank { "Local Chat" })
        val nowIso = ChatParser.utcIsoNow()
        val data = ChatData(
            id = newId,
            formatVersion = 1,
            runSettings = runSettings,
            systemInstruction = systemInstruction,
            firstMsgTime = nowIso,
            lastMsgTime = nowIso,
            messages = emptyList()
        )
        val target = localFile(newId)
        writeAtomic(target, ChatParser.chatDataToCacheJson(data))
        val now = System.currentTimeMillis()
        val entity = ChatItemEntity(
            id = newId,
            sourceUri = target.absolutePath,
            subfolder = "LOCAL",
            fileName = name,
            itemType = "local_chat",
            fileSize = target.length(),
            mtime = now,
            isCached = true,
            cachedSize = target.length(),
            cachedMtime = now,
            cachePath = target.absolutePath,
            sourceAvailable = true,
            model = runSettings.model,
            firstMsgTime = nowIso,
            lastMsgTime = nowIso,
            originType = "local",
            createdAt = now,
            updatedAt = now
        )
        db.chatItemDao().upsertItem(entity)
        entity to data
    }

    private suspend fun copyRelations(srcChatId: String, dstChatId: String, indexMap: Map<Int, Int>) {
        val now = System.currentTimeMillis()
        val pins = db.pinDao().getPinsForChat(srcChatId).mapNotNull { p ->
            indexMap[p.msgIndex]?.let { newIdx -> p.copy(chatId = dstChatId, msgIndex = newIdx, createdAt = now) }
        }
        if (pins.isNotEmpty()) db.pinDao().insertPins(pins)

        val tags = db.tagDao().getTagsForChat(srcChatId).mapNotNull { t ->
            indexMap[t.msgIndex]?.let { newIdx -> t.copy(chatId = dstChatId, msgIndex = newIdx, createdAt = now) }
        }
        if (tags.isNotEmpty()) db.tagDao().insertTags(tags)

        val highlights = db.highlightDao().getHighlightsForChat(srcChatId).mapNotNull { h ->
            indexMap[h.msgIndex]?.let { newIdx ->
                h.copy(id = 0L, chatId = dstChatId, msgIndex = newIdx, createdAt = now)
            }
        }
        if (highlights.isNotEmpty()) db.highlightDao().insertHighlights(highlights)

        db.playlistDao().copyPlaylistsToChat(srcChatId, dstChatId, now)
    }

    private suspend fun remapRelations(chatId: String, indexMap: Map<Int, Int>) {
        val pins = db.pinDao().getPinsForChat(chatId).mapNotNull { p ->
            indexMap[p.msgIndex]?.let { newIdx -> p.copy(msgIndex = newIdx) }
        }
        db.pinDao().clearPinsForChat(chatId)
        if (pins.isNotEmpty()) db.pinDao().insertPins(pins)

        val tags = db.tagDao().getTagsForChat(chatId).mapNotNull { t ->
            indexMap[t.msgIndex]?.let { newIdx -> t.copy(msgIndex = newIdx) }
        }
        db.tagDao().clearTagsForChat(chatId)
        if (tags.isNotEmpty()) db.tagDao().insertTags(tags)

        val highlights = db.highlightDao().getHighlightsForChat(chatId).mapNotNull { h ->
            indexMap[h.msgIndex]?.let { newIdx -> h.copy(id = 0L, msgIndex = newIdx) }
        }
        db.highlightDao().clearHighlightsForChat(chatId)
        if (highlights.isNotEmpty()) db.highlightDao().insertHighlights(highlights)
    }

    suspend fun cloneChatToLocalCopy(
        chatId: String,
        runSettingsOverride: RunSettings? = null,
        systemInstructionOverride: String? = null
    ): Triple<ChatItemEntity, ChatData, Boolean> = withContext(Dispatchers.IO) {
        val (srcItem, srcData) = loadChat(chatId)
        if (srcItem.itemType == "local_chat") return@withContext Triple(srcItem, srcData, false)

        val newId = "local_${UUID.randomUUID().toString().replace("-", "")}"
        val localName = makeUniqueLocalName("Local ${srcItem.effectiveName}")
        val rawUpdated = srcData.copy(
            id = newId,
            runSettings = runSettingsOverride ?: srcData.runSettings,
            systemInstruction = systemInstructionOverride ?: srcData.systemInstruction
        )
        val (newData, meta) = ChatParser.recalcChat(rawUpdated)
        val target = localFile(newId)
        writeAtomic(target, ChatParser.chatDataToCacheJson(newData))
        val now = System.currentTimeMillis()
        val entity = ChatItemEntity(
            id = newId,
            sourceUri = target.absolutePath,
            subfolder = "LOCAL",
            fileName = localName,
            itemType = "local_chat",
            fileSize = target.length(),
            mtime = now,
            isCached = true,
            cachedSize = target.length(),
            cachedMtime = now,
            cachePath = target.absolutePath,
            sourceAvailable = true,
            model = meta.model,
            totalTokens = meta.totalTokens,
            messageCount = meta.messageCount,
            firstMsgTime = meta.firstMsgTime,
            lastMsgTime = meta.lastMsgTime,
            aiStudioUrl = srcItem.aiStudioUrl,
            parentChatId = chatId,
            originType = "local",
            searchText = meta.searchText,
            createdAt = now,
            updatedAt = now
        )
        db.chatItemDao().upsertItem(entity)
        val identityMap = srcData.messages.indices.associateWith { it }
        copyRelations(chatId, newId, identityMap)
        Triple(entity, newData, true)
    }

    suspend fun createLocalBranch(chatId: String, upToIndex: Int): Pair<ChatItemEntity, ChatData> =
        withContext(Dispatchers.IO) {
            val (srcItem, srcData) = loadChat(chatId)
            if (srcData.messages.isEmpty()) throw IllegalStateException("Cannot branch an empty chat")
            val cut = upToIndex.coerceIn(0, srcData.messages.lastIndex)
            val sliced = srcData.messages.take(cut + 1)
            val indexMap = sliced.indices.associateWith { it }

            val newId = "local_${UUID.randomUUID().toString().replace("-", "")}"
            val baseLabel = srcItem.effectiveName
            val stripped = if (baseLabel.lowercase().startsWith("local ")) baseLabel.substring(6).trim() else baseLabel
            val branchName = makeUniqueLocalName("Local Branch of $stripped")

            val (newData, meta) = ChatParser.recalcChat(srcData.copy(id = newId, messages = sliced))
            val target = localFile(newId)
            writeAtomic(target, ChatParser.chatDataToCacheJson(newData))
            val now = System.currentTimeMillis()
            val entity = ChatItemEntity(
                id = newId,
                sourceUri = target.absolutePath,
                subfolder = "LOCAL",
                fileName = branchName,
                itemType = "local_chat",
                fileSize = target.length(),
                mtime = now,
                isCached = true,
                cachedSize = target.length(),
                cachedMtime = now,
                cachePath = target.absolutePath,
                sourceAvailable = true,
                model = meta.model,
                totalTokens = meta.totalTokens,
                messageCount = meta.messageCount,
                firstMsgTime = meta.firstMsgTime,
                lastMsgTime = meta.lastMsgTime,
                aiStudioUrl = srcItem.aiStudioUrl,
                parentChatId = chatId,
                originType = "local",
                searchText = meta.searchText,
                createdAt = now,
                updatedAt = now
            )
            db.chatItemDao().upsertItem(entity)
            copyRelations(chatId, newId, indexMap)
            entity to newData
        }

    suspend fun deleteMessagesSafely(
        chatId: String,
        indicesToDelete: Set<Int>
    ): Triple<ChatItemEntity, ChatData, Boolean> = withContext(Dispatchers.IO) {
        if (indicesToDelete.isEmpty()) throw IllegalArgumentException("No messages selected")
        val (srcItem, srcData) = loadChat(chatId)
        val kept = mutableListOf<ChatMessage>()
        val indexMap = mutableMapOf<Int, Int>()
        srcData.messages.forEachIndexed { idx, msg ->
            if (msg.index !in indicesToDelete && idx !in indicesToDelete) {
                indexMap[msg.index] = kept.size
                kept.add(msg)
            }
        }

        if (srcItem.itemType == "local_chat") {
            val (updated, meta) = ChatParser.recalcChat(srcData.copy(messages = kept))
            val target = srcItem.cachePath?.let { File(it) } ?: localFile(chatId)
            writeAtomic(target, ChatParser.chatDataToCacheJson(updated))
            val now = System.currentTimeMillis()
            db.chatItemDao().updateCacheMetadata(
                id = chatId,
                cachePath = target.absolutePath,
                cachedSize = target.length(),
                cachedMtime = now,
                model = meta.model,
                totalTokens = meta.totalTokens,
                messageCount = meta.messageCount,
                firstMsgTime = meta.firstMsgTime,
                lastMsgTime = meta.lastMsgTime,
                searchText = meta.searchText,
                now = now
            )
            remapRelations(chatId, indexMap)
            return@withContext Triple(db.chatItemDao().getItemById(chatId) ?: srcItem, updated, false)
        }

        val newId = "local_${UUID.randomUUID().toString().replace("-", "")}"
        val localName = makeUniqueLocalName("Local ${srcItem.effectiveName}")
        val (newData, meta) = ChatParser.recalcChat(srcData.copy(id = newId, messages = kept))
        val target = localFile(newId)
        writeAtomic(target, ChatParser.chatDataToCacheJson(newData))
        val now = System.currentTimeMillis()
        val entity = ChatItemEntity(
            id = newId,
            sourceUri = target.absolutePath,
            subfolder = "LOCAL",
            fileName = localName,
            itemType = "local_chat",
            fileSize = target.length(),
            mtime = now,
            isCached = true,
            cachedSize = target.length(),
            cachedMtime = now,
            cachePath = target.absolutePath,
            sourceAvailable = true,
            model = meta.model,
            totalTokens = meta.totalTokens,
            messageCount = meta.messageCount,
            firstMsgTime = meta.firstMsgTime,
            lastMsgTime = meta.lastMsgTime,
            aiStudioUrl = srcItem.aiStudioUrl,
            parentChatId = chatId,
            originType = "local",
            searchText = meta.searchText,
            createdAt = now,
            updatedAt = now
        )
        db.chatItemDao().upsertItem(entity)
        copyRelations(chatId, newId, indexMap)
        Triple(entity, newData, true)
    }

    suspend fun appendMessagesToLocalChat(
        chatId: String,
        newMessages: List<ChatMessage>,
        runSettingsUpdate: RunSettings? = null,
        systemInstruction: String? = null
    ): Pair<ChatItemEntity, ChatData> = withContext(Dispatchers.IO) {
        getChatLock(chatId).withLock {
            val item = db.chatItemDao().getItemById(chatId)
                ?: throw IllegalStateException("Local chat not found")
            val target = item.cachePath?.let { File(it) } ?: localFile(chatId)
            val current = ChatParser.chatDataFromCacheJson(target.readText(Charsets.UTF_8), chatId)
            val merged = current.copy(
                runSettings = runSettingsUpdate ?: current.runSettings,
                systemInstruction = systemInstruction ?: current.systemInstruction,
                messages = current.messages + newMessages
            )
            val (updated, meta) = ChatParser.recalcChat(merged)
            writeAtomic(target, ChatParser.chatDataToCacheJson(updated))
            val now = System.currentTimeMillis()
            db.chatItemDao().updateCacheMetadata(
                id = chatId,
                cachePath = target.absolutePath,
                cachedSize = target.length(),
                cachedMtime = now,
                model = meta.model,
                totalTokens = meta.totalTokens,
                messageCount = meta.messageCount,
                firstMsgTime = meta.firstMsgTime,
                lastMsgTime = meta.lastMsgTime,
                searchText = meta.searchText,
                now = now
            )
            (db.chatItemDao().getItemById(chatId) ?: item) to updated
        }
    }

    suspend fun deleteLocalChat(chatId: String) = withContext(Dispatchers.IO) {
        val item = db.chatItemDao().getItemById(chatId) ?: return@withContext
        if (item.itemType != "local_chat") return@withContext
        item.cachePath?.let { File(it).delete() }
        localFile(chatId).delete()
        db.chatItemDao().deleteItemById(chatId)
    }

    // Pins
    suspend fun togglePin(chatId: String, msgIndex: Int, preview: String, role: String): Boolean =
        withContext(Dispatchers.IO) {
            val existing = db.pinDao().getPinsForChat(chatId).any { it.msgIndex == msgIndex }
            if (existing) {
                db.pinDao().deletePin(chatId, msgIndex)
                false
            } else {
                db.pinDao().insertPin(
                    PinnedMessageEntity(
                        chatId = chatId,
                        msgIndex = msgIndex,
                        preview = preview.take(240),
                        role = role,
                        createdAt = System.currentTimeMillis()
                    )
                )
                true
            }
        }

    // Tags
    suspend fun toggleTag(
        chatId: String,
        msgIndex: Int,
        tagLetter: String,
        preview: String,
        role: String,
        msgTime: String
    ): Boolean = withContext(Dispatchers.IO) {
        val clean = tagLetter.trim().lowercase()
        if (clean.length != 1 || clean[0] !in 'a'..'z') return@withContext false
        val exists = db.tagDao().getTagsForChat(chatId).any { it.msgIndex == msgIndex && it.tag == clean }
        if (exists) {
            db.tagDao().deleteTag(chatId, msgIndex, clean)
            false
        } else {
            db.tagDao().insertTag(
                MessageTagEntity(
                    chatId = chatId,
                    msgIndex = msgIndex,
                    tag = clean,
                    preview = preview.take(260),
                    role = role,
                    msgTime = msgTime,
                    createdAt = System.currentTimeMillis()
                )
            )
            true
        }
    }

    // Playlists
    suspend fun createPlaylist(name: String, color: String): Long = withContext(Dispatchers.IO) {
        db.playlistDao().insertPlaylist(
            PlaylistEntity(name = name.trim(), color = color, createdAt = System.currentTimeMillis())
        )
    }

    suspend fun renamePlaylist(id: Int, name: String, color: String) = withContext(Dispatchers.IO) {
        db.playlistDao().updatePlaylist(id, name.trim(), color)
    }

    suspend fun deletePlaylist(id: Int) = withContext(Dispatchers.IO) {
        db.playlistDao().deletePlaylist(id)
    }

    suspend fun setChatInPlaylist(playlistId: Int, chatId: String, included: Boolean) = withContext(Dispatchers.IO) {
        if (included) {
            db.playlistDao().addToPlaylist(PlaylistItemEntity(playlistId, chatId, System.currentTimeMillis()))
        } else {
            db.playlistDao().removeFromPlaylist(playlistId, chatId)
        }
    }

    suspend fun getPlaylistIdsForChat(chatId: String): Set<Int> = withContext(Dispatchers.IO) {
        db.playlistDao().getPlaylistIdsForChat(chatId).toSet()
    }

    // Study Text Highlights
    suspend fun addOrMergeHighlight(
        chatId: String,
        msgIndex: Int,
        section: String,
        blockIndex: Int,
        startOffset: Int,
        endOffset: Int,
        colorId: Int,
        customColorArgb: Long? = null,
        blockPlainText: String,
        plainOffsetBase: Int = 0
    ): Long = withContext(Dispatchers.IO) {
        val lo = minOf(startOffset, endOffset)
            .coerceIn(plainOffsetBase, plainOffsetBase + blockPlainText.length)
        val hi = maxOf(startOffset, endOffset)
            .coerceIn(plainOffsetBase, plainOffsetBase + blockPlainText.length)
        if (hi <= lo) return@withContext -1L

        val existing = db.highlightDao().getHighlightsForChat(chatId)
            .filter { it.msgIndex == msgIndex && it.section == section && it.blockIndex == blockIndex }

        // Merge any overlapping same-color highlights, or trim/replace overlapping highlights neatly
        var mergedStart = lo
        var mergedEnd = hi
        val toRemove = mutableListOf<TextHighlightEntity>()
        for (h in existing) {
            val overlaps = h.startOffset < mergedEnd && h.endOffset > mergedStart
            if (overlaps) {
                if (h.colorId == colorId && h.customColorArgb == customColorArgb) {
                    mergedStart = minOf(mergedStart, h.startOffset)
                    mergedEnd = maxOf(mergedEnd, h.endOffset)
                }
                toRemove.add(h)
            }
        }
        toRemove.forEach { db.highlightDao().deleteHighlightById(it.id) }

        val snippet = blockPlainText.substring(
            (mergedStart - plainOffsetBase).coerceIn(0, blockPlainText.length),
            (mergedEnd - plainOffsetBase).coerceIn(0, blockPlainText.length)
        ).replace(Regex("\\s+"), " ").trim().take(280)
        db.highlightDao().insertHighlight(
            TextHighlightEntity(
                chatId = chatId,
                msgIndex = msgIndex,
                section = section,
                blockIndex = blockIndex,
                startOffset = mergedStart,
                endOffset = mergedEnd,
                colorId = colorId,
                customColorArgb = customColorArgb,
                selectedText = snippet,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateHighlightColor(
        highlightId: Long,
        colorId: Int,
        customColorArgb: Long? = null
    ) = withContext(Dispatchers.IO) {
        db.highlightDao().updateHighlightColor(highlightId, colorId.coerceIn(1, 6), customColorArgb)
    }

    suspend fun replaceHighlightsForChat(
        chatId: String,
        highlights: List<TextHighlightEntity>
    ) = withContext(Dispatchers.IO) {
        db.highlightDao().clearHighlightsForChat(chatId)
        if (highlights.isNotEmpty()) {
            db.highlightDao().insertHighlights(highlights)
        }
    }

    suspend fun deleteHighlight(highlightId: Long) = withContext(Dispatchers.IO) {
        db.highlightDao().deleteHighlightById(highlightId)
    }
}
