package com.notahtv.online.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.SavedSeriesItem
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.UserLibraryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.databinding.ActivitySeriesDetailBinding
import com.notahtv.online.ui.adapter.EpisodeAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private data class SeriesExtraMeta(
    val plot: String = "",
    val rating: String = "",
    val genre: String = "",
    val year: String = ""
)

class SeriesDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySeriesDetailBinding
    private lateinit var session: SessionManager
    private lateinit var episodeAdapter: EpisodeAdapter

    private var seriesId: Int = 0
    private var seriesTitle: String = ""
    private var seriesCover: String = ""
    private var seriesPlot: String = ""
    private var favButton: TextView? = null
    private var infoMetaView: TextView? = null
    private var infoPlotView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySeriesDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        binding.btnBack.setOnClickListener { finish() }

        seriesId = intent.getIntExtra(EXTRA_SERIES_ID, 0)
        seriesTitle = intent.getStringExtra(EXTRA_SERIES_TITLE).orEmpty()
        seriesCover = intent.getStringExtra(EXTRA_SERIES_COVER).orEmpty()
        seriesPlot = intent.getStringExtra(EXTRA_SERIES_PLOT).orEmpty()

        binding.tvSeriesTitle.text = seriesTitle
        binding.tvPlot.text = seriesPlot.ifBlank { "Selecione um episódio para reproduzir." }

        UserLibraryManager.addRecentSeries(
            this,
            SavedSeriesItem(seriesId, seriesTitle, seriesCover, seriesPlot)
        )

        Glide.with(this)
            .load(seriesCover)
            .placeholder(R.drawable.logo_notah)
            .error(R.drawable.logo_notah)
            .centerCrop()
            .into(binding.ivCover)

        attachFavoriteButtonInHeader()
        attachSynopsisCardAboveEpisodes()

        episodeAdapter = EpisodeAdapter { ep ->
            UserLibraryManager.addRecentSeries(
                this,
                SavedSeriesItem(seriesId, seriesTitle, seriesCover, seriesPlot)
            )
            val dns = session.getDns().orEmpty()
            val user = session.getUsername().orEmpty()
            val pass = session.getPassword().orEmpty()
            val url = XtreamApi.buildSeriesEpisodeUrl(dns, user, pass, ep.id, ep.containerExtension)

            val intent = Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, url)
                putExtra(PlayerActivity.EXTRA_TITLE, "$seriesTitle - T${ep.season}E${ep.episodeNum}")
                putExtra(PlayerActivity.EXTRA_POSTER, seriesCover)
                putExtra(PlayerActivity.EXTRA_IS_LIVE, false)
            }
            startActivity(intent)
        }

        binding.rvEpisodes.layoutManager = LinearLayoutManager(this)
        binding.rvEpisodes.adapter = episodeAdapter

        loadEpisodes(seriesId)
    }

    /**
     * Adiciona o botão Favoritar na própria barra superior (sempre visível no celular e na TV).
     */
    private fun attachFavoriteButtonInHeader() {
        val headerBar = binding.tvSeriesTitle.parent as? LinearLayout ?: return
        val btn = TextView(this).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            isFocusable = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(12)
            }
            setOnClickListener {
                val added = UserLibraryManager.toggleFavoriteSeries(
                    this@SeriesDetailActivity,
                    SavedSeriesItem(seriesId, seriesTitle, seriesCover, seriesPlot)
                )
                updateFavoriteButtonStyle(added)
                Toast.makeText(
                    this@SeriesDetailActivity,
                    if (added) "Série adicionada aos Favoritos!" else "Série removida dos Favoritos.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        favButton = btn
        updateFavoriteButtonStyle(UserLibraryManager.isSeriesFavorite(this, seriesId))
        headerBar.addView(btn)
    }

    /**
     * Exibe um card compacto com Nota IMDb, gênero e sinopse logo acima dos episódios.
     */
    private fun attachSynopsisCardAboveEpisodes() {
        val rightContainer = binding.rvEpisodes.parent as? LinearLayout ?: return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#182135"))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10)
            }
        }

        val tvMeta = TextView(this).apply {
            text = "Carregando nota IMDb e detalhes..."
            setTextColor(Color.parseColor("#FACC15"))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
        }

        val tvSinopse = TextView(this).apply {
            text = seriesPlot.ifBlank { "Buscando sinopse..." }
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
            setOnClickListener {
                maxLines = if (maxLines == 3) 12 else 3
            }
        }

        infoMetaView = tvMeta
        infoPlotView = tvSinopse
        card.addView(tvMeta)
        card.addView(tvSinopse)

        val rvIndex = rightContainer.indexOfChild(binding.rvEpisodes)
        rightContainer.addView(card, rvIndex.coerceAtLeast(0))
    }

    private fun updateFavoriteButtonStyle(isFav: Boolean) {
        val btn = favButton ?: return
        btn.text = if (isFav) "★ Nos Favoritos" else "⭐ Favoritar"
        btn.background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(if (isFav) Color.parseColor("#EAB308") else Color.parseColor("#1E293B"))
            setStroke(dp(1), if (isFav) Color.WHITE else Color.parseColor("#64748B"))
        }
        btn.setTextColor(if (isFav) Color.parseColor("#0F172A") else Color.WHITE)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private suspend fun fetchSeriesExtraMeta(seriesId: Int): SeriesExtraMeta = withContext(Dispatchers.IO) {
        val dns = session.getDns().orEmpty().trimEnd('/')
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        if (dns.isBlank() || user.isBlank()) return@withContext SeriesExtraMeta()

        try {
            val url = URL("$dns/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
            }
            if (conn.responseCode in 200..299) {
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val info = JSONObject(raw).optJSONObject("info") ?: JSONObject()
                val plot = info.optString("plot").trim()
                val rating = info.optString("rating").ifBlank { info.optString("rating_5based") }.trim()
                val genre = info.optString("genre").trim()
                val release = info.optString("releaseDate").ifBlank { info.optString("releasedate") }.trim()
                val year = if (release.length >= 4) release.substring(0, 4) else release
                SeriesExtraMeta(plot, rating, genre, year)
            } else {
                conn.disconnect()
                SeriesExtraMeta()
            }
        } catch (_: Exception) {
            SeriesExtraMeta()
        }
    }

    private fun loadEpisodes(seriesId: Int) {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val info = XtreamApi.getSeriesInfo(dns, user, pass, seriesId)
            val extra = fetchSeriesExtraMeta(seriesId)
            binding.progressBar.visibility = View.GONE

            val plotText = info?.info?.plot?.takeIf { it.isNotBlank() } ?: extra.plot
            if (plotText.isNotBlank()) {
                seriesPlot = plotText
                binding.tvPlot.text = plotText
                infoPlotView?.text = plotText
                UserLibraryManager.addRecentSeries(
                    this@SeriesDetailActivity,
                    SavedSeriesItem(seriesId, seriesTitle, seriesCover, seriesPlot)
                )
            } else {
                infoPlotView?.text = "Sinopse não informada pelo servidor."
            }

            val metaParts = mutableListOf<String>()
            if (extra.rating.isNotBlank() && extra.rating != "0") metaParts.add("★ IMDb ${extra.rating}")
            if (extra.year.isNotBlank()) metaParts.add(extra.year)
            if (extra.genre.isNotBlank()) metaParts.add(extra.genre)
            infoMetaView?.text = if (metaParts.isNotEmpty()) metaParts.joinToString("  •  ") else "Série completa"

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
