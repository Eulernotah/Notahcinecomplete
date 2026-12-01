package com.notahtv.online.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedMovieItem(
    val id: Int,
    val title: String,
    val imageUrl: String,
    val extension: String?
)

data class SavedSeriesItem(
    val id: Int,
    val title: String,
    val imageUrl: String,
    val plot: String?
)

object UserLibraryManager {

    private const val PREFS_NAME = "notah_user_library_prefs"
    private const val KEY_FAV_MOVIES = "fav_movies"
    private const val KEY_RECENT_MOVIES = "recent_movies"
    private const val KEY_FAV_SERIES = "fav_series"
    private const val KEY_RECENT_SERIES = "recent_series"
    private const val KEY_FAV_CHANNELS = "fav_channel_ids"
    private const val MAX_RECENTS = 40

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ==================== FILMES FAVORITOS ====================

    fun getFavoriteMovies(context: Context): List<SavedMovieItem> =
        readMovies(context, KEY_FAV_MOVIES)

    fun isMovieFavorite(context: Context, movieId: Int): Boolean =
        getFavoriteMovies(context).any { it.id == movieId }

    fun toggleFavoriteMovie(context: Context, item: SavedMovieItem): Boolean {
        val current = getFavoriteMovies(context).toMutableList()
        val exists = current.any { it.id == item.id }
        if (exists) {
            current.removeAll { it.id == item.id }
        } else {
            current.add(0, item)
        }
        saveMovies(context, KEY_FAV_MOVIES, current)
        return !exists
    }

    // ==================== FILMES RECENTES ====================

    fun getRecentMovies(context: Context): List<SavedMovieItem> =
        readMovies(context, KEY_RECENT_MOVIES)

    fun addRecentMovie(context: Context, item: SavedMovieItem) {
        val current = getRecentMovies(context).toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        saveMovies(context, KEY_RECENT_MOVIES, current.take(MAX_RECENTS))
    }

    // ==================== SÉRIES FAVORITAS ====================

    fun getFavoriteSeries(context: Context): List<SavedSeriesItem> =
        readSeries(context, KEY_FAV_SERIES)

    fun isSeriesFavorite(context: Context, seriesId: Int): Boolean =
        getFavoriteSeries(context).any { it.id == seriesId }

    fun toggleFavoriteSeries(context: Context, item: SavedSeriesItem): Boolean {
        val current = getFavoriteSeries(context).toMutableList()
        val exists = current.any { it.id == item.id }
        if (exists) {
            current.removeAll { it.id == item.id }
        } else {
            current.add(0, item)
        }
        saveSeries(context, KEY_FAV_SERIES, current)
        return !exists
    }

    // ==================== SÉRIES RECENTES ====================

    fun getRecentSeries(context: Context): List<SavedSeriesItem> =
        readSeries(context, KEY_RECENT_SERIES)

    fun addRecentSeries(context: Context, item: SavedSeriesItem) {
        if (item.id <= 0 || item.title.isBlank()) return
        val current = getRecentSeries(context).toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        saveSeries(context, KEY_RECENT_SERIES, current.take(MAX_RECENTS))
    }

    // ==================== CANAIS AO VIVO FAVORITOS ====================

    fun getFavoriteChannelIds(context: Context): List<Int> {
        val raw = prefs(context).getString(KEY_FAV_CHANNELS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<Int>(arr.length())
            for (i in 0 until arr.length()) {
                val id = arr.optInt(i, -1)
                if (id > 0) list.add(id)
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isChannelFavorite(context: Context, streamId: Int): Boolean =
        getFavoriteChannelIds(context).contains(streamId)

    fun toggleFavoriteChannel(context: Context, streamId: Int): Boolean {
        val current = getFavoriteChannelIds(context).toMutableList()
        val exists = current.contains(streamId)
        if (exists) {
            current.removeAll { it == streamId }
        } else {
            current.add(0, streamId)
        }
        val arr = JSONArray()
        current.forEach { arr.put(it) }
        prefs(context).edit().putString(KEY_FAV_CHANNELS, arr.toString()).apply()
        return !exists
    }

    fun clearRecents(context: Context) {
        prefs(context).edit()
            .remove(KEY_RECENT_MOVIES)
            .remove(KEY_RECENT_SERIES)
            .apply()
    }

    // ==================== SERIALIZAÇÃO JSON ====================

    private fun readMovies(context: Context, key: String): List<SavedMovieItem> {
        val raw = prefs(context).getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<SavedMovieItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    SavedMovieItem(
                        id = o.optInt("id", 0),
                        title = o.optString("title", ""),
                        imageUrl = o.optString("imageUrl", ""),
                        extension = o.optString("extension", "mp4").ifBlank { "mp4" }
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveMovies(context: Context, key: String, list: List<SavedMovieItem>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("imageUrl", item.imageUrl)
                    put("extension", item.extension.orEmpty())
                }
            )
        }
        prefs(context).edit().putString(key, arr.toString()).apply()
    }

    private fun readSeries(context: Context, key: String): List<SavedSeriesItem> {
        val raw = prefs(context).getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<SavedSeriesItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    SavedSeriesItem(
                        id = o.optInt("id", 0),
                        title = o.optString("title", ""),
                        imageUrl = o.optString("imageUrl", ""),
                        plot = o.optString("plot", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveSeries(context: Context, key: String, list: List<SavedSeriesItem>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("imageUrl", item.imageUrl)
                    put("plot", item.plot.orEmpty())
                }
            )
        }
        prefs(context).edit().putString(key, arr.toString()).apply()
    }
}
