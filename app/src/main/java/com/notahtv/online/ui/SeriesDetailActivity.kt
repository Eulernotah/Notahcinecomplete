package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.databinding.ActivitySeriesDetailBinding
import com.notahtv.online.ui.adapter.EpisodeAdapter
import kotlinx.coroutines.launch

class SeriesDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySeriesDetailBinding
    private lateinit var session: SessionManager
    private lateinit var episodeAdapter: EpisodeAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySeriesDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        binding.btnBack.setOnClickListener { finish() }

        val seriesId = intent.getIntExtra(EXTRA_SERIES_ID, 0)
        val title = intent.getStringExtra(EXTRA_SERIES_TITLE).orEmpty()
        val cover = intent.getStringExtra(EXTRA_SERIES_COVER)
        val plot = intent.getStringExtra(EXTRA_SERIES_PLOT).orEmpty()

        binding.tvSeriesTitle.text = title
        binding.tvPlot.text = plot.ifBlank { "Selecione um episódio para reproduzir." }

        Glide.with(this)
            .load(cover)
            .placeholder(R.drawable.logo_notah)
            .error(R.drawable.logo_notah)
            .centerCrop()
            .into(binding.ivCover)

        episodeAdapter = EpisodeAdapter { ep ->
            val dns = session.getDns().orEmpty()
            val user = session.getUsername().orEmpty()
            val pass = session.getPassword().orEmpty()
            val url = XtreamApi.buildSeriesEpisodeUrl(dns, user, pass, ep.id, ep.containerExtension)

            val intent = Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, url)
                putExtra(PlayerActivity.EXTRA_TITLE, "$title - T${ep.season}E${ep.episodeNum}")
                putExtra(PlayerActivity.EXTRA_POSTER, cover.orEmpty())
                putExtra(PlayerActivity.EXTRA_IS_LIVE, false)
            }
            startActivity(intent)
        }

        binding.rvEpisodes.layoutManager = LinearLayoutManager(this)
        binding.rvEpisodes.adapter = episodeAdapter

        loadEpisodes(seriesId)
    }

    private fun loadEpisodes(seriesId: Int) {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val info = XtreamApi.getSeriesInfo(dns, user, pass, seriesId)
            binding.progressBar.visibility = View.GONE

            val plotText = info?.info?.plot
            if (!plotText.isNullOrBlank()) {
                binding.tvPlot.text = plotText
            }

            val flatEpisodes = info?.episodes
                ?.toSortedMap(compareBy { it.toIntOrNull() ?: 999 })
                ?.values
                ?.flatten()
                ?: emptyList()

            episodeAdapter.submitList(flatEpisodes)
        }
    }

    companion object {
        const val EXTRA_SERIES_ID = "series_id"
        const val EXTRA_SERIES_TITLE = "series_title"
        const val EXTRA_SERIES_COVER = "series_cover"
        const val EXTRA_SERIES_PLOT = "series_plot"
    }
}
