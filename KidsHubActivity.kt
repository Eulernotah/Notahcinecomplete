package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.notahtv.online.R
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.databinding.ActivityKidsHubBinding
import com.notahtv.online.ui.adapter.ChannelAdapter
import com.notahtv.online.ui.adapter.PosterAdapter
import com.notahtv.online.ui.adapter.PosterCardItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/**
 * Área Kids Estrita: somente conteúdo infantil (Canais infantis, 24h de desenhos,
 * Filmes infantis/animações e Séries/Desenhos) — exclui PPV/Futebol/Esportes e Animes.
 */
class KidsHubActivity : AppCompatActivity() {

    private lateinit var binding: ActivityKidsHubBinding
    private lateinit var session: SessionManager
    private lateinit var channelAdapter: ChannelAdapter
    private lateinit var posterAdapter: PosterAdapter

    private var currentTab: String = "LIVE"
    private var kidsChannels: List<LiveStreamItem> = emptyList()
    private var kidsMovies: List<PosterCardItem> = emptyList()
    private var kidsSeries: List<PosterCardItem> = emptyList()

    private val kidsCategoryKeywords = listOf(
        "kids", "infantil", "desenho", "desenhos", "animacao", "animação",
        "pixar", "dreamworks", "cartoon", "nick", "gloob",
        "discovery kids", "criança", "crianca", "familia", "família", "disney junior", "disney channel"
    )

    private val kids24hTitleKeywords = listOf(
        "kids", "infantil", "desenho", "cartoon", "disney junior", "disney channel", "nick", "gloob",
        "peppa", "galinha", "patrulha", "chaves", "bob esponja", "monica", "mônica",
        "scooby", "tom e jerry", "looney", "pica pau", "pica-pau", "ben 10",
        "frozen", "minions", "mundo bita", "bita", "pocoyo", "masha", "bluey",
        "paw patrol", "miraculous", "gumball", "hora de aventura", "jovens titãs", "jovens titas",
        "turma da", "dora", "barbie", "hot wheels", "bob o construtor", "hello kitty", "smurfs"
    )

