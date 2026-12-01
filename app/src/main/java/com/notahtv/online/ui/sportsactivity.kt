package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.notahtv.online.R
import com.notahtv.online.data.NativeSportMatch
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.SportsApi
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.databinding.ActivitySportsBinding
import com.notahtv.online.databinding.ItemSportBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.util.Locale

class SportsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySportsBinding
    private lateinit var session: SessionManager
    private lateinit var adapter: SportsAdapter

    private var allMatches: List<NativeSportMatch> = emptyList()
    private var selectedKey: String = "ALL"

    // Cache em memória dos canais esportivos/abertos para buscas rápidas ao clicar nos jogos
    private var cachedSportsChannels: List<LiveStreamItem>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySportsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)

        val filterButtons = listOf(
            binding.btnLeagueAll to "ALL",
            binding.btnLeagueBr to "BRASILEIRAO",
            binding.btnLeagueCopaBr to "COPA_BR",
            binding.btnLeagueLib to "LIBERTADORES",
            binding.btnLeagueUcl to "CHAMPIONS",
            binding.btnLeagueEuropa to "EUROPA",
            binding.btnLeagueNba to "NBA"
        )

        FocusAnimator.attach(
            binding.btnBack, binding.btnOpenSportsChannels, binding.btnReload,
            binding.btnLeagueAll, binding.btnLeagueBr, binding.btnLeagueCopaBr,
            binding.btnLeagueLib, binding.btnLeagueUcl, binding.btnLeagueEuropa, binding.btnLeagueNba,
            scale = 1.05f
        )

        binding.btnBack.setOnClickListener { finish() }
        binding.btnReload.setOnClickListener { loadMatches() }
        binding.btnOpenSportsChannels.setOnClickListener { openSportsChannels() }

        filterButtons.forEach { (btn, key) ->
            btn.setOnClickListener {
                selectedKey = key
                filterButtons.forEach { (b, k) ->
                    b.setBackgroundResource(if (k == selectedKey) R.drawable.bg_focusable_button else R.drawable.bg_glass_pill)
                }
                renderMatches()
            }
        }

        adapter = SportsAdapter { match -> findAndShowChannelsForMatch(match) }
        binding.rvSports.layoutManager = LinearLayoutManager(this)
        binding.rvSports.adapter = adapter

        binding.btnLeagueAll.requestFocus()
        loadMatches()
    }

    private fun openSportsChannels() {
        startActivity(Intent(this, LiveTvActivity::class.java).apply {
            putExtra(LiveTvActivity.EXTRA_SPORTS_ONLY, true)
        })
    }

    private fun loadMatches() {
        binding.progressBar.visibility = View.VISIBLE
        binding.tvEmpty.visibility = View.GONE

        lifecycleScope.launch {
            allMatches = SportsApi.fetchAllTodayMatches()
            binding.progressBar.visibility = View.GONE
            renderMatches()
        }
    }

    private fun renderMatches() {
        val filtered = if (selectedKey == "ALL") {
            allMatches
        } else {
            allMatches.filter { it.leagueKey == selectedKey }
        }
        adapter.submitList(filtered)
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun findAndShowChannelsForMatch(match: NativeSportMatch) {
        if (session.isM3uMode()) {
            openSportsChannels()
            return
        }
        val dns = session.getDns()
        val user = session.getUsername()
        val pass = session.getPassword()
        if (dns.isNullOrBlank() || user.isNullOrBlank() || pass.isNullOrBlank()) {
            openSportsChannels()
            return
        }

        val loadingDialog = AlertDialog.Builder(this)
            .setTitle("${match.homeTeam} x ${match.awayTeam}")
            .setMessage("Procurando no guia EPG os canais que estão passando este jogo...")
            .setCancelable(true)
            .show()

        lifecycleScope.launch {
            val allChannels = loadSportsChannelsPool(dns, user, pass)
            if (allChannels.isEmpty()) {
                loadingDialog.dismiss()
                openSportsChannels()
                return@launch
            }

            val homeTokens = teamSearchTokens(match.homeTeam)
            val awayTokens = teamSearchTokens(match.awayTeam)
            val allTeamTokens = (homeTokens + awayTokens).distinct()

            // 1) Busca direta no nome do canal (ex: "PREMIERE 2 - ATHLETICO X SAO PAULO")
            val byName = allChannels.filter { ch ->
                val cn = normalize(ch.name)
                allTeamTokens.any { cn.contains(it) }
            }

            // 2) Busca no EPG ao vivo dos canais relevantes para o campeonato (em paralelo, limite 4s)
            val leagueKeywords = leagueChannelKeywords(match.leagueKey)
            val leagueCandidates = allChannels.filter { ch ->
                val cn = normalize(ch.name)
                leagueKeywords.any { cn.contains(it) }
            }.ifEmpty { allChannels }

            // Seleciona representantes únicos (evita consultar EPG 4x para FHD/HD/SD do mesmo canal)
            val representatives = leagueCandidates
                .distinctBy { baseStationKey(it.name) }
                .take(22)

            val epgMatchedBaseKeys = withTimeoutOrNull(4500L) {
                withContext(Dispatchers.IO) {
                    representatives.map { ch ->
                        async {
                            try {
                                val programs = XtreamApi.getShortEpg(dns, user, pass, ch.streamId)
                                val matchedProgram = programs.take(3).firstOrNull { p ->
                                    val text = normalize("${p.title} ${p.description}")
                                    val matchHome = homeTokens.any { text.contains(it) }
                                    val matchAway = awayTokens.any { text.contains(it) }
                                    matchHome || matchAway
                                }
                                if (matchedProgram != null) {
                                    baseStationKey(ch.name) to "${matchedProgram.timeRange} ${matchedProgram.title}".trim()
                                } else {
                                    null
                                }
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }.awaitAll().filterNotNull().toMap()
                }
            }.orEmpty()

            val byEpg = if (epgMatchedBaseKeys.isNotEmpty()) {
                leagueCandidates.filter { ch ->
                    epgMatchedBaseKeys.containsKey(baseStationKey(ch.name))
                }
            } else {
                emptyList()
            }

            loadingDialog.dismiss()

            val exactMatches = (byName + byEpg).distinctBy { it.streamId }
            if (exactMatches.isNotEmpty()) {
                showChannelPickerDialog(
                    title = "📺 ${match.homeTeam} x ${match.awayTeam}",
                    channels = exactMatches,
                    epgLabels = epgMatchedBaseKeys,
                    isExact = true
                )
            } else {
                // Plano B: mostra apenas os canais daquele campeonato (nunca joga na TNT passando filme)
                showChannelPickerDialog(
                    title = "Canais de ${match.leagueName}",
                    channels = leagueCandidates.take(25),
                    epgLabels = emptyMap(),
                    isExact = false
                )
            }
        }
    }

    private fun showChannelPickerDialog(
        title: String,
        channels: List<LiveStreamItem>,
        epgLabels: Map<String, String>,
        isExact: Boolean
    ) {
        if (isFinishing || isDestroyed) return

        val labels = channels.map { ch ->
            val epg = epgLabels[baseStationKey(ch.name)]
            if (!epg.isNullOrBlank()) {
                "▶ ${ch.name}\n    $epg"
            } else if (isExact) {
                "▶ ${ch.name}"
            } else {
                "📺 ${ch.name}"
            }
        } + "📂 Ver todos os canais de esportes"

        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == channels.size) {
                    openSportsChannels()
                } else {
                    playChannelList(channels, which)
                }
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun playChannelList(channels: List<LiveStreamItem>, position: Int) {
        val dns = session.getDns().orEmpty()
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        val ch = channels[position]

        val urls = ArrayList(channels.map { XtreamApi.buildLiveStreamUrl(dns, user, pass, it.streamId) })
        val titles = ArrayList(channels.map { it.name })

        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URL, urls[position])
            putExtra(PlayerActivity.EXTRA_TITLE, ch.name)
            putExtra(PlayerActivity.EXTRA_POSTER, ch.streamIcon.orEmpty())
            putExtra(PlayerActivity.EXTRA_IS_LIVE, true)
            putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_URLS, urls)
            putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_TITLES, titles)
            putExtra(PlayerActivity.EXTRA_PLAYLIST_INDEX, position)
        })
    }

    private suspend fun loadSportsChannelsPool(dns: String, user: String, pass: String): List<LiveStreamItem> {
        cachedSportsChannels?.let { if (it.isNotEmpty()) return it }

        return withContext(Dispatchers.IO) {
            try {
                val cats = XtreamApi.getLiveCategories(dns, user, pass)
                val targetKeywords = listOf(
                    "esport", "sport", "premiere", "espn", "futebol", "caze",
                    "paramount", "tnt", "dazn", "combate", "abert", "globo", "nba", "eventos", "jogos"
                )
                val matchedCats = cats.filter { cat ->
                    val cn = normalize(cat.categoryName)
                    targetKeywords.any { cn.contains(it) }
                }.take(10)

                val all = matchedCats.map { cat ->
                    async { XtreamApi.getLiveStreams(dns, user, pass, cat.categoryId) }
                }.awaitAll().flatten().distinctBy { it.streamId }

                cachedSportsChannels = all
                all
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private fun leagueChannelKeywords(leagueKey: String): List<String> = when (leagueKey) {
        "BRASILEIRAO", "COPA_BR" -> listOf("premiere", "sportv", "globo", "caze", "prime", "amazon", "record", "band", "futebol", "eventos")
        "LIBERTADORES" -> listOf("espn", "paramount", "globo", "sbt", "disney", "star", "futebol", "eventos")
        "CHAMPIONS" -> listOf("tnt", "space", "max", "sbt", "eventos")
        "EUROPA" -> listOf("espn", "disney", "star", "dazn", "sportv", "band", "eventos")
        "NBA" -> listOf("espn", "nba", "prime", "amazon", "band", "sportv")
        else -> listOf("premiere", "sportv", "espn", "tnt", "paramount", "caze", "globo", "eventos")
    }

    private fun teamSearchTokens(teamName: String): List<String> {
        val norm = normalize(teamName)
        val tokens = mutableListOf<String>()
        if (norm.length >= 4) tokens.add(norm)
        // Remove sufixos como "-pr", "-mg", "-rs", "fc", "ec" para casar mais fácil com o EPG
        val cleaned = norm
            .replace(Regex("-[a-z]{2}\\b"), "")
            .replace(Regex("\\b(fc|ec|sc|ac|cr|se|ca|clube|club|esporte|atletico|athletico)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.length >= 4) tokens.add(cleaned)
        if (norm.contains("athletico") || norm.contains("atletico")) {
            if (norm.contains("pr") || norm.contains("parana")) {
                tokens.add("athletico")
                tokens.add("atletico-pr")
                tokens.add("atletico pr")
            } else if (norm.contains("mg") || norm.contains("mineiro")) {
                tokens.add("atletico-mg")
                tokens.add("atletico mg")
                tokens.add("galo")
            }
        }
        return tokens.distinct()
    }

    private fun baseStationKey(channelName: String): String {
        return normalize(channelName)
            .replace(Regex("\\b(4k|uhd|fhd|hd|sd|h265|hevc|60fps|alt|backup|bkp)\\b"), "")
            .replace(Regex("[²³¹*+\\[\\]()|-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(Locale("pt", "BR")), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private class SportsAdapter(
        private val onClick: (NativeSportMatch) -> Unit
    ) : RecyclerView.Adapter<SportsAdapter.VH>() {

        private var items: List<NativeSportMatch> = emptyList()

        fun submitList(list: List<NativeSportMatch>) {
            items = list
            notifyDataSetChanged()
        }

        inner class VH(val binding: ItemSportBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemSportBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val m = items[position]
            holder.binding.tvMatchTitle.text = "${m.homeTeam}  x  ${m.awayTeam}"
            holder.binding.tvMatchLeague.text = "${m.leagueName}  •  ${m.statusText}"
            holder.binding.tvMatchScore.text = if (m.homeScore.isNotBlank() && m.awayScore.isNotBlank()) {
                "${m.homeScore} - ${m.awayScore}"
            } else {
                m.kickoffTimeBr.ifBlank { "HOJE" }
            }
            holder.binding.root.setOnClickListener { onClick(m) }
        }

        override fun getItemCount(): Int = items.size
    }
}