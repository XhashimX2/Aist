package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "items",
    indices = [
        Index(value = ["source_uri"], unique = true),
        Index(value = ["item_type"]),
        Index(value = ["subfolder"]),
        Index(value = ["is_cached"]),
        Index(value = ["last_msg_time"]),
        Index(value = ["first_msg_time"]),
        Index(value = ["file_name"])
    ]
)
data class ChatItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_uri") val sourceUri: String,
    val subfolder: String, // "ROOT", relative path like "Study/Bio", or "LOCAL"
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "display_name") val displayName: String? = null,
    @ColumnInfo(name = "item_type") val itemType: String, // "chat" or "local_chat"
    @ColumnInfo(name = "file_size") val fileSize: Long = 0L,
    val mtime: Long = 0L,
    @ColumnInfo(name = "is_cached") val isCached: Boolean = false,
    @ColumnInfo(name = "cached_size") val cachedSize: Long = 0L,
    @ColumnInfo(name = "cached_mtime") val cachedMtime: Long = 0L,
    @ColumnInfo(name = "cache_path") val cachePath: String? = null,
    @ColumnInfo(name = "source_available") val sourceAvailable: Boolean = true,
    val model: String = "",
    @ColumnInfo(name = "total_tokens") val totalTokens: Int = 0,
    @ColumnInfo(name = "message_count") val messageCount: Int = 0,
    @ColumnInfo(name = "first_msg_time") val firstMsgTime: String = "",
    @ColumnInfo(name = "last_msg_time") val lastMsgTime: String = "",
    @ColumnInfo(name = "ai_studio_url") val aiStudioUrl: String = "",
    @ColumnInfo(name = "parent_chat_id") val parentChatId: String = "",
    @ColumnInfo(name = "origin_type") val originType: String = "folder", // "folder" or "local"
    @ColumnInfo(name = "search_text") val searchText: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
    @ColumnInfo(name = "last_opened_at") val lastOpenedAt: Long = 0L,
    @ColumnInfo(name = "last_scroll_msg_index") val lastScrollMsgIndex: Int = 0,
    @ColumnInfo(name = "last_scroll_offset") val lastScrollOffset: Int = 0
) {
    val effectiveName: String
        get() = if (!displayName.isNullOrBlank()) displayName else fileName

    val needsUpdate: Boolean
        get() = itemType == "chat" && isCached && sourceAvailable &&
            (fileSize != cachedSize || kotlin.math.abs(mtime - cachedMtime) > 1500L)
}

@Entity(
    tableName = "playlists",
    indices = [Index(value = ["name"], unique = true)]
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val color: String = "#6366f1",
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L
)

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlist_id", "chat_id"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ChatItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["chat_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["chat_id"])]
)
data class PlaylistItemEntity(
    @ColumnInfo(name = "playlist_id") val playlistId: Int,
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "added_at") val addedAt: Long = 0L
)

@Entity(
    tableName = "pinned_messages",
    primaryKeys = ["chat_id", "msg_index"],
    foreignKeys = [
        ForeignKey(
            entity = ChatItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["chat_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PinnedMessageEntity(
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "msg_index") val msgIndex: Int,
    val preview: String = "",
    val role: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L
)

@Entity(
    tableName = "message_tags",
    primaryKeys = ["chat_id", "msg_index", "tag"],
    foreignKeys = [
        ForeignKey(
            entity = ChatItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["chat_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["tag"]),
        Index(value = ["chat_id"])
    ]
)
data class MessageTagEntity(
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "msg_index") val msgIndex: Int,
    val tag: String,
    val preview: String = "",
    val role: String = "",
    @ColumnInfo(name = "msg_time") val msgTime: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L
)

@Entity(
    tableName = "text_highlights",
    foreignKeys = [
        ForeignKey(
            entity = ChatItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["chat_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["chat_id"]),
        Index(value = ["chat_id", "msg_index"])
    ]
)
data class TextHighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "chat_id") val chatId: String,
    @ColumnInfo(name = "msg_index") val msgIndex: Int,
    val section: String, // "text" or "thought"
    @ColumnInfo(name = "block_index") val blockIndex: Int,
    @ColumnInfo(name = "start_offset") val startOffset: Int,
    @ColumnInfo(name = "end_offset") val endOffset: Int,
    @ColumnInfo(name = "color_id") val colorId: Int, // 1..5 palette, 6 = custom
    @ColumnInfo(name = "custom_color_argb") val customColorArgb: Long? = null,
    @ColumnInfo(name = "selected_text") val selectedText: String,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis()
)
