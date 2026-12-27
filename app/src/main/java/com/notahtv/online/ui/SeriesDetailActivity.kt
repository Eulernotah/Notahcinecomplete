package com.notahtv.online.ui

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.AppSettingsManager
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
    private var seasonTabsScroll: HorizontalScrollView? = null
    private var seasonTabsContainer: LinearLayout? = null

    private var seasonEntries: List<Pair<String, () -> Unit>> = emptyList()
    private var activeSeasonIndex: Int = 0
    private var allEpisodeUrls: ArrayList<String> = arrayListOf()
    private var allEpisodeTitles: ArrayList<String> = arrayListOf()
    private var allEpisodeIds: ArrayList<String> = arrayListOf()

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
        binding.tvPlot.visibility = View.GONE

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
        attachSynopsisAndSeasonTabsAboveEpisodes()

        episodeAdapter = EpisodeAdapter { ep ->
            UserLibraryManager.addRecentSeries(
                this,
                SavedSeriesItem(seriesId, seriesTitle, seriesCover, seriesPlot)
            )
            val dns = session.getDns().orEmpty()
            val user = session.getUsername().orEmpty()
            val pass = session.getPassword().orEmpty()
            val url = XtreamApi.buildSeriesEpisodeUrl(dns, user, pass, ep.id, ep.containerExtension)
            val epIdx = allEpisodeIds.indexOf(ep.id).coerceAtLeast(0)

            AppSettingsManager.openVideo(
                context = this,
                url = url,
                title = "$seriesTitle - T${ep.season}E${ep.episodeNum}",
                posterUrl = seriesCover,
                isLive = false,
                playlistUrls = if (allEpisodeUrls.isNotEmpty()) allEpisodeUrls else null,
                playlistTitles = if (allEpisodeTitles.isNotEmpty()) allEpisodeTitles else null,
                playlistIndex = epIdx,
                playlistIds = if (allEpisodeIds.isNotEmpty()) allEpisodeIds else null,
                seriesId = seriesId,
                episodeId = ep.id
            )
        }

        val isPortrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val spanCount = if (isPortrait) 2 else 3
        binding.rvEpisodes.apply {
            layoutManager = GridLayoutManager(this@SeriesDetailActivity, spanCount)
            adapter = episodeAdapter
            clipChildren = false
            clipToPadding = false
            setPadding(dp(6), dp(6), dp(6), dp(14))
            addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {
                    view.background = makeFocusablePillBg(
                        normalHex = "#111827",
                        focusedHex = "#EA580C",
                        normalStrokeHex = "#334155",
                        focusedStrokeHex = "#FFFFFF",
                        radiusDp = 12,
                        normalStrokeDp = 1,
                        focusedStrokeDp = 3
                    )
                    FocusAnimator.attach(view, scale = 1.05f)
                }
                override fun onChildViewDetachedFromWindow(view: View) {}
            })
        }

        loadEpisodes(seriesId)
    }

    private fun makeFocusablePillBg(
        normalHex: String,
        focusedHex: String,
        normalStrokeHex: String,
        focusedStrokeHex: String = "#FFFFFF",
        radiusDp: Int = 99,
        normalStrokeDp: Int = 1,
        focusedStrokeDp: Int = 3
    ): StateListDrawable {
        val focused = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(focusedHex))
            setStroke(dp(focusedStrokeDp), Color.parseColor(focusedStrokeHex))
        }
        val normal = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(normalHex))
            setStroke(dp(normalStrokeDp), Color.parseColor(normalStrokeHex))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun attachFavoriteButtonInHeader() {
        val headerBar = binding.tvSeriesTitle.parent as? LinearLayout ?: return
        headerBar.clipChildren = false
        headerBar.clipToPadding = false
        val btn = TextView(this).apply {
            id = View.generateViewId()
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(15), dp(8), dp(15), dp(8))
            isFocusable = true
            isFocusableInTouchMode = false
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
        }.also { FocusAnimator.attach(it, scale = 1.06f) }

        favButton = btn
        updateFavoriteButtonStyle(UserLibraryManager.isSeriesFavorite(this, seriesId))
        headerBar.addView(btn)
    }

    private fun attachSynopsisAndSeasonTabsAboveEpisodes() {
        val rightContainer = binding.rvEpisodes.parent as? LinearLayout ?: return
        rightContainer.clipChildren = false
        rightContainer.clipToPadding = false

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

        // Barra horizontal de pílulas de Temporadas (igual à versão PC)
        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(4), dp(6), dp(4), dp(8))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val scroll = HorizontalScrollView(this).apply {
            visibility = View.GONE
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            addView(tabsRow)
        }

        seasonTabsContainer = tabsRow
        seasonTabsScroll = scroll

        val rvIndex = rightContainer.indexOfChild(binding.rvEpisodes).coerceAtLeast(0)
        rightContainer.addView(card, rvIndex)
        rightContainer.addView(scroll, rvIndex + 1)
    }

    private fun renderSeasonPills(refocusIndex: Int? = null) {
        val container = seasonTabsContainer ?: return
        container.removeAllViews()
        if (seasonEntries.isEmpty()) {
            seasonTabsScroll?.visibility = View.GONE
            return
        }
        seasonTabsScroll?.visibility = View.VISIBLE

        val pills = mutableListOf<TextView>()
        seasonEntries.forEachIndexed { idx, (label, _) ->
            val isSelected = idx == activeSeasonIndex
            val pill = TextView(this).apply {
                id = View.generateViewId()
                text = label
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                isFocusable = true
                isFocusableInTouchMode = false
                isClickable = true
                background = makeFocusablePillBg(
                    normalHex = if (isSelected) "#EA580C" else "#1E293B",
                    focusedHex = "#FF6B1A",
                    normalStrokeHex = if (isSelected) "#FDBA74" else "#475569",
                    focusedStrokeHex = "#FFFFFF",
                    radiusDp = 99,
                    normalStrokeDp = if (isSelected) 2 else 1,
                    focusedStrokeDp = 3
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener { selectSeasonIndex(idx, refocus = true) }
            }.also { FocusAnimator.attach(it, scale = 1.06f) }

            container.addView(pill)
            pills.add(pill)
        }

        pills.forEachIndexed { idx, pill ->
            pill.nextFocusLeftId = if (idx > 0) pills[idx - 1].id else pill.id
            pill.nextFocusRightId = if (idx < pills.lastIndex) pills[idx + 1].id else pill.id
            pill.nextFocusDownId = binding.rvEpisodes.id
            favButton?.let { pill.nextFocusUpId = it.id }
        }

        if (refocusIndex != null && refocusIndex in pills.indices) {
            val target = pills[refocusIndex]
            target.post { target.requestFocus() }
        }
    }

    private fun selectSeasonIndex(index: Int, refocus: Boolean = false) {
        if (index !in seasonEntries.indices) return
        activeSeasonIndex = index
        renderSeasonPills(if (refocus) index else null)
        seasonEntries[index].second.invoke()
    }

    private fun updateFavoriteButtonStyle(isFav: Boolean) {
        val btn = favButton ?: return
        btn.text = if (isFav) "★ Nos Favoritos" else "⭐ Favoritar"
        btn.background = makeFocusablePillBg(
            normalHex = if (isFav) "#CA8A04" else "#1E293B",
            focusedHex = if (isFav) "#FACC15" else "#EA580C",
            normalStrokeHex = if (isFav) "#FDE047" else "#64748B",
            focusedStrokeHex = "#FFFFFF",
            radiusDp = 18,
            normalStrokeDp = 1,
            focusedStrokeDp = 3
        )
        btn.setTextColor(if (isFav) Color.parseColor("#0F172A") else Color.WHITE)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun optCleanString(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (!obj.isNull(k)) {
                val v = obj.optString(k, "").trim()
                if (v.isNotBlank() && !v.equals("null", ignoreCase = true) && v != "0" && v != "N/A") {
                    return v
                }
            }
        }
        return ""
    }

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
                val plot = optCleanString(info, "plot", "description")
                val rating = optCleanString(info, "rating", "rating_5based")
                val genre = optCleanString(info, "genre")
                val release = optCleanString(info, "releaseDate", "releasedate", "year")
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

            val plotText = info?.info?.plot?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                ?: extra.plot
            if (plotText.isNotBlank()) {
                seriesPlot = plotText
                infoPlotView?.text = plotText
                UserLibraryManager.addRecentSeries(
                    this@SeriesDetailActivity,
                    SavedSeriesItem(seriesId, seriesTitle, seriesCover, seriesPlot)
                )
            } else {
                infoPlotView?.text = "Sinopse não informada pelo servidor."
            }

            val metaParts = mutableListOf<String>()
            if (extra.rating.isNotBlank()) metaParts.add("★ IMDb ${extra.rating}")
            if (extra.year.isNotBlank()) metaParts.add(extra.year)
            if (extra.genre.isNotBlank()) metaParts.add(extra.genre)
            infoMetaView?.text = if (metaParts.isNotEmpty()) metaParts.joinToString("  •  ") else "Série completa"

            val sortedMap = info?.episodes
                ?.toSortedMap(compareBy { it.toIntOrNull() ?: 999 })
                ?: emptyMap()

            allEpisodeUrls = arrayListOf()
            allEpisodeTitles = arrayListOf()
            allEpisodeIds = arrayListOf()
            sortedMap.forEach { (key, eps) ->
                val seasonNum = key.toIntOrNull() ?: 1
                eps.forEach { ep ->
                    val sNum = if (ep.season > 0) ep.season else seasonNum
                    allEpisodeUrls.add(XtreamApi.buildSeriesEpisodeUrl(dns, user, pass, ep.id, ep.containerExtension))
                    allEpisodeTitles.add("$seriesTitle - T${sNum}E${ep.episodeNum}")
                    allEpisodeIds.add(ep.id)
                }
            }

            seasonEntries = sortedMap.entries.map { (key, eps) ->
                val label = "Temporada $key"
                label to {
                    episodeAdapter.submitList(eps)
                    binding.rvEpisodes.scrollToPosition(0)
                }
            }

            if (seasonEntries.isNotEmpty()) {
                selectSeasonIndex(0, refocus = true)
            } else {
                seasonTabsScroll?.visibility = View.GONE
                episodeAdapter.submitList(emptyList())
            }
        }
    }

    companion object {
        const val EXTRA_SERIES_ID = "series_id"
        const val EXTRA_SERIES_TITLE = "series_title"
        const val EXTRA_SERIES_COVER = "series_cover"
        const val EXTRA_SERIES_PLOT = "series_plot"
    }
}
