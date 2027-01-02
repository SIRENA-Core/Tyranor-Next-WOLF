package com.tyranor.runtime.wolf

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.Locale

data class CacheStats(
    val bytes: Long,
    val entries: Int,
)

object CacheManager {
    private const val CACHE_DIR_NAME = "wolf-runtime"
    private const val MAX_DEPTH = 32

    fun cacheRoot(context: Context): File = File(context.cacheDir, CACHE_DIR_NAME)

    fun inspect(context: Context): CacheStats {
        val root = cacheRoot(context)
        if (!root.exists() || Files.isSymbolicLink(root.toPath()) || !root.isDirectory) {
            return CacheStats(0L, 0)
        }
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return CacheStats(0L, 0)
        val rootPath = canonicalRoot.toPath()
        val topChildren = canonicalRoot.listFiles() ?: return CacheStats(0L, 0)

        var totalBytes = 0L
        var entryCount = 0

        fun walkBytes(file: File, depth: Int) {
            if (depth > MAX_DEPTH) return
            if (Files.isSymbolicLink(file.toPath())) return
            val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return
            if (!canonical.toPath().startsWith(rootPath)) return
            if (canonical.isDirectory) {
                val children = canonical.listFiles() ?: return
                for (child in children) {
                    walkBytes(child, depth + 1)
                }
            } else if (canonical.isFile) {
                totalBytes += canonical.length().coerceAtLeast(0L)
            }
        }

        for (child in topChildren) {
            if (Files.isSymbolicLink(child.toPath())) continue
            val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
            if (!canonical.toPath().startsWith(rootPath)) continue
            entryCount++
            walkBytes(canonical, 1)
        }
        return CacheStats(totalBytes, entryCount)
    }

    fun clear(context: Context): Long {
        val root = cacheRoot(context)
        if (!root.exists() || Files.isSymbolicLink(root.toPath()) || !root.isDirectory) {
            return 0L
        }
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return 0L
        val rootPath = canonicalRoot.toPath()
        var freedBytes = 0L

        fun deleteTree(file: File, depth: Int) {
            if (depth > MAX_DEPTH) return
            if (Files.isSymbolicLink(file.toPath())) return
            val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return
            if (!canonical.toPath().startsWith(rootPath)) return
            if (canonical.isDirectory) {
                val children = canonical.listFiles()
                if (children != null) {
                    for (child in children) {
                        deleteTree(child, depth + 1)
                    }
                }
                canonical.delete()
            } else if (canonical.isFile) {
                val size = canonical.length().coerceAtLeast(0L)
                if (canonical.delete()) {
                    freedBytes += size
                }
            }
        }

        val topChildren = canonicalRoot.listFiles() ?: return 0L
        for (child in topChildren) {
            deleteTree(child, 1)
        }
        canonicalRoot.delete()
        return freedBytes
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }
}
