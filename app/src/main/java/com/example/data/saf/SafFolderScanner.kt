package com.example.data.saf

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.db.ChatItemDao
import com.example.data.db.ChatItemEntity
import com.example.data.parser.ChatParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.security.MessageDigest

data class ScanResult(
    val added: Int,
    val updated: Int,
    val totalSeen: Int,
    val busy: Boolean = false
)

class SafFolderScanner(
    private val context: Context,
    private val chatItemDao: ChatItemDao
) {
    private val scanMutex = Mutex()

    fun generateItemId(uriString: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(uriString.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun resolveFolderDisplayName(treeUri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val cleaned = docId.substringAfterLast(':').trim('/').ifEmpty { "Selected Folder" }
            cleaned.substringAfterLast('/')
        } catch (_: Exception) {
            treeUri.lastPathSegment?.substringAfterLast(':') ?: "Selected Folder"
        }
    }

    /**
     * Recursively scans a persisted SAF tree URI (root folder + all nested subfolders).
     * Uses fast DocumentsContract queries instead of slow DocumentFile.listFiles().
     */
    suspend fun scanRootFolder(treeUriString: String): ScanResult = withContext(Dispatchers.IO) {
        if (treeUriString.isBlank()) return@withContext ScanResult(0, 0, 0)
        if (!scanMutex.tryLock()) return@withContext ScanResult(0, 0, 0, busy = true)
        try {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val resolver = context.contentResolver
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            data class ScannedFile(
                val id: String,
                val uri: String,
                val subfolder: String,
                val fileName: String,
                val size: Long,
                val mtime: Long
            )

            val discovered = mutableListOf<ScannedFile>()
            val queue = ArrayDeque<Pair<String, String>>() // docId to relativePath
            queue.add(rootDocId to "")

            var safetyCounter = 0
            while (queue.isNotEmpty() && safetyCounter < 400) {
                val (currentDocId, relPath) = queue.removeFirst()
                safetyCounter++
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
                try {
                    resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                        val mtimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                        while (cursor.moveToNext()) {
                            val childId = if (idIdx >= 0) cursor.getString(idIdx) ?: continue else continue
                            val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                            val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""

                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                if (!name.startsWith(".")) {
                                    val nextRel = if (relPath.isEmpty()) name else "$relPath/$name"
                                    queue.add(childId to nextRel)
                                }
                                continue
                            }

                            if (ChatParser.isAttachmentFilename(name)) continue
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                            val mtime = if (mtimeIdx >= 0 && !cursor.isNull(mtimeIdx)) cursor.getLong(mtimeIdx) else 0L
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId).toString()
                            val itemId = generateItemId(docUri)
                            discovered.add(
                                ScannedFile(
                                    id = itemId,
                                    uri = docUri,
                                    subfolder = relPath.ifEmpty { "ROOT" },
                                    fileName = name,
                                    size = size,
                                    mtime = mtime
                                )
                            )
                        }
                    }
                } catch (_: SecurityException) {
                    // Folder access lost or unreadable subfolder
                } catch (_: Exception) {
                    // Skip unreadable subfolder gracefully
                }
            }

            val now = System.currentTimeMillis()
            val existingFolderItems = chatItemDao.getAllFolderItems().associateBy { it.id }
            val toInsert = mutableListOf<ChatItemEntity>()
            val seenIds = mutableSetOf<String>()
            var added = 0
            var updated = 0

            for (f in discovered) {
                seenIds.add(f.id)
                val ex = existingFolderItems[f.id]
                if (ex == null) {
                    added++
                    toInsert.add(
                        ChatItemEntity(
                            id = f.id,
                            sourceUri = f.uri,
                            subfolder = f.subfolder,
                            fileName = f.fileName,
                            itemType = "chat",
                            fileSize = f.size,
                            mtime = f.mtime,
                            sourceAvailable = true,
                            originType = "folder",
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                } else {
                    val changed = ex.fileSize != f.size ||
                        kotlin.math.abs(ex.mtime - f.mtime) > 1500L ||
                        ex.subfolder != f.subfolder ||
                        ex.fileName != f.fileName ||
                        !ex.sourceAvailable
                    if (changed) {
                        updated++
                        chatItemDao.updateScannedItem(
                            id = f.id,
                            subfolder = f.subfolder,
                            fileName = f.fileName,
                            fileSize = f.size,
                            mtime = f.mtime,
                            now = now
                        )
                    }
                }
            }

            if (toInsert.isNotEmpty()) {
                chatItemDao.upsertItems(toInsert)
            }

            // Reconcile missing items: delete uncached, mark cached as sourceAvailable = false
            if (seenIds.isEmpty()) {
                chatItemDao.deleteAllUncachedFolderItems()
            } else {
                // Chunk to stay under SQLite parameter limits
                val seenList = seenIds.toList()
                val missingCached = existingFolderItems.values.filter { it.id !in seenIds && it.isCached && it.sourceAvailable }
                missingCached.forEach { chatItemDao.setSourceAvailable(it.id, false) }
                if (seenList.size <= 900) {
                    chatItemDao.deleteUncachedMissingItems(seenList)
                } else {
                    existingFolderItems.values
                        .filter { it.id !in seenIds && !it.isCached }
                        .forEach { chatItemDao.deleteItemById(it.id) }
                }
            }

            ScanResult(added = added, updated = updated, totalSeen = discovered.size)
        } finally {
            scanMutex.unlock()
        }
    }
}
