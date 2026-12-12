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
        "http://dns.pulsepp.com",
        "http://connstar.xyz"
    )

    // DNS desativados filtrados mesmo se vierem do cache antigo ou do painel remoto
    private val BLOCKED_DNS_HOSTS: Set<String> = setOf(
        "dns.pulseblack.cc"
    )

    // Timeout equilibrado para suportar cold-start do Google Apps Script em TV Boxes
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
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
                    cachedConfig = sanitizeConfig(parsed)
                }
            }
        } catch (_: Exception) {}
    }

    fun isBlockedDns(url: String): Boolean {
        val low = url.trim().lowercase()
        return BLOCKED_DNS_HOSTS.any { low.contains(it) }
    }

    fun normalizeDns(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return if (isBlockedDns(withScheme)) "" else withScheme
    }

    private fun sanitizeConfig(cfg: PanelConfigData): PanelConfigData {
        val combined = LinkedHashSet<String>()
        cfg.dnsList.forEach { u ->
            val norm = normalizeDns(u)
            if (norm.isNotBlank()) combined.add(norm)
        }
        FALLBACK_DNS_LIST.forEach { u ->
            val norm = normalizeDns(u)
            if (norm.isNotBlank()) combined.add(norm)
        }
        return cfg.copy(dnsList = combined.toList())
    }

    fun applyRemoteConfig(context: Context?, cfg: PanelConfigData?): PanelConfigData {
        if (cfg == null) return cachedConfig
        val updated = sanitizeConfig(cfg)
        cachedConfig = updated
        try {
            context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putString(KEY_JSON, gson.toJson(updated))
                ?.apply()
        } catch (_: Exception) {}
        return updated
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
                            return@withContext applyRemoteConfig(context, cfg)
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
