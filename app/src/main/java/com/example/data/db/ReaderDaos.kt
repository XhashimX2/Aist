package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class SubfolderSummary(
    val subfolder: String,
    @ColumnInfo(name = "chat_count") val chatCount: Int,
    @ColumnInfo(name = "cached_count") val cachedCount: Int
)

data class PlaylistWithCount(
    val id: Int,
    val name: String,
    val color: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "item_count") val itemCount: Int
)

data class TaggedMessageRow(
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "msg_index") val msgIndex: Int,
    val tag: String,
    val preview: String,
    val role: String,
    @ColumnInfo(name = "msg_time") val msgTime: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "chat_name") val chatName: String,
    val subfolder: String,
    @ColumnInfo(name = "is_cached") val isCached: Boolean
)

data class TagCountRow(
    val tag: String,
    val cnt: Int
)

data class HighlightHubRow(
    val id: Long,
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "msg_index") val msgIndex: Int,
    val section: String,
    @ColumnInfo(name = "color_id") val colorId: Int,
    @ColumnInfo(name = "custom_color_argb") val customColorArgb: Long?,
    @ColumnInfo(name = "selected_text") val selectedText: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "chat_name") val chatName: String,
    val subfolder: String
)

data class ChatItemWithHighlightCount(
    val id: String,
    @ColumnInfo(name = "source_uri") val sourceUri: String,
    val subfolder: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "display_name") val displayName: String?,
    @ColumnInfo(name = "item_type") val itemType: String,
    @ColumnInfo(name = "file_size") val fileSize: Long,
    val mtime: Long,
    @ColumnInfo(name = "is_cached") val isCached: Boolean,
    @ColumnInfo(name = "cached_size") val cachedSize: Long,
    @ColumnInfo(name = "cached_mtime") val cachedMtime: Long,
    @ColumnInfo(name = "cache_path") val cachePath: String?,
    @ColumnInfo(name = "source_available") val sourceAvailable: Boolean,
    val model: String,
    @ColumnInfo(name = "total_tokens") val totalTokens: Int,
    @ColumnInfo(name = "message_count") val messageCount: Int,
    @ColumnInfo(name = "first_msg_time") val firstMsgTime: String,
    @ColumnInfo(name = "last_msg_time") val lastMsgTime: String,
    @ColumnInfo(name = "ai_studio_url") val aiStudioUrl: String,
    @ColumnInfo(name = "parent_chat_id") val parentChatId: String,
    @ColumnInfo(name = "origin_type") val originType: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_opened_at") val lastOpenedAt: Long,
    @ColumnInfo(name = "last_scroll_msg_index") val lastScrollMsgIndex: Int,
    @ColumnInfo(name = "last_scroll_offset") val lastScrollOffset: Int,
    @ColumnInfo(name = "highlight_count") val highlightCount: Int
)

@Dao
interface ChatItemDao {
    @Query("SELECT * FROM items ORDER BY COALESCE(NULLIF(last_msg_time, ''), file_name) DESC")
    fun observeAllItems(): Flow<List<ChatItemEntity>>

    @Query("""
        SELECT i.id, i.source_uri, i.subfolder, i.file_name, i.display_name, i.item_type,
               i.file_size, i.mtime, i.is_cached, i.cached_size, i.cached_mtime, i.cache_path,
               i.source_available, i.model, i.total_tokens, i.message_count, i.first_msg_time,
               i.last_msg_time, i.ai_studio_url, i.parent_chat_id, i.origin_type,
               i.created_at, i.updated_at, i.last_opened_at, i.last_scroll_msg_index, i.last_scroll_offset,
               (SELECT COUNT(*) FROM text_highlights th WHERE th.chat_id = i.id) AS highlight_count
        FROM items i
    """)
    fun observeAllItemsLightweight(): Flow<List<ChatItemWithHighlightCount>>

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    suspend fun getItemById(id: String): ChatItemEntity?

    @Query("SELECT * FROM items WHERE origin_type != 'local'")
    suspend fun getAllFolderItems(): List<ChatItemEntity>

    @Query("SELECT * FROM items")
    suspend fun getAllItemsOnce(): List<ChatItemEntity>

    @Query("""
        SELECT subfolder,
               COUNT(*) AS chat_count,
               SUM(CASE WHEN is_cached = 1 THEN 1 ELSE 0 END) AS cached_count
        FROM items
        GROUP BY subfolder
        ORDER BY CASE WHEN subfolder = 'LOCAL' THEN 0 WHEN subfolder = 'ROOT' THEN 1 ELSE 2 END, LOWER(subfolder) ASC
    """)
    fun observeSubfolders(): Flow<List<SubfolderSummary>>

