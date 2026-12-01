package com.notahtv.online.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.notahtv.online.config.DnsConfig
import com.notahtv.online.config.PanelConfigData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class RemotePlaylist(
    @SerializedName("id") val id: String = "",
    @SerializedName("mac") val mac: String = "",
    @SerializedName("nome_lista") val nomeLista: String = "Lista",
    @SerializedName("tipo") val tipo: String = "XTREAM",
    @SerializedName("dns") val dns: String = "",
    @SerializedName("usuario") val usuario: String = "",
    @SerializedName("senha") val senha: String = "",
    @SerializedName("m3u_url") val m3uUrl: String = "",
    @SerializedName("ativo") val ativo: String = "SIM"
)

data class MacLookupResponse(
    @SerializedName("ok") val ok: Boolean = false,
    @SerializedName("error") val error: String? = null,
    @SerializedName("config") val config: PanelConfigData? = null,
    @SerializedName("playlists") val playlists: List<RemotePlaylist> = emptyList()
)

data class AutoTestResult(
    val success: Boolean,
    val username: String = "",
    val password: String = "",
    val dns: String = "",
    val m3uUrl: String = "",
    val error: String = ""
)

object PanelApi {

    // Timeouts mais altos para suportar cold-start e redirects do Google Apps Script em TV Boxes
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val gson = Gson()

    /**
     * Consulta listas vinculadas pelo endereço MAC com retry automático e normalização.
     */
    suspend fun fetchPlaylistsByMac(mac: String): MacLookupResponse =
        withContext(Dispatchers.IO) {
            val cleanMac = mac.trim().uppercase()
            var lastError = "Sem conexão com o servidor de ativação. Tente novamente."

            for (attempt in 1..2) {
                try {
                    val encMac = URLEncoder.encode(cleanMac, "UTF-8")
                    val sep = if (DnsConfig.PANEL_API_URL.contains("?")) "&" else "?"
                    val url = "${DnsConfig.PANEL_API_URL}${sep}action=mac&mac=$encMac&t=${System.currentTimeMillis()}"
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 (Android TV; NotahCineTV)")
                        .header("Accept", "application/json")
                        .header("Cache-Control", "no-cache")
                        .get()
                        .build()

                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty().trim()
                        if (!resp.isSuccessful || body.isBlank()) {
                            lastError = "Servidor temporariamente indisponível (HTTP ${resp.code})."
                        } else if (!body.startsWith("{")) {
                            lastError = "Resposta inesperada do servidor de ativação. Tente novamente."
                        } else {
                            val parsed = gson.fromJson(body, MacLookupResponse::class.java)
                            if (parsed != null) {
                                return@withContext parsed
                            }
                            lastError = "Resposta inválida do servidor."
                        }
                    }
                } catch (_: Exception) {
                    lastError = "Sem conexão com o servidor de ativação. Verifique a internet e tente novamente."
                }
                if (attempt == 1) delay(800)
            }

            MacLookupResponse(false, lastError)
        }

    suspend fun requestAutoTest(testApiUrl: String, mac: String): AutoTestResult =
        withContext(Dispatchers.IO) {
            if (testApiUrl.isBlank()) {
                return@withContext AutoTestResult(false, error = "Teste automático indisponível no momento.")
            }
            try {
                val jsonPayload = """{"mac":"${mac.trim().uppercase()}","app":"NotahTVOnline"}"""
                val req = Request.Builder()
                    .url(testApiUrl)
                    .header("User-Agent", "Mozilla/5.0 (Android TV; NotahCineTV)")
                    .post(jsonPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful || body.isBlank()) {
                        return@withContext AutoTestResult(false, error = "Servidor de teste indisponível (HTTP ${resp.code}).")
                    }
                    val obj = gson.fromJson(body, JsonObject::class.java)
                    val user = pickField(obj, "username", "user", "usuario", "login")
                    val pass = pickField(obj, "password", "pass", "senha")
                    val dns = pickField(obj, "dns", "server", "host")
                    val m3u = pickField(obj, "m3u_url", "m3u", "playlist")

                    if (m3u.isNotBlank() || (user.isNotBlank() && pass.isNotBlank())) {
                        AutoTestResult(true, user, pass, dns, m3u)
                    } else {
                        AutoTestResult(false, error = "O servidor de teste não retornou credenciais válidas.")
                    }
                }
            } catch (_: Exception) {
                AutoTestResult(false, error = "Falha ao solicitar teste automático.")
            }
        }

    private fun pickField(obj: JsonObject?, vararg keys: String): String {
        if (obj == null) return ""
        for (k in keys) {
            if (obj.has(k) && !obj.get(k).isJsonNull) {
                val v = obj.get(k).asString.trim()
                if (v.isNotBlank()) return v
            }
        }
        return ""
    }
}
