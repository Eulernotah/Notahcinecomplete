package com.notahtv.online.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class M3uEntry(
    val title: String,
    val group: String,
    val logo: String,
    val url: String
)

data class ExtractedXtreamCredentials(
    val dns: String,
    val username: String,
    val password: String
)

object M3uParser {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val logoRegex = Regex("""tvg-logo="([^"]*)"""")
    private val groupRegex = Regex("""group-title="([^"]*)"""")

    private val redirectClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private const val IPTV_USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"

    /**
     * Resolve links M3U encurtados (ex: bit.ly, tinyurl) seguindo redirecionamentos HTTP
     * sem baixar o conteúdo da playlist, permitindo detectar credenciais Xtream reais.
     */
    suspend fun resolveFinalUrl(m3uUrl: String): String = withContext(Dispatchers.IO) {
        val clean = m3uUrl.trim()
        if (extractXtreamCredentials(clean) != null) return@withContext clean
        try {
            val req = Request.Builder()
                .url(clean)
                .header("User-Agent", IPTV_USER_AGENT)
                .head()
                .build()
            redirectClient.newCall(req).execute().use { resp ->
                val resolved = resp.request.url.toString()
                if (resolved.isNotBlank()) return@withContext resolved
            }
        } catch (_: Exception) {
            // Alguns servidores IPTV não aceitam HEAD; tenta GET abortando a leitura imediatamente
            try {
                val req = Request.Builder()
                    .url(clean)
                    .header("User-Agent", IPTV_USER_AGENT)
                    .get()
                    .build()
                redirectClient.newCall(req).execute().use { resp ->
                    val resolved = resp.request.url.toString()
                    if (resolved.isNotBlank()) return@withContext resolved
                }
            } catch (_: Exception) {
            }
        }
        clean
    }

    /**
     * Detecta automaticamente se o link M3U é de um servidor Xtream Codes
     * (ex: http://servidor.com/get.php?username=XXX&password=YYY&type=m3u_plus)
     * para usar a API nativa ultrarrápida (Filmes, Séries, TV ao Vivo, Netflix/Max/etc. e Slides!).
     */
    fun extractXtreamCredentials(m3uUrl: String): ExtractedXtreamCredentials? {
        return try {
            val uri = Uri.parse(m3uUrl.trim())
            val scheme = uri.scheme ?: return null
            val host = uri.host ?: return null
            val user = uri.getQueryParameter("username")?.trim().orEmpty()
            val pass = uri.getQueryParameter("password")?.trim().orEmpty()
            if (user.isBlank() || pass.isBlank()) return null

            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            val dns = "$scheme://$host$portPart"
            ExtractedXtreamCredentials(dns, user, pass)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Leitura em streaming linha a linha (não estoura memória mesmo em listas M3U gigantes).
     */
    suspend fun fetchAndParse(m3uUrl: String, maxEntries: Int = 8000): List<M3uEntry> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url(m3uUrl)
                    .header("User-Agent", IPTV_USER_AGENT)
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext emptyList()
                    val stream = resp.body?.byteStream() ?: return@withContext emptyList()
                    val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 65536)

                    val result = ArrayList<M3uEntry>()
                    var currentTitle = ""
                    var currentGroup = "Geral"
                    var currentLogo = ""

                    var rawLine: String? = reader.readLine()
                    while (rawLine != null && result.size < maxEntries) {
                        val line = rawLine.trim()
                        if (line.startsWith("#EXTINF", ignoreCase = true)) {
                            currentLogo = logoRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
                            currentGroup = groupRegex.find(line)?.groupValues?.getOrNull(1)
                                ?.ifBlank { "Geral" } ?: "Geral"
                            val commaIdx = line.lastIndexOf(',')
                            currentTitle = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                                line.substring(commaIdx + 1).trim()
                            } else {
                                "Canal"
                            }
                        } else if (line.isNotEmpty() && !line.startsWith("#")) {
                            if (line.startsWith("http://") || line.startsWith("https://")) {
                                result.add(
                                    M3uEntry(
                                        title = currentTitle.ifBlank { "Canal ${result.size + 1}" },
                                        group = currentGroup,
                                        logo = currentLogo,
                                        url = line
                                    )
                                )
                                currentTitle = ""
                            }
                        }
                        rawLine = reader.readLine()
                    }
                    result
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
}