    @Query("""
        SELECT id FROM items
        WHERE (LOWER(file_name) LIKE :pattern OR LOWER(COALESCE(display_name, '')) LIKE :pattern)
    """)
    suspend fun searchIdsByName(pattern: String): List<String>

    @Query("""
        SELECT id FROM items
        WHERE is_cached = 1 AND search_text LIKE :pattern
    """)
    suspend fun searchIdsByContent(pattern: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<ChatItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: ChatItemEntity)

    @Query("""
        UPDATE items SET
            subfolder = :subfolder, file_name = :fileName, file_size = :fileSize,
            mtime = :mtime, source_available = 1, updated_at = :now
        WHERE id = :id
    """)
    suspend fun updateScannedItem(
        id: String,
        subfolder: String,
        fileName: String,
        fileSize: Long,
        mtime: Long,
        now: Long
    )

    @Query("UPDATE items SET source_available = :available WHERE id = :id")
    suspend fun setSourceAvailable(id: String, available: Boolean)

    @Query("UPDATE items SET last_opened_at = :now WHERE id = :id")
    suspend fun updateLastOpened(id: String, now: Long)

    @Query("""
        UPDATE items
        SET last_scroll_msg_index = :msgIndex, last_scroll_offset = :offset
        WHERE id = :id
    """)
    suspend fun updateReadingPosition(id: String, msgIndex: Int, offset: Int)

    @Query("""
        UPDATE items SET
            is_cached = 1, cache_path = :cachePath, cached_size = :cachedSize, cached_mtime = :cachedMtime,
            model = :model, total_tokens = :totalTokens, message_count = :messageCount,
            first_msg_time = :firstMsgTime, last_msg_time = :lastMsgTime,
            search_text = :searchText, updated_at = :now
        WHERE id = :id
    """)
    suspend fun updateCacheMetadata(
        id: String,
        cachePath: String,
        cachedSize: Long,
        cachedMtime: Long,
        model: String,
        totalTokens: Int,
        messageCount: Int,
        firstMsgTime: String,
        lastMsgTime: String,
        searchText: String,
        now: Long
    )

    @Query("""
        UPDATE items SET
            is_cached = 0, cache_path = NULL, cached_size = 0, cached_mtime = 0,
            search_text = '', updated_at = :now
        WHERE id = :id AND origin_type != 'local'
    """)
    suspend fun clearCache(id: String, now: Long)

    @Query("UPDATE items SET display_name = :displayName, updated_at = :now WHERE id = :id")
    suspend fun setDisplayName(id: String, displayName: String?, now: Long)

    @Query("UPDATE items SET ai_studio_url = :url, updated_at = :now WHERE id = :id")
    suspend fun setAiStudioUrl(id: String, url: String, now: Long)

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun deleteItemById(id: String)

    @Query("DELETE FROM items WHERE origin_type != 'local' AND is_cached = 0 AND id NOT IN (:seenIds)")
    suspend fun deleteUncachedMissingItems(seenIds: List<String>)

    @Query("DELETE FROM items WHERE origin_type != 'local' AND is_cached = 0")
    suspend fun deleteAllUncachedFolderItems()
}

@Dao
interface PlaylistDao {
    @Query("""
        SELECT p.*, COUNT(pi.chat_id) AS item_count
        FROM playlists p
        LEFT JOIN playlist_items pi ON pi.playlist_id = p.id
        GROUP BY p.id
        ORDER BY p.sort_order ASC, LOWER(p.name) ASC
    """)
    fun observePlaylists(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlist_items")
    fun observeAllPlaylistLinks(): Flow<List<PlaylistItemEntity>>

    @Query("SELECT playlist_id FROM playlist_items WHERE chat_id = :chatId")
    suspend fun getPlaylistIdsForChat(chatId: String): List<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, color = :color WHERE id = :id")
    suspend fun updatePlaylist(id: Int, name: String, color: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Int)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addToPlaylist(link: PlaylistItemEntity)

    @Query("DELETE FROM playlist_items WHERE playlist_id = :playlistId AND chat_id = :chatId")
    suspend fun removeFromPlaylist(playlistId: Int, chatId: String)

    @Query("""
        INSERT OR IGNORE INTO playlist_items (playlist_id, chat_id, added_at)
        SELECT playlist_id, :dstChatId, :now FROM playlist_items WHERE chat_id = :srcChatId
    """)
    suspend fun copyPlaylistsToChat(srcChatId: String, dstChatId: String, now: Long)
}

@Dao
interface PinDao {
    @Query("SELECT * FROM pinned_messages WHERE chat_id = :chatId ORDER BY msg_index ASC")
    fun observePinsForChat(chatId: String): Flow<List<PinnedMessageEntity>>

