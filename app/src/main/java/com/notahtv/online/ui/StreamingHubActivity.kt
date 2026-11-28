package com.notahtv.online.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.notahtv.online.R
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.databinding.ActivityStreamingHubBinding
import com.notahtv.online.ui.adapter.PosterAdapter
import com.notahtv.online.ui.adapter.PosterCardItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/**
 * Abre TANTO os Filmes Recentes QUANTO as Séries do servidor IPTV filtrados pela plataforma
 * (Netflix, Prime Video, Disney+, Max/HBO, Globoplay, Apple TV+).
 */
class StreamingHubActivity : AppCompatActivity() {

    private lateinit var binding: ActivityStreamingHubBinding
    private lateinit var session: SessionManager
    private lateinit var posterAdapter: PosterAdapter

    private var platformName: String = "STREAMING"
    private var keywords: List<String> = emptyList()
    private var currentTab: String = "ALL"

    private var movieItems: List<PosterCardItem> = emptyList()
    private var seriesItems: List<PosterCardItem> = emptyList()
    private var seriesIdSet: Set<Int> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStreamingHubBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        platformName = intent.getStringExtra(EXTRA_PLATFORM_NAME) ?: "STREAMING"
        val accentHex = intent.getStringExtra(EXTRA_ACCENT_COLOR) ?: "#FF6B1A"
        keywords = intent.getStringArrayListExtra(EXTRA_KEYWORDS) ?: listOf(platformName.lowercase())

        binding.tvPlatformTitle.text = platformName
        try {
            binding.tvPlatformTitle.setTextColor(Color.parseColor(accentHex))
        } catch (_: Exception) {}

        binding.btnBack.setOnClickListener { finish() }
        binding.btnTabAll.setOnClickListener { switchTab("ALL") }
        binding.btnTabMovies.setOnClickListener { switchTab("MOVIES") }
        binding.btnTabSeries.setOnClickListener { switchTab("SERIES") }

        FocusAnimator.attach(binding.btnBack, binding.btnTabAll, binding.btnTabMovies, binding.btnTabSeries, scale = 1.05f)

        posterAdapter = PosterAdapter { item ->
            val dns = session.getDns().orEmpty()
            val user = session.getUsername().orEmpty()
            val pass = session.getPassword().orEmpty()

            val isSeries = when (currentTab) {
                "SERIES" -> true
                "MOVIES" -> false
                else -> item.extension == "__SERIES__" || seriesIdSet.contains(item.id)
            }

            if (!isSeries) {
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

        binding.rvPlatformGrid.layoutManager = GridLayoutManager(this, 5)
        binding.rvPlatformGrid.adapter = posterAdapter

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderCurrentTab() }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadPlatformCatalog()
    }

    private fun matchesPlatform(text: String?): Boolean {
        val low = text.orEmpty().lowercase()
        return keywords.any { kw -> low.contains(kw) }
    }

    private fun loadPlatformCatalog() {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        binding.tvEmpty.visibility = View.GONE

        lifecycleScope.launch {
            val vodCatsDef = async { XtreamApi.getVodCategories(dns, user, pass) }
            val seriesCatsDef = async { XtreamApi.getSeriesCategories(dns, user, pass) }

            val allVodCats = vodCatsDef.await()
            val allSeriesCats = seriesCatsDef.await()

            val matchingVodCats = allVodCats.filter { matchesPlatform(it.categoryName) }
            val matchingSeriesCats = allSeriesCats.filter { matchesPlatform(it.categoryName) }

            // Também inclui categorias de Lançamentos/Recentes caso o servidor não tenha pasta exclusiva de filmes para aquela plataforma
            val recentVodCats = if (matchingVodCats.isEmpty()) {
                allVodCats.filter {
                    val n = it.categoryName.lowercase()
                    n.contains("lanç") || n.contains("lanc") || n.contains("novidad") || n.contains("2026") || n.contains("2025")
                }.take(2)
            } else {
                emptyList()
            }

            val vodLists = (matchingVodCats + recentVodCats).distinctBy { it.categoryId }.map { cat ->
                async { XtreamApi.getVodStreams(dns, user, pass, cat.categoryId) }
            }.awaitAll().flatten()

            val seriesLists = matchingSeriesCats.map { cat ->
                async { XtreamApi.getSeries(dns, user, pass, cat.categoryId) }
            }.awaitAll().flatten()

            movieItems = vodLists
                .distinctBy { it.streamId }
                .sortedByDescending { it.streamId }
                .map { PosterCardItem(it.streamId, it.name, it.streamIcon, it.containerExtension) }

            seriesItems = seriesLists
                .distinctBy { it.seriesId }
                .sortedByDescending { it.seriesId }
                .map { PosterCardItem(it.seriesId, it.name, it.cover, extension = "__SERIES__", plot = it.plot) }

            seriesIdSet = seriesItems.map { it.id }.toSet()

            binding.progressBar.visibility = View.GONE
            binding.btnTabAll.text = "TUDO (${movieItems.size + seriesItems.size})"
            binding.btnTabMovies.text = "FILMES (${movieItems.size})"
            binding.btnTabSeries.text = "SÉRIES (${seriesItems.size})"

            switchTab("ALL")
        }
    }

    private fun switchTab(tab: String) {
        currentTab = tab
        binding.btnTabAll.setBackgroundResource(
            if (tab == "ALL") R.drawable.bg_focusable_button else R.drawable.bg_focusable_card
        )
        binding.btnTabMovies.setBackgroundResource(
            if (tab == "MOVIES") R.drawable.bg_focusable_button else R.drawable.bg_focusable_card
        )
        binding.btnTabSeries.setBackgroundResource(
            if (tab == "SERIES") R.drawable.bg_focusable_button else R.drawable.bg_focusable_card
        )
        renderCurrentTab()
    }

    private fun renderCurrentTab() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        val source = when (currentTab) {
            "MOVIES" -> movieItems
            "SERIES" -> seriesItems
            else -> {
                val combined = ArrayList<PosterCardItem>()
                val max = maxOf(movieItems.size, seriesItems.size)
                for (i in 0 until max) {
                    if (i < movieItems.size) combined.add(movieItems[i])
                    if (i < seriesItems.size) combined.add(seriesItems[i])
                }
                combined
            }
        }
        val filtered = if (query.isBlank()) source else source.filter { it.title.lowercase().contains(query) }
        posterAdapter.submitList(filtered)
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    companion object {
        const val EXTRA_PLATFORM_NAME = "platform_name"
        const val EXTRA_ACCENT_COLOR = "accent_color"
        const val EXTRA_KEYWORDS = "platform_keywords"
    }
}
