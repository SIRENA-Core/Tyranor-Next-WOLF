package com.tyranor.runtime.wolf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal sealed class SaveExportResult {
    data class Success(val count: Int) : SaveExportResult()
    data object Empty : SaveExportResult()
    data class Error(val detail: String) : SaveExportResult()
}

internal sealed class SaveImportResult {
    data class Success(val count: Int) : SaveImportResult()
    data object Empty : SaveImportResult()
    data object UnsafeArchive : SaveImportResult()
    data class Error(val detail: String) : SaveImportResult()
}

internal data class GameSaveSlot(
    val key: String,
    val displayName: String,
    val wcsFile: File,
)

internal sealed class NativeSavExportResult {
    data class Success(val displayName: String) : NativeSavExportResult()
    data class Error(val detail: String) : NativeSavExportResult()
}

internal sealed class NativeSavImportResult {
    data class Success(val displayName: String) : NativeSavImportResult()
    data class Error(val detail: String) : NativeSavImportResult()
}

internal object SaveBackupManager {
    private const val SAVES_DIR_NAME = "wolf-saves"
    private const val MAX_ENTRIES = 2048
    private const val MAX_FILE_BYTES = 16L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 128L * 1024L * 1024L
    private const val MAX_PATH_DEPTH = 4
    private const val BUFFER_SIZE = 8192

    fun savesRoot(context: Context): File = File(context.filesDir, SAVES_DIR_NAME)

