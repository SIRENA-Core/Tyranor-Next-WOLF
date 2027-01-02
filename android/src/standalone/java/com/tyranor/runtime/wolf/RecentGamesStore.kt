package com.tyranor.runtime.wolf

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class RecentGame(
    val path: String,
    val name: String,
    val lastPlayedAt: Long,
)

internal class RecentGamesStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun record(dir: File, displayName: String? = null) {
        val canonical = runCatching { dir.canonicalFile }.getOrElse { dir }
        val normalizedPath = canonical.path
        val name = displayName?.takeIf { it.isNotBlank() }
            ?: canonical.name.ifBlank { normalizedPath }
        val now = System.currentTimeMillis()
        val updated = buildList {
            add(RecentGame(normalizedPath, name, now))
            readAll().filterTo(this) { it.path != normalizedPath }
        }.sortedByDescending { it.lastPlayedAt }.take(MAX_RECENT)
        saveAll(updated)
    }

    @Synchronized
    fun loadExisting(): List<RecentGame> {
        val stored = readAll()
        val seen = HashSet<String>()
        val valid = stored
            .sortedByDescending { it.lastPlayedAt }
            .filter { entry ->
                entry.path.isNotBlank() &&
                    seen.add(entry.path) &&
                    File(entry.path).isDirectory
            }
            .take(MAX_RECENT)
        if (valid.size != stored.size) {
            saveAll(valid)
        }
        return valid
    }

    private fun readAll(): List<RecentGame> {
        val raw = prefs.getString(KEY_RECENT_GAMES, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = ArrayList<RecentGame>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val path = item.optString("path").trim()
            if (path.isEmpty()) continue
            val name = item.optString("name").ifBlank { File(path).name.ifBlank { path } }
            val lastPlayedAt = item.optLong("lastPlayedAt", 0L)
            result.add(RecentGame(path, name, lastPlayedAt))
        }
        return result
    }

    private fun saveAll(entries: List<RecentGame>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("path", entry.path)
                    .put("name", entry.name)
                    .put("lastPlayedAt", entry.lastPlayedAt)
            )
        }
        prefs.edit().putString(KEY_RECENT_GAMES, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "wolf_standalone_prefs"
        private const val KEY_RECENT_GAMES = "recent_games"
        private const val MAX_RECENT = 8
    }
}