    @Query("SELECT * FROM pinned_messages WHERE chat_id = :chatId ORDER BY msg_index ASC")
    suspend fun getPinsForChat(chatId: String): List<PinnedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPin(pin: PinnedMessageEntity)

    @Query("DELETE FROM pinned_messages WHERE chat_id = :chatId AND msg_index = :msgIndex")
    suspend fun deletePin(chatId: String, msgIndex: Int)

    @Query("DELETE FROM pinned_messages WHERE chat_id = :chatId")
    suspend fun clearPinsForChat(chatId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPins(pins: List<PinnedMessageEntity>)
}

@Dao
interface TagDao {
    @Query("SELECT * FROM message_tags WHERE chat_id = :chatId ORDER BY msg_index ASC, tag ASC")
    fun observeTagsForChat(chatId: String): Flow<List<MessageTagEntity>>

    @Query("SELECT * FROM message_tags WHERE chat_id = :chatId ORDER BY msg_index ASC, tag ASC")
    suspend fun getTagsForChat(chatId: String): List<MessageTagEntity>

    @Query("""
        SELECT t.chat_id, t.msg_index, t.tag, t.preview, t.role, t.msg_time, t.created_at,
               COALESCE(NULLIF(i.display_name, ''), i.file_name) AS chat_name,
               i.subfolder, i.is_cached
        FROM message_tags t
        JOIN items i ON i.id = t.chat_id
        ORDER BY t.created_at DESC
    """)
    fun observeAllTaggedRows(): Flow<List<TaggedMessageRow>>

    @Query("SELECT tag, COUNT(*) AS cnt FROM message_tags GROUP BY tag ORDER BY tag ASC")
    fun observeTagCounts(): Flow<List<TagCountRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTag(tag: MessageTagEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTags(tags: List<MessageTagEntity>)

    @Query("DELETE FROM message_tags WHERE chat_id = :chatId AND msg_index = :msgIndex AND tag = :tag")
    suspend fun deleteTag(chatId: String, msgIndex: Int, tag: String)

    @Query("DELETE FROM message_tags WHERE chat_id = :chatId")
    suspend fun clearTagsForChat(chatId: String)
}

@Dao
interface HighlightDao {
    @Query("SELECT * FROM text_highlights WHERE chat_id = :chatId ORDER BY msg_index ASC, section ASC, block_index ASC, start_offset ASC")
    fun observeHighlightsForChat(chatId: String): Flow<List<TextHighlightEntity>>

    @Query("SELECT * FROM text_highlights WHERE chat_id = :chatId ORDER BY msg_index ASC, section ASC, block_index ASC, start_offset ASC")
    suspend fun getHighlightsForChat(chatId: String): List<TextHighlightEntity>

    @Query("""
        SELECT h.id, h.chat_id, h.msg_index, h.section, h.color_id, h.custom_color_argb, h.selected_text, h.created_at,
               COALESCE(NULLIF(i.display_name, ''), i.file_name) AS chat_name,
               i.subfolder
        FROM text_highlights h
        JOIN items i ON i.id = h.chat_id
        ORDER BY h.created_at DESC
    """)
    fun observeAllHighlights(): Flow<List<HighlightHubRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHighlight(highlight: TextHighlightEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHighlights(highlights: List<TextHighlightEntity>)

    @Query("UPDATE text_highlights SET color_id = :colorId, custom_color_argb = :customColorArgb WHERE id = :id")
    suspend fun updateHighlightColor(id: Long, colorId: Int, customColorArgb: Long?)

    @Query("DELETE FROM text_highlights WHERE id = :id")
    suspend fun deleteHighlightById(id: Long)

    @Query("DELETE FROM text_highlights WHERE chat_id = :chatId AND msg_index = :msgIndex")
    suspend fun deleteHighlightsForMessage(chatId: String, msgIndex: Int)

    @Query("DELETE FROM text_highlights WHERE chat_id = :chatId")
    suspend fun clearHighlightsForChat(chatId: String)
}