    fun defaultBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "wolf-saves-$stamp.zip"
    }

    fun hasExportableSaves(context: Context): Boolean {
        return collectSaveFiles(savesRoot(context)).isNotEmpty()
    }

    fun exportSaves(context: Context, destination: Uri): SaveExportResult {
        val root = runCatching { savesRoot(context).canonicalFile }.getOrElse {
            return SaveExportResult.Error(it.message ?: it.javaClass.simpleName)
        }
        val files = collectSaveFiles(root)
        if (files.isEmpty()) return SaveExportResult.Empty

        return try {
            val out = context.contentResolver.openOutputStream(destination)
                ?: return SaveExportResult.Error("Cannot open output stream")
            var exported = 0
            ZipOutputStream(BufferedOutputStream(out)).use { zip ->
                val buffer = ByteArray(BUFFER_SIZE)
                for (file in files) {
                    val rel = file.relativeTo(root).path.replace(File.separatorChar, '/')
                    if (!isAllowedSavePath(rel)) continue
                    val entry = ZipEntry(rel).apply { time = file.lastModified() }
                    zip.putNextEntry(entry)
                    FileInputStream(file).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            zip.write(buffer, 0, read)
                        }
                    }
                    zip.closeEntry()
                    exported++
                }
            }
            if (exported == 0) SaveExportResult.Empty else SaveExportResult.Success(exported)
        } catch (e: IOException) {
            SaveExportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: SecurityException) {
            SaveExportResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    fun importSaves(context: Context, source: Uri): SaveImportResult {
        val root = savesRoot(context)
        if (!root.exists() && !root.mkdirs()) {
            return SaveImportResult.Error("Cannot create saves directory")
        }
        val canonicalRoot = runCatching { root.canonicalFile }.getOrElse {
            return SaveImportResult.Error(it.message ?: it.javaClass.simpleName)
        }
        val rootPath = canonicalRoot.toPath()

        return try {
            val input = context.contentResolver.openInputStream(source)
                ?: return SaveImportResult.Error("Cannot open input stream")
            var entryCount = 0
            var importedCount = 0
            var totalBytes = 0L
            val buffer = ByteArray(BUFFER_SIZE)

            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ENTRIES) {
                        return SaveImportResult.Error("Too many entries in archive")
                    }
                    val rawName = entry.name
                    if (hasUnsafePathToken(rawName)) {
                        return SaveImportResult.UnsafeArchive
                    }
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }
                    val normalized = normalizeEntryPath(rawName)
                        ?: return SaveImportResult.UnsafeArchive
                    if (isIgnoredMetadata(normalized) || !isAllowedSaveExtension(normalized)) {
                        zip.closeEntry()
                        continue
                    }
                    if (normalized.count { it == '/' } >= MAX_PATH_DEPTH) {
                        return SaveImportResult.UnsafeArchive
                    }

                    val target = File(canonicalRoot, normalized).canonicalFile
                    val targetPath = target.toPath()
                    if (!targetPath.startsWith(rootPath) || targetPath == rootPath) {
                        return SaveImportResult.UnsafeArchive
                    }
                    val parent = target.parentFile ?: return SaveImportResult.UnsafeArchive
                    if (!parent.exists() && !parent.mkdirs()) {
                        return SaveImportResult.Error("Cannot create save subdirectory")
                    }
                    val canonicalParent = parent.canonicalFile
                    if (!canonicalParent.toPath().startsWith(rootPath)) {
                        return SaveImportResult.UnsafeArchive
                    }

                    val tempFile = File(canonicalParent, ".${target.name}.tmp")
                    var fileBytes = 0L
                    try {
                        FileOutputStream(tempFile).use { out ->
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                fileBytes += read
                                totalBytes += read
                                if (fileBytes > MAX_FILE_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                                    throw IOException("Archive exceeds size limit")
                                }
                                out.write(buffer, 0, read)
                            }
                        }
                        if (target.exists() && !target.delete()) {
                            throw IOException("Cannot overwrite ${target.name}")
                        }
                        if (!tempFile.renameTo(target)) {
                            throw IOException("Cannot finalize ${target.name}")
                        }
                    } catch (e: IOException) {
                        tempFile.delete()
                        throw e
                    }
                    zip.closeEntry()
                    importedCount++
                }
            }

            if (importedCount == 0) SaveImportResult.Empty else SaveImportResult.Success(importedCount)
        } catch (e: IOException) {
            SaveImportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: SecurityException) {
            SaveImportResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun collectSaveFiles(root: File): List<File> {
        if (!root.isDirectory) return emptyList()
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return emptyList()
        val rootPath = canonicalRoot.toPath()
        val result = ArrayList<File>()
        fun walk(dir: File, depth: Int) {
            if (depth > MAX_PATH_DEPTH) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (Files.isSymbolicLink(child.toPath())) continue
                val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (!canonical.toPath().startsWith(rootPath)) continue
                if (canonical.isDirectory) {
                    walk(canonical, depth + 1)
                } else if (canonical.isFile && isAllowedSaveExtension(canonical.name)) {
                    result.add(canonical)
                }
            }
        }
        walk(canonicalRoot, 0)
        result.sortBy { it.relativeTo(canonicalRoot).path }
        return result
    }

    private fun hasUnsafePathToken(name: String): Boolean {
        if (name.isBlank() || name.indexOf('\u0000') >= 0) return true
        if (name.startsWith("/") || name.startsWith("\\") || name.contains(':')) return true
        val parts = name.replace('\\', '/').split('/')
        return parts.any { it == ".." }
    }

    private fun normalizeEntryPath(rawName: String): String? {
        val unified = rawName.replace('\\', '/')
        val rawSegments = unified.split('/')
        if (rawSegments.any { it.isEmpty() || it == ".." }) return null
        val cleaned = rawSegments.filter { it != "." }
        if (cleaned.isEmpty()) return null
        val segments = if (cleaned.size > 1 && cleaned.first() == SAVES_DIR_NAME) {
            cleaned.drop(1)
        } else {
            cleaned
        }
        if (segments.isEmpty()) return null
        if (segments.any { seg -> seg.any { ch -> ch.code < 32 } }) return null
        return segments.joinToString("/")
    }

    private fun isIgnoredMetadata(normalizedPath: String): Boolean {
        val parts = normalizedPath.split('/')
        return parts.firstOrNull() == "__MACOSX" || parts.lastOrNull()?.startsWith("._") == true
    }

    private fun isAllowedSavePath(relativePath: String): Boolean {
        return !hasUnsafePathToken(relativePath) &&
            normalizeEntryPath(relativePath) != null &&
            isAllowedSaveExtension(relativePath)
    }

    private fun isAllowedSaveExtension(path: String): Boolean {
        val lower = path.lowercase(Locale.US)
        return lower.endsWith(".wcs") || lower.endsWith(".sav")
    }

    fun listGameSaveSlots(context: Context, gameDir: File): List<GameSaveSlot> {
        val saveDir = runCatching {
            NativeSaveBridge.gameSaveDir(savesRoot(context), gameDir)
        }.getOrNull() ?: return emptyList()
        if (!saveDir.isDirectory) return emptyList()
        val children = saveDir.listFiles() ?: return emptyList()
        val slots = ArrayList<GameSaveSlot>()
        for (child in children) {
            if (!child.isFile || Files.isSymbolicLink(child.toPath())) continue
            if (!child.name.lowercase(Locale.US).endsWith(".wcs")) continue
            val key = NativeSaveBridge.readWcsKey(child) ?: continue
            val displayName = key.substringAfterLast('/')
            if (displayName.isNotEmpty()) {
                slots.add(GameSaveSlot(key = key, displayName = displayName, wcsFile = child))
            }
        }
        slots.sortBy { it.key.lowercase(Locale.US) }
        return slots
    }

    fun resolveDocumentName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun suggestSlotIndexFromName(fileName: String?): Int? {
        if (fileName.isNullOrBlank()) return null
        val match = Regex("(?i)SaveData(\\d{1,2})\\.sav$").find(fileName.trim()) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 0..99 }
    }

    fun exportNativeSav(
        context: Context,
        gameDir: File,
        slot: GameSaveSlot,
        destination: Uri,
    ): NativeSavExportResult {
        var tempSav: File? = null
        return try {
            val tmp = File.createTempFile("wolf-export-", ".sav", context.cacheDir)
            tempSav = tmp
            val ok = NativeSaveBridge.exportSav(gameDir, context.cacheDir, slot.wcsFile, tmp)
            if (!ok || !tmp.isFile) {
                return NativeSavExportResult.Error("Native .sav export returned false")
            }
            val out = context.contentResolver.openOutputStream(destination)
                ?: return NativeSavExportResult.Error("Cannot open output stream")
            BufferedOutputStream(out).use { dest ->
                FileInputStream(tmp).use { src ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = src.read(buffer)
                        if (read < 0) break
                        dest.write(buffer, 0, read)
                    }
                }
            }
            NativeSavExportResult.Success(slot.displayName)
        } catch (e: IllegalStateException) {
            NativeSavExportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: IOException) {
            NativeSavExportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: SecurityException) {
            NativeSavExportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: UnsatisfiedLinkError) {
            NativeSavExportResult.Error(e.message ?: e.javaClass.simpleName)
        } finally {
            tempSav?.delete()
        }
    }

    fun importNativeSav(
        context: Context,
        gameDir: File,
        source: Uri,
        slotKey: String,
    ): NativeSavImportResult {
        var tempSav: File? = null
        return try {
            val root = savesRoot(context)
            if (!root.exists() && !root.mkdirs()) {
                return NativeSavImportResult.Error("Cannot create saves directory")
            }
            val input = context.contentResolver.openInputStream(source)
                ?: return NativeSavImportResult.Error("Cannot open input stream")
            val tmp = File.createTempFile("wolf-import-", ".sav", context.cacheDir)
            tempSav = tmp
            var totalBytes = 0L
            BufferedInputStream(input).use { src ->
                FileOutputStream(tmp).use { out ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = src.read(buffer)
                        if (read < 0) break
                        totalBytes += read
                        if (totalBytes > MAX_FILE_BYTES) {
                            throw IOException("Save file exceeds size limit")
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
            val wcsOut = NativeSaveBridge.slotFilePath(root, gameDir, slotKey)
            val ok = NativeSaveBridge.importSav(gameDir, context.cacheDir, tmp, wcsOut, slotKey)
            if (!ok || !wcsOut.isFile) {
                return NativeSavImportResult.Error("Native .sav import returned false")
            }
            NativeSavImportResult.Success(slotKey.substringAfterLast('/'))
        } catch (e: IllegalStateException) {
            NativeSavImportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: IOException) {
            NativeSavImportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: SecurityException) {
            NativeSavImportResult.Error(e.message ?: e.javaClass.simpleName)
        } catch (e: UnsatisfiedLinkError) {
            NativeSavImportResult.Error(e.message ?: e.javaClass.simpleName)
        } finally {
            tempSav?.delete()
        }
    }
}
