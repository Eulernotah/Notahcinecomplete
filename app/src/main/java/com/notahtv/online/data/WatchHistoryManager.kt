package com.notahtv.online.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class WatchHistoryItem(
    val url: String,
    val title: String,
    val posterUrl: String = "",
    val isLive: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

object WatchHistoryManager {

    private const val PREFS = "notah_watch_history"
    private const val KEY_LIST = "items_json"
    private const val MAX_ITEMS = 30
    private val gson = Gson()

    fun saveProgress(
        context: Context,
        url: String,
        title: String,
        posterUrl: String,
        isLive: Boolean,
        positionMs: Long,
        durationMs: Long
    ) {
        if (url.isBlank() || title.isBlank()) return
        val current = getHistory(context).toMutableList()
        current.removeAll { it.url == url }

        // Se já passou de 95% do filme/episódio, reseta para o início (0) para poder rever
        val cleanPos = if (!isLive && durationMs > 0 && positionMs > (durationMs * 0.95).toLong()) {
            0L
        } else {
            positionMs.coerceAtLeast(0L)
        }

        current.add(
            0,
            WatchHistoryItem(
                url = url,
                title = title,
                posterUrl = posterUrl,
                isLive = isLive,
                positionMs = cleanPos,
                durationMs = durationMs.coerceAtLeast(0L),
                updatedAt = System.currentTimeMillis()
            )
        )

        val trimmed = current.take(MAX_ITEMS)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, gson.toJson(trimmed))
            .apply()
    }

    fun getHistory(context: Context): List<WatchHistoryItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LIST, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<WatchHistoryItem>>() {}.type
            gson.fromJson(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun findSavedPosition(context: Context, url: String): Long {
        return getHistory(context).firstOrNull { it.url == url }?.positionMs ?: 0L
    }

    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