    // Bloqueia terminantemente PPV de futebol, esportes, animes e conteúdo adulto na Área Kids
    private val excludeKeywords = listOf(
        "ppv", "futebol", "esport", "sport", "ufc", "combate", "premiere", "espn",
        "anime", "animes", "tokusatsu", "dorama", "adulto", "xxx", "+18", "18+", "terror", "horror", "luta"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityKidsHubBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnKidsLive.setOnClickListener { switchTab("LIVE") }
        binding.btnKidsMovies.setOnClickListener { switchTab("MOVIES") }
        binding.btnKidsSeries.setOnClickListener { switchTab("SERIES") }

        FocusAnimator.attach(
            binding.btnBack, binding.btnKidsLive, binding.btnKidsMovies, binding.btnKidsSeries,
            scale = 1.05f
        )

        channelAdapter = ChannelAdapter { channel, position ->
            val dns = session.getDns().orEmpty()
            val user = session.getUsername().orEmpty()
            val pass = session.getPassword().orEmpty()
            val visible = channelAdapter.currentItems()

            val urls = ArrayList(visible.map { XtreamApi.buildLiveStreamUrl(dns, user, pass, it.streamId) })
            val titles = ArrayList(visible.map { it.name })

            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, urls[position])
                putExtra(PlayerActivity.EXTRA_TITLE, channel.name)
                putExtra(PlayerActivity.EXTRA_POSTER, channel.streamIcon.orEmpty())
                putExtra(PlayerActivity.EXTRA_IS_LIVE, true)
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_URLS, urls)
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_TITLES, titles)
                putExtra(PlayerActivity.EXTRA_PLAYLIST_INDEX, position)
            })
        }

        posterAdapter = PosterAdapter { item ->
            val dns = session.getDns().orEmpty()
            val user = session.getUsername().orEmpty()
            val pass = session.getPassword().orEmpty()

            if (currentTab == "MOVIES") {
                val url = XtreamApi.buildVodStreamUrl(dns, user, pass, item.id, item.extension)
                startActivity(Intent(this, PlayerActivity::class.java).apply {
                    putExtra(PlayerActivity.EXTRA_URL, url)
                    putExtra(PlayerActivity.EXTRA_TITLE, item.title)
                    putExtra(PlayerActivity.EXTRA_POSTER, item.imageUrl.orEmpty())
                    putExtra(PlayerActivity.EXTRA_IS_LIVE, false)
                })
            } else {
                startActivity(Intent(this, SeriesDetailActivity::class.java).apply {
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, item.id)
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_TITLE, item.title)
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_COVER, item.imageUrl)
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_PLOT, item.plot)
                })
            }
        }

        binding.rvKidsChannels.layoutManager = LinearLayoutManager(this)
        binding.rvKidsChannels.adapter = channelAdapter

        binding.rvKidsGrid.layoutManager = GridLayoutManager(this, 5)
        binding.rvKidsGrid.adapter = posterAdapter

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderTab() }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadAllKidsContent()
    }

    private fun isExcluded(text: String?): Boolean {
        val low = text.orEmpty().lowercase()
        return excludeKeywords.any { low.contains(it) }
    }

    private fun isKidsCategory(name: String?): Boolean {
        val low = name.orEmpty().lowercase()
        if (isExcluded(low)) return false
        return kidsCategoryKeywords.any { low.contains(it) }
    }

    private fun is24hCategory(name: String?): Boolean {
        val low = name.orEmpty().lowercase()
        return (low.contains("24h") || low.contains("24 horas")) && !isExcluded(low)
    }

    private fun isKidsTitle(name: String?): Boolean {
        val low = name.orEmpty().lowercase()
        if (isExcluded(low)) return false
        return kids24hTitleKeywords.any { low.contains(it) }
    }

    private fun loadAllKidsContent() {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        binding.tvEmpty.visibility = View.GONE

        lifecycleScope.launch {
            val liveCatsDef = async { XtreamApi.getLiveCategories(dns, user, pass) }
            val vodCatsDef = async { XtreamApi.getVodCategories(dns, user, pass) }
            val seriesCatsDef = async { XtreamApi.getSeriesCategories(dns, user, pass) }

            val liveCats = liveCatsDef.await()
            val vodCats = vodCatsDef.await()
            val seriesCats = seriesCatsDef.await()

            val kidsLiveCats = liveCats.filter { isKidsCategory(it.categoryName) }
            val c24hCats = liveCats.filter { is24hCategory(it.categoryName) && !isKidsCategory(it.categoryName) }

            val directKidsLiveDef = kidsLiveCats.map { cat ->
                async {
                    XtreamApi.getLiveStreams(dns, user, pass, cat.categoryId)
                        .filter { !isExcluded(it.name) }
                }
            }
            val c24hKidsLiveDef = c24hCats.map { cat ->
                async {
                    XtreamApi.getLiveStreams(dns, user, pass, cat.categoryId)
                        .filter { isKidsTitle(it.name) }
                }
            }

            val kidsVodCats = vodCats.filter { isKidsCategory(it.categoryName) }
            val kidsMoviesDef = kidsVodCats.map { cat ->
                async {
                    XtreamApi.getVodStreams(dns, user, pass, cat.categoryId)
                        .filter { !isExcluded(it.name) }
                }
            }

            val kidsSeriesCats = seriesCats.filter { isKidsCategory(it.categoryName) }
            val kidsSeriesDef = kidsSeriesCats.map { cat ->
                async {
                    XtreamApi.getSeries(dns, user, pass, cat.categoryId)
                        .filter { !isExcluded(it.name) }
                }
            }

            kidsChannels = (directKidsLiveDef.awaitAll().flatten() + c24hKidsLiveDef.awaitAll().flatten())
                .distinctBy { it.streamId }

            kidsMovies = kidsMoviesDef.awaitAll().flatten()
                .distinctBy { it.streamId }
                .sortedByDescending { it.streamId }
                .map { PosterCardItem(it.streamId, it.name, it.streamIcon, it.containerExtension) }

            kidsSeries = kidsSeriesDef.awaitAll().flatten()
                .distinctBy { it.seriesId }
                .sortedByDescending { it.seriesId }
                .map { PosterCardItem(it.seriesId, it.name, it.cover, plot = it.plot) }

            binding.progressBar.visibility = View.GONE
            binding.btnKidsLive.text = "CANAIS & 24H (${kidsChannels.size})"
            binding.btnKidsMovies.text = "FILMES (${kidsMovies.size})"
            binding.btnKidsSeries.text = "DESENHOS (${kidsSeries.size})"

            switchTab("LIVE")
        }
    }

    private fun switchTab(tab: String) {
        currentTab = tab
        binding.btnKidsLive.setBackgroundResource(
            if (tab == "LIVE") R.drawable.bg_focusable_button else R.drawable.bg_glass_pill
        )
        binding.btnKidsMovies.setBackgroundResource(
            if (tab == "MOVIES") R.drawable.bg_focusable_button else R.drawable.bg_glass_pill
        )
        binding.btnKidsSeries.setBackgroundResource(
            if (tab == "SERIES") R.drawable.bg_focusable_button else R.drawable.bg_glass_pill
        )
        renderTab()
    }

    private fun renderTab() {
        val query = binding.etSearch.text.toString().trim().lowercase()

        if (currentTab == "LIVE") {
            binding.rvKidsChannels.visibility = View.VISIBLE
            binding.rvKidsGrid.visibility = View.GONE
            val filtered = if (query.isBlank()) kidsChannels else kidsChannels.filter { it.name.lowercase().contains(query) }
            channelAdapter.submitList(filtered)
            binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        } else {
            binding.rvKidsChannels.visibility = View.GONE
            binding.rvKidsGrid.visibility = View.VISIBLE
            val source = if (currentTab == "MOVIES") kidsMovies else kidsSeries
            val filtered = if (query.isBlank()) source else source.filter { it.title.lowercase().contains(query) }
            posterAdapter.submitList(filtered)
            binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        }
    }
}
