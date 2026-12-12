package com.notahtv.online.data

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.notahtv.online.config.DnsConfig
import com.notahtv.online.data.model.CategoryItem
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.data.model.SeriesInfoResponse
import com.notahtv.online.data.model.SeriesItem
import com.notahtv.online.data.model.ShortEpgResponse
import com.notahtv.online.data.model.VodStreamItem
import com.notahtv.online.data.model.XtreamAuthResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class LoginResult(
    val success: Boolean,
    val activeDns: String = "",
    val authResponse: XtreamAuthResponse? = null,
    val errorMessage: String = ""
)

data class DecodedEpgProgram(
    val title: String,
    val description: String,
    val timeRange: String
)

object XtreamApi {

    private val fastAuthClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val catalogClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val gson = Gson()
    private const val USER_AGENT = "NotahCineTV/2.0 (AndroidTV)"
    private val epgCache = ConcurrentHashMap<Int, List<DecodedEpgProgram>>()

    suspend fun loginWithFailover(
        username: String,
        password: String,
        preferredDns: String = ""
    ): LoginResult = withContext(Dispatchers.IO) {
        val dnsSet = LinkedHashSet<String>()
        val normPref = DnsConfig.normalizeDns(preferredDns)
        if (normPref.isNotBlank()) dnsSet.add(normPref)
        DnsConfig.getActiveDnsList(forceRefresh = false).forEach { dnsSet.add(it) }

        if (dnsSet.isEmpty()) {
            return@withContext LoginResult(false, errorMessage = "Nenhum DNS configurado.")
        }

        val winner = AtomicReference<LoginResult?>(null)
        val firstCredError = AtomicReference<String?>(null)

        coroutineScope {
            val jobs = dnsSet.map { dns ->
                async(Dispatchers.IO) {
                    if (winner.get() != null) return@async
                    val res = trySingleDnsLogin(dns, username, password)
                    if (res.success) {
                        winner.compareAndSet(null, res)
                    } else if (res.errorMessage.contains("incorretos") || res.errorMessage.contains("status:")) {
                        firstCredError.compareAndSet(null, res.errorMessage)
                    }
                }
            }
            jobs.awaitAll()
        }

        winner.get() ?: LoginResult(
            success = false,
            errorMessage = firstCredError.get() ?: "Servidores indisponíveis no momento. Tente novamente."
        )
    }

