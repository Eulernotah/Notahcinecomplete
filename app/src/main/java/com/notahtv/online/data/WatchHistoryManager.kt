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
    val updatedAt: Long = System.currentTimeMillis(),
    val seriesId: Int = 0,
    val episodeId: String = ""
)

object WatchHistoryManager {

    private const val PREFS = "notah_watch_history"
    private const val KEY_LIST = "items_json"
    private const val MAX_ITEMS = 30
    private val gson = Gson()

    private val EPISODE_SUFFIX_REGEX = Regex(
        """(?i)(?:\s*[-–|]\s*|\s+)(?:[ts]\s*(\d{1,2})\s*e\s*(\d{1,3})|temporada\s*(\d{1,2})\s*.*?(?:ep(?:is[oó]dio)?\.?\s*(\d{1,3}))).*$"""
    )

    fun extractSeriesKey(title: String, url: String, isLive: Boolean): String? {
        if (isLive) return null
        val match = EPISODE_SUFFIX_REGEX.find(title)
        if (match != null) {
            val base = title.substring(0, match.range.first).trim().lowercase()
            if (base.isNotBlank()) return base
        }
        if (url.lowercase().contains("/series/")) {
            val base = title.substringBefore(" - T").substringBefore(" - S").trim().lowercase()
            if (base.isNotBlank()) return base
        }
        return null
    }

    fun formatDisplayTitle(title: String): String {
        val match = EPISODE_SUFFIX_REGEX.find(title) ?: return title
        val season = match.groupValues[1].ifBlank { match.groupValues[3] }
        val ep = match.groupValues[2].ifBlank { match.groupValues[4] }
        val base = title.substring(0, match.range.first).trim()
        return if (season.isNotBlank() && ep.isNotBlank() && base.isNotBlank()) {
            "T${season}•E${ep} $base"
        } else {
            title
        }
    }

    fun saveProgress(
        context: Context,
        url: String,
        title: String,
        posterUrl: String,
        isLive: Boolean,
        positionMs: Long,
        durationMs: Long,
        seriesId: Int = 0,
        episodeId: String = ""
    ) {
        if (url.isBlank() || title.isBlank()) return
        val current = getHistory(context).toMutableList()
        val newSeriesKey = extractSeriesKey(title, url, isLive)

        val prevMatch = current.firstOrNull { it.url == url }
        val resolvedSeriesId = if (seriesId > 0) seriesId else (prevMatch?.seriesId ?: 0)
        val resolvedEpisodeId = if (episodeId.isNotBlank()) episodeId else (prevMatch?.episodeId.orEmpty())

        current.removeAll { existing ->
            existing.url == url ||
                (newSeriesKey != null && extractSeriesKey(existing.title, existing.url, existing.isLive) == newSeriesKey)
        }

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
                updatedAt = System.currentTimeMillis(),
                seriesId = resolvedSeriesId,
                episodeId = resolvedEpisodeId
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
        val parsed: List<WatchHistoryItem> = try {
            val type = object : TypeToken<List<WatchHistoryItem>>() {}.type
            gson.fromJson(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        // Mantém apenas o último episódio de cada série (mesmo para históricos antigos)
        val seenSeries = HashSet<String>()
        val result = ArrayList<WatchHistoryItem>(parsed.size)
        for (item in parsed) {
            val key = extractSeriesKey(item.title, item.url, item.isLive)
            if (key == null || seenSeries.add(key)) {
                result.add(item)
            }
        }
        return result
    }

    fun findSavedPosition(context: Context, url: String): Long {
        return getHistory(context).firstOrNull { it.url == url }?.positionMs ?: 0L
    }

    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
