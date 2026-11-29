package com.notahtv.online.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class NativeSportMatch(
    val leagueKey: String,
    val leagueName: String,
    val homeTeam: String,
    val awayTeam: String,
    val homeScore: String,
    val awayScore: String,
    val statusText: String,
    val isLive: Boolean,
    val isFinished: Boolean,
    val kickoffTimeBr: String,
    val broadcastChannels: String
)

object SportsApi {

    private val client = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    private val leagues = listOf(
        Triple("BRASILEIRAO", "Brasileirão Série A", "https://site.api.espn.com/apis/site/v2/sports/soccer/bra.1/scoreboard"),
        Triple("BRASILEIRAO", "Brasileirão Série B", "https://site.api.espn.com/apis/site/v2/sports/soccer/bra.2/scoreboard"),
        Triple("COPA_BR", "Copa do Brasil", "https://site.api.espn.com/apis/site/v2/sports/soccer/bra.copa_do_brasil/scoreboard"),
        Triple("LIBERTADORES", "Libertadores", "https://site.api.espn.com/apis/site/v2/sports/soccer/conmebol.libertadores/scoreboard"),
        Triple("CHAMPIONS", "Champions League", "https://site.api.espn.com/apis/site/v2/sports/soccer/uefa.champions/scoreboard"),
        Triple("EUROPA", "Premier League", "https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard"),
        Triple("EUROPA", "La Liga", "https://site.api.espn.com/apis/site/v2/sports/soccer/esp.1/scoreboard"),
        Triple("EUROPA", "Serie A Itália", "https://site.api.espn.com/apis/site/v2/sports/soccer/ita.1/scoreboard"),
        Triple("NBA", "NBA Basquete", "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/scoreboard")
    )

    suspend fun fetchAllTodayMatches(): List<NativeSportMatch> = withContext(Dispatchers.IO) {
        val all = coroutineScope {
            leagues.map { (key, label, url) ->
                async(Dispatchers.IO) { fetchLeague(key, label, url) }
            }.awaitAll().flatten()
        }
        // Ordena: Ao Vivo primeiro, depois Agendados, depois Encerrados
        all.sortedWith(compareBy<NativeSportMatch> {
            when {
                it.isLive -> 0
                !it.isFinished -> 1
                else -> 2
            }
        }.thenBy { it.kickoffTimeBr })
    }

    private fun defaultChannelForLeague(leagueKey: String, leagueName: String): String {
        return when (leagueKey) {
            "BRASILEIRAO" -> if (leagueName.contains("B")) "SporTV / Premiere / Band" else "Premiere / SporTV / Globo"
            "COPA_BR" -> "SporTV / Premiere / Prime Video / Globo"
            "LIBERTADORES" -> "ESPN / Disney+ PPV / Paramount+ / Globo"
            "CHAMPIONS" -> "TNT / Space / Max"
            "EUROPA" -> "ESPN / Disney+ PPV"
            "NBA" -> "ESPN / Prime Video / NBA League Pass"
            else -> "Canais de Esportes"
        }
    }

    private fun fetchLeague(leagueKey: String, leagueName: String, url: String): List<NativeSportMatch> {
        return try {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                val root = gson.fromJson(body, JsonObject::class.java) ?: return emptyList()
                val events = root.getAsJsonArray("events") ?: return emptyList()

                val isoUtc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val brTime = SimpleDateFormat("HH:mm", Locale("pt", "BR")).apply {
                    timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
                }

                val out = ArrayList<NativeSportMatch>()
                for (el in events) {
                    val ev = el.asJsonObject
                    val comps = ev.getAsJsonArray("competitions") ?: continue
                    if (comps.size() == 0) continue
                    val comp = comps[0].asJsonObject
                    val competitors = comp.getAsJsonArray("competitors") ?: continue
                    if (competitors.size() < 2) continue

                    var home = ""
                    var away = ""
                    var homeScore = ""
                    var awayScore = ""

                    for (cEl in competitors) {
                        val c = cEl.asJsonObject
                        val side = c.get("homeAway")?.asString ?: ""
                        val teamName = c.getAsJsonObject("team")?.get("shortDisplayName")?.asString
                            ?: c.getAsJsonObject("team")?.get("displayName")?.asString.orEmpty()
                        val score = c.get("score")?.asString.orEmpty()
                        if (side == "home") {
                            home = teamName
                            homeScore = score
                        } else {
                            away = teamName
                            awayScore = score
                        }
                    }

                    // Extrai canais reais de transmissão informados pela API (broadcasts / geoBroadcasts)
                    val channelNames = LinkedHashSet<String>()
                    comp.getAsJsonArray("broadcasts")?.forEach { bEl ->
                        bEl.asJsonObject.getAsJsonArray("names")?.forEach { n ->
                            val s = n.asString.trim()
                            if (s.isNotBlank()) channelNames.add(s)
                        }
                    }
                    comp.getAsJsonArray("geoBroadcasts")?.forEach { gEl ->
                        val mediaName = gEl.asJsonObject.getAsJsonObject("media")?.get("shortName")?.asString?.trim().orEmpty()
                        if (mediaName.isNotBlank()) channelNames.add(mediaName)
                    }
                    val broadcastText = if (channelNames.isNotEmpty()) {
                        channelNames.joinToString(" • ")
                    } else {
                        defaultChannelForLeague(leagueKey, leagueName)
                    }

                    val statusObj = comp.getAsJsonObject("status")
                    val typeObj = statusObj?.getAsJsonObject("type")
                    val state = typeObj?.get("state")?.asString.orEmpty()
                    val shortDetail = typeObj?.get("shortDetail")?.asString.orEmpty()

                    val dateRaw = ev.get("date")?.asString.orEmpty()
                    val kickoff = try {
                        val d: Date? = isoUtc.parse(dateRaw)
                        if (d != null) brTime.format(d) else ""
                    } catch (_: Exception) {
                        ""
                    }

                    val isLive = state == "in"
                    val isFinished = state == "post"

                    val statusPt = when {
                        isLive -> "● AO VIVO ($shortDetail)"
                        isFinished -> "ENCERRADO • Placar Final"
                        else -> if (kickoff.isNotBlank()) "Hoje às $kickoff" else shortDetail
                    }

                    out.add(
                        NativeSportMatch(
                            leagueKey = leagueKey,
                            leagueName = leagueName,
                            homeTeam = home,
                            awayTeam = away,
                            homeScore = if (state == "pre") "" else homeScore,
                            awayScore = if (state == "pre") "" else awayScore,
                            statusText = statusPt,
                            isLive = isLive,
                            isFinished = isFinished,
                            kickoffTimeBr = kickoff,
                            broadcastChannels = broadcastText
                        )
                    )
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
