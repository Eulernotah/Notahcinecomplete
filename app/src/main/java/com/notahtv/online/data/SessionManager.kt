package com.notahtv.online.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SessionManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("notah_tv_session", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun saveXtreamSession(
        dns: String,
        username: String,
        password: String,
        expDateUnix: String?,
        status: String?,
        playlistName: String = "Lista Principal"
    ) {
        prefs.edit()
            .putString(KEY_MODE, MODE_XTREAM)
            .putString(KEY_DNS, dns)
            .putString(KEY_USER, username)
            .putString(KEY_PASS, password)
            .putString(KEY_M3U, "")
            .putString(KEY_EXP, expDateUnix ?: "")
            .putString(KEY_STATUS, status ?: "Active")
            .putString(KEY_PLAYLIST_NAME, playlistName)
            .apply()
    }

    fun saveM3uSession(m3uUrl: String, playlistName: String = "Lista M3U") {
        prefs.edit()
            .putString(KEY_MODE, MODE_M3U)
            .putString(KEY_M3U, m3uUrl)
            .putString(KEY_PLAYLIST_NAME, playlistName)
            .putString(KEY_STATUS, "Ativo")
            .apply()
    }

    fun savePlaylistsCache(list: List<RemotePlaylist>) {
        prefs.edit().putString(KEY_PLAYLISTS_JSON, gson.toJson(list)).apply()
    }

    fun getPlaylistsCache(): List<RemotePlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS_JSON, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<RemotePlaylist>>() {}.type
            gson.fromJson(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isLoggedIn(): Boolean {
        return when (getMode()) {
            MODE_M3U -> !getM3uUrl().isNullOrBlank()
            else -> !getDns().isNullOrBlank() &&
                !getUsername().isNullOrBlank() &&
                !getPassword().isNullOrBlank()
        }
    }

    fun getMode(): String = prefs.getString(KEY_MODE, MODE_XTREAM) ?: MODE_XTREAM
    fun isM3uMode(): Boolean = getMode() == MODE_M3U
    fun getDns(): String? = prefs.getString(KEY_DNS, null)
    fun getUsername(): String? = prefs.getString(KEY_USER, null)
    fun getPassword(): String? = prefs.getString(KEY_PASS, null)
    fun getM3uUrl(): String? = prefs.getString(KEY_M3U, null)
    fun getPlaylistName(): String = prefs.getString(KEY_PLAYLIST_NAME, "Lista Principal") ?: "Lista Principal"

    fun getFormattedExpDate(): String {
        if (isM3uMode()) return "Lista M3U"
        val raw = prefs.getString(KEY_EXP, "") ?: ""
        val unix = raw.toLongOrNull() ?: return "Ilimitado"
        if (unix <= 0L) return "Ilimitado"
        return try {
            val sdf = SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR"))
            sdf.format(Date(unix * 1000L))
        } catch (_: Exception) {
            "Ativo"
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val MODE_XTREAM = "XTREAM"
        const val MODE_M3U = "M3U"

        private const val KEY_MODE = "session_mode"
        private const val KEY_DNS = "active_dns"
        private const val KEY_USER = "username"
        private const val KEY_PASS = "password"
        private const val KEY_M3U = "m3u_url"
        private const val KEY_EXP = "exp_date"
        private const val KEY_STATUS = "status"
        private const val KEY_PLAYLIST_NAME = "playlist_name"
        private const val KEY_PLAYLISTS_JSON = "cached_playlists"
    }
}
