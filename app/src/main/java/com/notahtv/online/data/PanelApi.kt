package com.notahtv.online.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.notahtv.online.config.DnsConfig
import com.notahtv.online.config.PanelConfigData
import kotlinx.coroutines.Dispatchers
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

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val gson = Gson()

    /**
     * Consulta listas vinculadas somente pelo endereço MAC (sem chave do dispositivo).
     */
    suspend fun fetchPlaylistsByMac(mac: String): MacLookupResponse =
        withContext(Dispatchers.IO) {
            try {
                val encMac = URLEncoder.encode(mac, "UTF-8")
                val url = "${DnsConfig.PANEL_API_URL}?action=mac&mac=$encMac"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful || body.isBlank()) {
                        return@withContext MacLookupResponse(false, "Erro ao consultar painel.")
                    }
                    gson.fromJson(body, MacLookupResponse::class.java)
                        ?: MacLookupResponse(false, "Resposta inválida do painel.")
                }
            } catch (e: Exception) {
                MacLookupResponse(false, "Sem conexão com o painel. Verifique sua internet.")
            }
        }

    suspend fun requestAutoTest(testApiUrl: String, mac: String): AutoTestResult =
        withContext(Dispatchers.IO) {
            if (testApiUrl.isBlank()) {
                return@withContext AutoTestResult(false, error = "Teste automático não configurado no painel.")
            }
            try {
                val jsonPayload = """{"mac":"$mac","app":"NotahTVOnline"}"""
                val req = Request.Builder()
                    .url(testApiUrl)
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
                        AutoTestResult(false, error = "O painel de teste não retornou credenciais válidas.")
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
