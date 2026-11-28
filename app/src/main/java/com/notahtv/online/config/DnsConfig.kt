package com.notahtv.online.config

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class PanelConfigData(
    @SerializedName("dns_list")
    val dnsList: List<String> = emptyList(),
    @SerializedName("logo_url")
    val logoUrl: String = "",
    @SerializedName("background_url")
    val backgroundUrl: String = "",
    @SerializedName("test_api_url")
    val testApiUrl: String = "",
    @SerializedName("app_message")
    val appMessage: String = ""
)

data class PanelConfigEnvelope(
    @SerializedName("ok")
    val ok: Boolean = false,
    @SerializedName("config")
    val config: PanelConfigData? = null
)

object DnsConfig {

    const val PANEL_API_URL: String =
        "https://script.google.com/macros/s/AKfycbxQcSn6PnbnFpXGAbS1aXsJxrwR3u1Sbj5eL1wQFrfu1QAqoULui8Q7LskqGUQU4aYvjw/exec"

    val FALLBACK_DNS_LIST: List<String> = listOf(
        "http://dns2.ppblack.com",
        "http://dns.pulseblack.cc",
        "http://dns.pulsepp.com"
    )

    // Timeout curto para nunca travar a abertura do aplicativo
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val gson = Gson()
    private const val PREFS_NAME = "notah_panel_cache"
    private const val KEY_JSON = "cached_config_json"

    @Volatile
    var cachedConfig: PanelConfigData = PanelConfigData(dnsList = FALLBACK_DNS_LIST)
        private set

    fun restoreLocalCache(context: Context) {
        try {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_JSON, null)
            if (!raw.isNullOrBlank()) {
                val parsed = gson.fromJson(raw, PanelConfigData::class.java)
                if (parsed != null && parsed.dnsList.isNotEmpty()) {
                    cachedConfig = parsed
                }
            }
        } catch (_: Exception) {}
    }

    fun normalizeDns(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    suspend fun loadPanelConfig(context: Context? = null, forceRefresh: Boolean = false): PanelConfigData =
        withContext(Dispatchers.IO) {
            if (!forceRefresh && cachedConfig.dnsList.isNotEmpty()) {
                return@withContext cachedConfig
            }

            try {
                val req = Request.Builder()
                    .url("$PANEL_API_URL?action=config")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val envelope = gson.fromJson(body, PanelConfigEnvelope::class.java)
                        val cfg = envelope?.config
                        if (envelope?.ok == true && cfg != null) {
                            val combined = LinkedHashSet<String>()
                            cfg.dnsList.forEach { u ->
                                val norm = normalizeDns(u)
                                if (norm.isNotBlank()) combined.add(norm)
                            }
                            FALLBACK_DNS_LIST.forEach { u ->
                                val norm = normalizeDns(u)
                                if (norm.isNotBlank()) combined.add(norm)
                            }
                            val updated = cfg.copy(dnsList = combined.toList())
                            cachedConfig = updated
                            context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                                ?.edit()
                                ?.putString(KEY_JSON, gson.toJson(updated))
                                ?.apply()
                            return@withContext updated
                        }
                    }
                }
            } catch (_: Exception) {
                // Usa cache local ou fallback imediatamente
            }

            if (cachedConfig.dnsList.isEmpty()) {
                cachedConfig = cachedConfig.copy(dnsList = FALLBACK_DNS_LIST.map { normalizeDns(it) })
            }
            cachedConfig
        }

    suspend fun getActiveDnsList(forceRefresh: Boolean = false): List<String> {
        return loadPanelConfig(forceRefresh = forceRefresh).dnsList
    }
}
