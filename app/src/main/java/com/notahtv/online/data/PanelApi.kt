package com.notahtv.online.data

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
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
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val gson = Gson()

    /**
     * Consulta listas vinculadas pelo endereço MAC com parsing seguro (à prova de null/números do Sheets),
     * retry automático e fallback de formato (com e sem dois pontos).
     */
    suspend fun fetchPlaylistsByMac(mac: String): MacLookupResponse =
        withContext(Dispatchers.IO) {
            val cleanMac = mac.trim().uppercase()
            val primary = queryMacOnceWithRetry(cleanMac)

            if (primary.ok && primary.playlists.isNotEmpty()) {
                return@withContext primary
            }

            // Fallback: caso o MAC tenha sido cadastrado no painel sem ":" (ex: 02AABBCCDDEE)
            val compactMac = cleanMac.replace(":", "").replace("-", "").replace(" ", "")
            if (primary.ok && compactMac.isNotBlank() && compactMac != cleanMac) {
                val secondary = queryMacOnceWithRetry(compactMac)
                if (secondary.ok && secondary.playlists.isNotEmpty()) {
                    return@withContext secondary.copy(config = secondary.config ?: primary.config)
                }
            }

            primary
        }

    private suspend fun queryMacOnceWithRetry(macQuery: String): MacLookupResponse {
        var lastError = "Sem conexão com o servidor de ativação. Tente novamente."

        for (attempt in 1..2) {
            try {
                val encMac = URLEncoder.encode(macQuery, "UTF-8")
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
                        val parsed = parseMacResponseSafely(body)
                        if (parsed != null) {
                            return parsed
                        }
                        lastError = "Resposta inválida do servidor de ativação."
                    }
                }
            } catch (_: UnknownHostException) {
                lastError = "Sem acesso à internet. Verifique o Wi-Fi/cabo da TV Box."
            } catch (_: SocketTimeoutException) {
                lastError = "O servidor de ativação demorou para responder. Tente novamente."
            } catch (_: Exception) {
                lastError = "Falha de conexão com o servidor de ativação. Tente novamente."
            }
            if (attempt == 1) delay(900)
        }

        return MacLookupResponse(false, lastError)
    }

    private fun parseMacResponseSafely(body: String): MacLookupResponse? {
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val ok = root.get("ok")?.let { safeBool(it, default = false) } ?: false
            val error = pickField(root, "error", "message", "msg").ifBlank { null }

            val config: PanelConfigData? = try {
                if (root.has("config") && root.get("config").isJsonObject) {
                    gson.fromJson(root.getAsJsonObject("config"), PanelConfigData::class.java)
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }

            val playlists = ArrayList<RemotePlaylist>()
            val rawArray = when {
                root.has("playlists") && root.get("playlists").isJsonArray -> root.getAsJsonArray("playlists")
                root.has("listas") && root.get("listas").isJsonArray -> root.getAsJsonArray("listas")
                else -> null
            }

            rawArray?.forEach { el ->
                if (!el.isJsonObject) return@forEach
                val obj = el.asJsonObject
                val ativo = pickField(obj, "ativo", "active", "status").ifBlank { "SIM" }
                if (!isPlaylistActive(ativo)) return@forEach

                val m3u = pickField(obj, "m3u_url", "m3u", "url", "playlist", "link")
                val user = pickField(obj, "usuario", "username", "user", "login")
                val pass = pickField(obj, "senha", "password", "pass")
                val dns = pickField(obj, "dns", "host", "server", "servidor")
                val rawTipo = pickField(obj, "tipo", "type")
                val tipo = when {
                    rawTipo.isNotBlank() -> rawTipo.uppercase()
                    m3u.isNotBlank() && user.isBlank() -> "M3U"
                    else -> "XTREAM"
                }

                // Só inclui se tiver dados utilizáveis (M3U ou usuário+senha)
                if (m3u.isBlank() && (user.isBlank() || pass.isBlank())) return@forEach

                playlists.add(
                    RemotePlaylist(
                        id = pickField(obj, "id"),
                        mac = pickField(obj, "mac"),
                        nomeLista = pickField(obj, "nome_lista", "nome", "name", "lista").ifBlank { "Lista Principal" },
                        tipo = tipo,
                        dns = dns,
                        usuario = user,
                        senha = pass,
                        m3uUrl = m3u,
                        ativo = ativo
                    )
                )
            }

            MacLookupResponse(
                ok = ok,
                error = error,
                config = config,
                playlists = playlists
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun isPlaylistActive(raw: String): Boolean {
        val v = raw.trim().uppercase()
        if (v.isBlank()) return true
        return v !in setOf("NAO", "NÃO", "NO", "FALSE", "0", "INATIVO", "BLOQUEADO", "DESATIVADO")
    }

    private fun safeBool(el: JsonElement, default: Boolean): Boolean {
        return try {
            if (el.isJsonNull) default
            else if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) el.asBoolean
            else el.asString.equals("true", ignoreCase = true) || el.asString == "1"
        } catch (_: Exception) {
            default
        }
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
                    val obj = JsonParser.parseString(body).asJsonObject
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
                val el = obj.get(k)
                if (el.isJsonPrimitive) {
                    val v = el.asString.trim()
                    if (v.isNotBlank()) return v
                }
            }
        }
        return ""
    }
}