    private fun trySingleDnsLogin(dns: String, username: String, password: String): LoginResult {
        return try {
            val url = buildApiUrl(dns, username, password, null)
                ?: return LoginResult(false, errorMessage = "DNS inválido.")
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()

            fastAuthClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return if (resp.code == 401 || resp.code == 403 || resp.code == 404) {
                        LoginResult(false, errorMessage = "Usuário ou senha incorretos.")
                    } else {
                        LoginResult(false, errorMessage = "Servidor indisponível.")
                    }
                }
                val body = resp.body?.string().orEmpty()
                val parsed = gson.fromJson(body, XtreamAuthResponse::class.java)
                val userInfo = parsed?.userInfo
                if (userInfo != null && userInfo.auth == 1) {
                    val status = userInfo.status.orEmpty()
                    if (status.equals("Active", ignoreCase = true) || status.isBlank()) {
                        LoginResult(true, dns, parsed)
                    } else {
                        LoginResult(false, errorMessage = "Conta com status: $status.")
                    }
                } else {
                    LoginResult(false, errorMessage = "Usuário ou senha incorretos.")
                }
            }
        } catch (_: Exception) {
            LoginResult(false, errorMessage = "Tempo esgotado no servidor.")
        }
    }

    /**
     * Busca o Guia de Programação (EPG) ao vivo do canal via Xtream API (`get_short_epg`),
     * decodificando Base64 UTF-8 automaticamente e mantendo cache em memória.
     */
    suspend fun getShortEpg(
        dns: String,
        user: String,
        pass: String,
        streamId: Int
    ): List<DecodedEpgProgram> = withContext(Dispatchers.IO) {
        epgCache[streamId]?.let { return@withContext it }
        try {
            val url = buildApiUrl(
                dns, user, pass, "get_short_epg",
                mapOf("stream_id" to streamId.toString(), "limit" to "6")
            ) ?: return@withContext emptyList()

            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
            fastAuthClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string().orEmpty()
                val parsed = gson.fromJson(body, ShortEpgResponse::class.java)
                val sdf = SimpleDateFormat("HH:mm", Locale("pt", "BR"))

                val decoded = parsed?.epgListings.orEmpty().mapNotNull { item ->
                    val title = decodeBase64Safe(item.title)
                    if (title.isBlank()) return@mapNotNull null
                    val desc = decodeBase64Safe(item.description)
                    val startStr = formatEpgTime(item.startTimestamp, item.start, sdf)
                    val endStr = formatEpgTime(item.stopTimestamp, item.end, sdf)
                    val range = if (startStr.isNotBlank() && endStr.isNotBlank()) "$startStr - $endStr" else startStr
                    DecodedEpgProgram(title, desc, range)
                }
                if (decoded.isNotEmpty()) epgCache[streamId] = decoded
                decoded
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun decodeBase64Safe(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return try {
            val bytes = Base64.decode(raw.trim(), Base64.DEFAULT)
            String(bytes, Charsets.UTF_8).trim()
        } catch (_: Exception) {
            raw.trim()
        }
    }

    private fun formatEpgTime(unixStr: String?, fallbackDateTime: String?, sdf: SimpleDateFormat): String {
        val ts = unixStr?.toLongOrNull()
        if (ts != null && ts > 0L) {
            return sdf.format(Date(ts * 1000L))
        }
        if (!fallbackDateTime.isNullOrBlank() && fallbackDateTime.length >= 16) {
            return fallbackDateTime.substring(11, 16)
        }
        return ""
    }

    suspend fun getLiveCategories(dns: String, user: String, pass: String): List<CategoryItem> {
        CatalogCache.liveCategories?.let { return it }
        val res = fetchList<CategoryItem>(dns, user, pass, "get_live_categories")
        if (res.isNotEmpty()) CatalogCache.liveCategories = res
        return res
    }

    suspend fun getLiveStreams(
        dns: String,
        user: String,
        pass: String,
        categoryId: String? = null
    ): List<LiveStreamItem> {
        val key = categoryId ?: "__ALL__"
        CatalogCache.liveByCategory[key]?.let { return it }
        val res = fetchList<LiveStreamItem>(
            dns, user, pass, "get_live_streams",
            extra = if (!categoryId.isNullOrBlank()) mapOf("category_id" to categoryId) else emptyMap()
        )
        if (res.isNotEmpty()) CatalogCache.liveByCategory[key] = res
        return res
    }

    suspend fun getVodCategories(dns: String, user: String, pass: String): List<CategoryItem> {
        CatalogCache.vodCategories?.let { return it }
        val res = fetchList<CategoryItem>(dns, user, pass, "get_vod_categories")
        if (res.isNotEmpty()) CatalogCache.vodCategories = res
        return res
    }

    suspend fun getVodStreams(
        dns: String,
        user: String,
        pass: String,
        categoryId: String? = null
    ): List<VodStreamItem> {
        val key = categoryId ?: "__ALL__"
        CatalogCache.vodByCategory[key]?.let { return it }
        val res = fetchList<VodStreamItem>(
            dns, user, pass, "get_vod_streams",
            extra = if (!categoryId.isNullOrBlank()) mapOf("category_id" to categoryId) else emptyMap()
        )
        if (res.isNotEmpty()) CatalogCache.vodByCategory[key] = res
        return res
    }

    suspend fun getSeriesCategories(dns: String, user: String, pass: String): List<CategoryItem> {
        CatalogCache.seriesCategories?.let { return it }
        val res = fetchList<CategoryItem>(dns, user, pass, "get_series_categories")
        if (res.isNotEmpty()) CatalogCache.seriesCategories = res
        return res
    }

    suspend fun getSeries(
        dns: String,
        user: String,
        pass: String,
        categoryId: String? = null
    ): List<SeriesItem> {
        val key = categoryId ?: "__ALL__"
        CatalogCache.seriesByCategory[key]?.let { return it }
        val res = fetchList<SeriesItem>(
            dns, user, pass, "get_series",
            extra = if (!categoryId.isNullOrBlank()) mapOf("category_id" to categoryId) else emptyMap()
        )
        if (res.isNotEmpty()) CatalogCache.seriesByCategory[key] = res
        return res
    }

    suspend fun getSeriesInfo(
        dns: String,
        user: String,
        pass: String,
        seriesId: Int
    ): SeriesInfoResponse? = withContext(Dispatchers.IO) {
        try {
            val url = buildApiUrl(
                dns, user, pass, "get_series_info",
                mapOf("series_id" to seriesId.toString())
            ) ?: return@withContext null
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
            catalogClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string().orEmpty()
                gson.fromJson(body, SeriesInfoResponse::class.java)
            }
        } catch (_: Exception) {
            null
        }
    }

    @Volatile
    var liveStreamFormat: String = "m3u8"

    fun buildLiveStreamUrl(dns: String, user: String, pass: String, streamId: Int): String {
        val base = DnsConfig.normalizeDns(dns)
        val ext = if (liveStreamFormat == "ts") "ts" else "m3u8"
        return "$base/live/$user/$pass/$streamId.$ext"
    }

    fun buildVodStreamUrl(
        dns: String,
        user: String,
        pass: String,
        streamId: Int,
        extension: String?
    ): String {
        val base = DnsConfig.normalizeDns(dns)
        val ext = if (extension.isNullOrBlank()) "mp4" else extension
        return "$base/movie/$user/$pass/$streamId.$ext"
    }

    fun buildSeriesEpisodeUrl(
        dns: String,
        user: String,
        pass: String,
        episodeId: String,
        extension: String?
    ): String {
        val base = DnsConfig.normalizeDns(dns)
        val ext = if (extension.isNullOrBlank()) "mp4" else extension
        return "$base/series/$user/$pass/$episodeId.$ext"
    }

    private suspend inline fun <reified T> fetchList(
        dns: String,
        user: String,
        pass: String,
        action: String,
        extra: Map<String, String> = emptyMap()
    ): List<T> = withContext(Dispatchers.IO) {
        try {
            val url = buildApiUrl(dns, user, pass, action, extra) ?: return@withContext emptyList()
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
            catalogClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string().orEmpty()
                if (body.isBlank() || body == "null") return@withContext emptyList()
                val type = TypeToken.getParameterized(List::class.java, T::class.java).type
                gson.fromJson<List<T>>(body, type) ?: emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun buildApiUrl(
        dns: String,
        user: String,
        pass: String,
        action: String?,
        extra: Map<String, String> = emptyMap()
    ): String? {
        val base = DnsConfig.normalizeDns(dns)
        val builder = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder() ?: return null
        builder.addQueryParameter("username", user)
        builder.addQueryParameter("password", pass)
        if (!action.isNullOrBlank()) builder.addQueryParameter("action", action)
        extra.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build().toString()
    }
}
