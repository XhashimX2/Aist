package com.example.data.backup

import android.content.Context
import android.net.Uri
import com.example.data.db.ReaderDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupResult(
    val fileCount: Int,
    val totalBytes: Long
)

/**
 * Full, portable backup of the app's private data.
 *
 * The archive intentionally contains the Room database (items, AI Studio links,
 * playlists, pins, tags and highlights), SharedPreferences (settings and the
 * Gemini API key), every file under filesDir (cached chats, local chats,
 * attachments embedded in those chats and api_usage.json), and every file under
 * the app-specific external files directory. Android's transient cacheDir is
 * not user data and is therefore excluded.
 */
class BackupManager(
    context: Context,
    private val db: ReaderDatabase
) {
    private val appContext = context.applicationContext

    suspend fun exportTo(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        checkpointDatabase()

        val output = appContext.contentResolver.openOutputStream(uri, "wt")
            ?: throw IllegalStateException("Could not open the selected backup destination")

        var fileCount = 0
        var totalBytes = 0L

        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            val manifest = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("created_at", System.currentTimeMillis())
                .put("package_name", appContext.packageName)
                .put(
                    "includes",
                    JSONArray(
                        listOf(
                            "databases",
                            "shared_prefs",
                            "files",
                            "external_files"
                        )
                    )
                )
                .toString(2)
                .toByteArray(Charsets.UTF_8)

            zip.putNextEntry(ZipEntry(MANIFEST_NAME))
            zip.write(manifest)
            zip.closeEntry()
            fileCount++
            totalBytes += manifest.size

            val sections = backupSections()
            for ((prefix, directory) in sections) {
                if (directory == null || !directory.exists()) continue
                val result = addDirectoryToZip(zip, directory, prefix)
                fileCount += result.fileCount
                totalBytes += result.totalBytes
            }
        }

        BackupResult(fileCount, totalBytes)
    }

    suspend fun importFrom(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        val staging = File(appContext.cacheDir, STAGING_DIR)
        val rollback = File(appContext.cacheDir, ROLLBACK_DIR)

        staging.deleteRecursively()
        rollback.deleteRecursively()
        staging.mkdirs()

        try {
            val extracted = extractBackup(uri, staging)
            validateExtractedBackup(staging)

            // Keep a complete rollback copy until replacement has succeeded.
            copyCurrentDataTo(rollback)

            try {
                ReaderDatabase.closeInstance()
                replaceCurrentDataFrom(staging)
            } catch (e: Exception) {
                runCatching { replaceCurrentDataFrom(rollback) }
                throw e
            }

            staging.deleteRecursively()
            rollback.deleteRecursively()
            extracted
        } catch (e: Exception) {
            staging.deleteRecursively()
            rollback.deleteRecursively()
            throw e
        }
    }

    private fun checkpointDatabase() {
        runCatching {
            db.openHelper.writableDatabase
                .query("PRAGMA wal_checkpoint(FULL)")
                .use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) }
        }
    }

    private fun backupSections(): List<Pair<String, File?>> {
        val databaseFile = appContext.getDatabasePath(DATABASE_NAME)
        return listOf(
            "databases" to databaseFile.parentFile,
            "shared_prefs" to File(appContext.dataDir, "shared_prefs"),
            "files" to appContext.filesDir,
            "external_files" to appContext.getExternalFilesDir(null)
        )
    }

    private fun addDirectoryToZip(
        zip: ZipOutputStream,
        root: File,
        prefix: String
    ): BackupResult {
        var fileCount = 0
        var totalBytes = 0L
        val rootCanonical = root.canonicalFile

        root.walkTopDown()
            .onEnter { directory ->
                // Never follow a directory symlink out of the app data root.
                directory == root || directory.canonicalFile.path.startsWith(rootCanonical.path + File.separator)
            }
            .filter { it.isFile }
            .sortedBy { it.absolutePath }
            .forEach { file ->
                val canonical = file.canonicalFile
                if (!canonical.path.startsWith(rootCanonical.path + File.separator)) return@forEach

                val relative = file.relativeTo(root).invariantSeparatorsPath
                val entry = ZipEntry("$prefix/$relative").apply {
                    time = file.lastModified()
                }
                zip.putNextEntry(entry)
                FileInputStream(file).use { input -> input.copyTo(zip, BUFFER_SIZE) }
                zip.closeEntry()
                fileCount++
                totalBytes += file.length()
            }

        return BackupResult(fileCount, totalBytes)
    }

    private fun extractBackup(uri: Uri, staging: File): BackupResult {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open the selected backup file")

        var fileCount = 0
        var totalBytes = 0L
        val stagingCanonical = staging.canonicalFile
        val allowedPrefixes = setOf("databases/", "shared_prefs/", "files/", "external_files/")

        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/').trimStart('/')
                val isManifest = name == MANIFEST_NAME
                val isAllowed = isManifest || allowedPrefixes.any { name.startsWith(it) }

                if (!isAllowed || name.contains("../") || name == ".." || name.contains(':')) {
                    throw IllegalArgumentException("Invalid backup entry: ${entry.name}")
                }

                if (!entry.isDirectory) {
                    fileCount++
                    if (fileCount > MAX_FILE_COUNT) {
                        throw IllegalArgumentException("Backup contains too many files")
                    }

                    val target = File(staging, name)
                    val targetCanonical = target.canonicalFile
                    if (!targetCanonical.path.startsWith(stagingCanonical.path + File.separator)) {
                        throw IllegalArgumentException("Invalid backup path: ${entry.name}")
                    }

                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output ->
                        totalBytes += copyWithLimit(zip, output, MAX_TOTAL_BYTES - totalBytes)
                    }
                    if (entry.time > 0L) target.setLastModified(entry.time)
                }

                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        if (fileCount == 0) throw IllegalArgumentException("The selected file is not a Studio Reader backup")
        return BackupResult(fileCount, totalBytes)
    }

    private fun copyWithLimit(input: InputStream, output: OutputStream, remaining: Long): Long {
        if (remaining < 0L) throw IllegalArgumentException("Backup is too large")
        val buffer = ByteArray(BUFFER_SIZE)
        var copied = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            copied += read
            if (copied > remaining) throw IllegalArgumentException("Backup is too large")
            output.write(buffer, 0, read)
        }
        return copied
    }

    private fun validateExtractedBackup(staging: File) {
        val manifestFile = File(staging, MANIFEST_NAME)
        if (!manifestFile.isFile) {
            throw IllegalArgumentException("Backup manifest is missing")
        }

        val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
        if (manifest.optString("format") != FORMAT) {
            throw IllegalArgumentException("The selected file is not a Studio Reader backup")
        }
        val version = manifest.optInt("version", -1)
        if (version !in 1..VERSION) {
            throw IllegalArgumentException("Unsupported backup version: $version")
        }

        val database = File(staging, "databases/$DATABASE_NAME")
        if (!database.isFile || database.length() < SQLITE_HEADER.size) {
            throw IllegalArgumentException("Backup database is missing")
        }
        val header = ByteArray(SQLITE_HEADER.size)
        FileInputStream(database).use { input ->
            var offset = 0
            while (offset < header.size) {
                val read = input.read(header, offset, header.size - offset)
                if (read < 0) break
                offset += read
            }
            if (offset != header.size || !header.contentEquals(SQLITE_HEADER)) {
                throw IllegalArgumentException("Backup database is invalid")
            }
        }
    }

    private fun copyCurrentDataTo(destinationRoot: File) {
        for ((prefix, directory) in backupSections()) {
            if (directory == null || !directory.exists()) continue
            copyDirectory(directory, File(destinationRoot, prefix))
        }
    }

    private fun replaceCurrentDataFrom(sourceRoot: File) {
        for ((prefix, target) in backupSections()) {
            if (target == null) continue
            val source = File(sourceRoot, prefix)
            replaceDirectory(source, target)
        }
    }

    private fun replaceDirectory(source: File, target: File) {
        target.mkdirs()
        target.listFiles()?.forEach { child ->
            if (!child.deleteRecursively()) {
                throw IllegalStateException("Could not replace ${target.name}")
            }
        }
        if (source.exists()) {
            copyDirectory(source, target)
        }
    }

    private fun copyDirectory(source: File, target: File) {
        val sourceCanonical = source.canonicalFile
        source.walkTopDown()
            .onEnter { directory ->
                directory == source ||
                    directory.canonicalFile.path.startsWith(sourceCanonical.path + File.separator)
            }
            .forEach { file ->
                val relative = file.relativeTo(source)
                val destination = File(target, relative.path)
                if (file.isDirectory) {
                    destination.mkdirs()
                } else if (file.isFile) {
                    val canonical = file.canonicalFile
                    if (!canonical.path.startsWith(sourceCanonical.path + File.separator)) {
                        return@forEach
                    }
                    destination.parentFile?.mkdirs()
                    file.copyTo(destination, overwrite = true)
                    destination.setLastModified(file.lastModified())
                }
            }
    }

    private companion object {
        const val FORMAT = "aist-studio-reader-full-backup"
        const val VERSION = 1
        const val MANIFEST_NAME = "manifest.json"
        const val DATABASE_NAME = "studio_reader.db"
        const val STAGING_DIR = "backup_import_staging"
        const val ROLLBACK_DIR = "backup_import_rollback"
        const val BUFFER_SIZE = 64 * 1024
        const val MAX_FILE_COUNT = 100_000
        const val MAX_TOTAL_BYTES = 8L * 1024L * 1024L * 1024L
        val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    }
}
