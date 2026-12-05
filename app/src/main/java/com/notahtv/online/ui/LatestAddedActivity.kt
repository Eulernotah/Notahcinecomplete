package com.notahtv.online.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.AppSettingsManager
import com.notahtv.online.data.CatalogCache
import com.notahtv.online.data.SavedMovieItem
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.UserLibraryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.databinding.ActivityLatestAddedBinding
import com.notahtv.online.databinding.ItemLatestPosterBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class LatestMediaType {
    MOVIE, SERIES, LIVE
}

private data class LatestMediaItem(
    val id: Int,
    val title: String,
    val imageUrl: String,
    val type: LatestMediaType,
    val addedEpochSec: Long,
    val extension: String? = "mp4",
    val plot: String? = null
)

private data class LatestVodExtraInfo(
    val plot: String = "",
    val rating: String = "",
    val genre: String = "",
    val year: String = "",
    val duration: String = ""
)

/**
 * Tela dedicada para a aba "ÚLTIMOS ADICIONADOS", listando os filmes, séries e canais
 * recém-adicionados ao servidor IPTV ordenados por data de adição (timestamp `added` / `last_modified`)
 * com fallback para o maior ID do servidor.
 */
class LatestAddedActivity : AppCompatActivity() {

    companion object {
        private const val MAX_MOVIES = 120
        private const val MAX_SERIES = 120
        private const val MAX_LIVE = 60
        private const val MAX_ALL = 200
    }

    private lateinit var binding: ActivityLatestAddedBinding
    private lateinit var session: SessionManager
    private lateinit var adapter: LatestPosterAdapter

    private var currentTab: String = "ALL"
    private var movieItems: List<LatestMediaItem> = emptyList()
    private var seriesItems: List<LatestMediaItem> = emptyList()
    private var liveItems: List<LatestMediaItem> = emptyList()
    private var allItems: List<LatestMediaItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLatestAddedBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnTabAll.setOnClickListener { switchTab("ALL") }
        binding.btnTabMovies.setOnClickListener { switchTab("MOVIES") }
        binding.btnTabSeries.setOnClickListener { switchTab("SERIES") }
        binding.btnTabLive.setOnClickListener { switchTab("LIVE") }
        binding.btnRefresh.setOnClickListener { loadLatestCatalog(forceRefresh = true) }

        FocusAnimator.attach(
            binding.btnBack,
            binding.btnTabAll,
            binding.btnTabMovies,
            binding.btnTabSeries,
            binding.btnTabLive,
            binding.btnRefresh,
            scale = 1.05f
        )
        wireHeaderDpadNavigation()

        adapter = LatestPosterAdapter { item, position, currentList ->
            handleItemClick(item, position, currentList)
        }

        val cols = (AppSettingsManager.getGridColumns(this) + 1).coerceIn(3, 6)
        binding.rvLatestGrid.layoutManager = GridLayoutManager(this, cols)
        binding.rvLatestGrid.adapter = adapter

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderCurrentTab()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.btnTabAll.requestFocus()
        loadLatestCatalog(forceRefresh = false)
    }

    private fun wireHeaderDpadNavigation() {
        val headerViews = listOf<View>(
            binding.btnBack,
            binding.btnTabAll,
            binding.btnTabMovies,
            binding.btnTabSeries,
            binding.btnTabLive,
            binding.btnRefresh,
            binding.etSearch
        )
        headerViews.forEachIndexed { idx, v ->
            v.nextFocusLeftId = if (idx > 0) headerViews[idx - 1].id else v.id
            v.nextFocusRightId = if (idx < headerViews.lastIndex) headerViews[idx + 1].id else v.id
            v.nextFocusDownId = binding.rvLatestGrid.id
        }
    }

    private fun loadLatestCatalog(forceRefresh: Boolean) {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        if (forceRefresh) {
            CatalogCache.vodByCategory.remove("__ALL__")
            CatalogCache.seriesByCategory.remove("__ALL__")
            CatalogCache.liveByCategory.remove("__ALL__")
        }

        binding.progressBar.visibility = View.VISIBLE
        binding.tvEmpty.visibility = View.GONE
        binding.tvSummary.text = "Buscando últimos lançamentos do servidor..."

        lifecycleScope.launch {
            val parentalEnabled = AppSettingsManager.isParentalEnabled(this@LatestAddedActivity)

            val vodCatsDef = async { XtreamApi.getVodCategories(dns, user, pass) }
            val seriesCatsDef = async { XtreamApi.getSeriesCategories(dns, user, pass) }
            val liveCatsDef = async { XtreamApi.getLiveCategories(dns, user, pass) }

            val allVodDef = async { XtreamApi.getVodStreams(dns, user, pass, null) }
            val allSeriesDef = async { XtreamApi.getSeries(dns, user, pass, null) }
            val allLiveDef = async { XtreamApi.getLiveStreams(dns, user, pass, null) }

            val vodCats = vodCatsDef.await()
            val seriesCats = seriesCatsDef.await()
            val liveCats = liveCatsDef.await()

            val adultVodCatIds = if (parentalEnabled) {
                vodCats.filter { AppSettingsManager.isAdultCategory(it.categoryName) }
                    .map { it.categoryId }.toSet()
            } else emptySet()

            val adultSeriesCatIds = if (parentalEnabled) {
                seriesCats.filter { AppSettingsManager.isAdultCategory(it.categoryName) }
                    .map { it.categoryId }.toSet()
            } else emptySet()

            val adultLiveCatIds = if (parentalEnabled) {
                liveCats.filter { AppSettingsManager.isAdultCategory(it.categoryName) }
                    .map { it.categoryId }.toSet()
            } else emptySet()

            val rawVod = allVodDef.await()
            val rawSeries = allSeriesDef.await()
            val rawLive = allLiveDef.await()

            val processed = withContext(Dispatchers.Default) {
                val movies = rawVod
                    .asSequence()
                    .filter { item ->
                        if (!parentalEnabled) true
                        else item.categoryId !in adultVodCatIds && !AppSettingsManager.isAdultCategory(item.name)
                    }
                    .distinctBy { it.streamId }
                    .map {
                        LatestMediaItem(
                            id = it.streamId,
                            title = it.name,
                            imageUrl = it.streamIcon.orEmpty(),
                            type = LatestMediaType.MOVIE,
                            addedEpochSec = parseUnixSeconds(it.added),
                            extension = it.containerExtension
                        )
                    }
                    .sortedWith(
                        compareByDescending<LatestMediaItem> { it.addedEpochSec }
                            .thenByDescending { it.id }
                    )
                    .take(MAX_MOVIES)
                    .toList()

                val series = rawSeries
                    .asSequence()
                    .filter { item ->
                        if (!parentalEnabled) true
                        else item.categoryId !in adultSeriesCatIds && !AppSettingsManager.isAdultCategory(item.name)
                    }
                    .distinctBy { it.seriesId }
                    .map {
                        LatestMediaItem(
                            id = it.seriesId,
                            title = it.name,
                            imageUrl = it.cover.orEmpty(),
                            type = LatestMediaType.SERIES,
                            addedEpochSec = parseUnixSeconds(it.lastModified),
                            extension = "__SERIES__",
                            plot = it.plot
                        )
                    }
                    .sortedWith(
                        compareByDescending<LatestMediaItem> { it.addedEpochSec }
                            .thenByDescending { it.id }
                    )
                    .take(MAX_SERIES)
                    .toList()

                val live = rawLive
                    .asSequence()
                    .filter { item ->
                        if (!parentalEnabled) true
                        else item.categoryId !in adultLiveCatIds && !AppSettingsManager.isAdultCategory(item.name)
                    }
                    .distinctBy { it.streamId }
                    .map {
                        LatestMediaItem(
                            id = it.streamId,
                            title = it.name,
                            imageUrl = it.streamIcon.orEmpty(),
                            type = LatestMediaType.LIVE,
                            addedEpochSec = parseUnixSeconds(it.added),
                            extension = "__LIVE__"
                        )
                    }
                    .sortedWith(
                        compareByDescending<LatestMediaItem> { it.addedEpochSec }
                            .thenByDescending { it.id }
                    )
                    .take(MAX_LIVE)
                    .toList()

                val hasTimestamps = movies.any { it.addedEpochSec > 0L } || series.any { it.addedEpochSec > 0L }
                val combined = if (hasTimestamps) {
                    (movies + series)
                        .sortedWith(
                            compareByDescending<LatestMediaItem> { it.addedEpochSec }
                                .thenByDescending { it.id }
                        )
                        .take(MAX_ALL)
                } else {
                    // Intercala filmes e séries recentes quando o servidor não informa timestamp
                    val mixed = ArrayList<LatestMediaItem>()
                    val maxLen = maxOf(movies.size, series.size)
                    for (i in 0 until maxLen) {
                        if (i < movies.size) mixed.add(movies[i])
                        if (i < series.size) mixed.add(series[i])
                    }
                    mixed.take(MAX_ALL)
                }

                Triple(Triple(movies, series, live), combined, hasTimestamps)
            }

            movieItems = processed.first.first
            seriesItems = processed.first.second
            liveItems = processed.first.third
            allItems = processed.second
            val hasTimestamps = processed.third

            binding.progressBar.visibility = View.GONE
            binding.btnTabAll.text = "TUDO (${allItems.size})"
            binding.btnTabMovies.text = "FILMES (${movieItems.size})"
            binding.btnTabSeries.text = "SÉRIES (${seriesItems.size})"
            binding.btnTabLive.text = "CANAIS (${liveItems.size})"

            binding.tvSummary.text = if (hasTimestamps) {
                "Ordenado pelos títulos adicionados mais recentemente no servidor"
            } else {
                "Ordenado pelos lançamentos mais recentes do servidor"
            }

            switchTab(currentTab)
        }
    }

    private fun parseUnixSeconds(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        val direct = cleaned.toLongOrNull()
        if (direct != null && direct > 0L) {
            return if (direct > 9_999_999_999L) direct / 1000L else direct
        }
        return 0L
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
        binding.btnTabLive.setBackgroundResource(
            if (tab == "LIVE") R.drawable.bg_focusable_button else R.drawable.bg_focusable_card
        )
        renderCurrentTab()
    }

    private fun renderCurrentTab() {
        val query = binding.etSearch.text.toString().trim().lowercase(Locale("pt", "BR"))
        val source = when (currentTab) {
            "MOVIES" -> movieItems
            "SERIES" -> seriesItems
            "LIVE" -> liveItems
            else -> allItems
        }
        val filtered = if (query.isBlank()) {
            source
        } else {
            source.filter { it.title.lowercase(Locale("pt", "BR")).contains(query) }
        }
        adapter.submitList(filtered)
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun handleItemClick(item: LatestMediaItem, position: Int, currentList: List<LatestMediaItem>) {
        when (item.type) {
            LatestMediaType.MOVIE -> showMovieDetailDialog(item)
            LatestMediaType.SERIES -> {
                startActivity(Intent(this, SeriesDetailActivity::class.java).apply {
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, item.id)
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_TITLE, item.title)
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_COVER, item.imageUrl)
                    putExtra(SeriesDetailActivity.EXTRA_SERIES_PLOT, item.plot)
                })
            }
            LatestMediaType.LIVE -> {
                val dns = session.getDns().orEmpty()
                val user = session.getUsername().orEmpty()
                val pass = session.getPassword().orEmpty()
                val liveOnly = currentList.filter { it.type == LatestMediaType.LIVE }
                val idx = liveOnly.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                val urls = ArrayList(liveOnly.map { XtreamApi.buildLiveStreamUrl(dns, user, pass, it.id) })
                val titles = ArrayList(liveOnly.map { it.title })
                AppSettingsManager.openVideo(
                    context = this,
                    url = XtreamApi.buildLiveStreamUrl(dns, user, pass, item.id),
                    title = item.title,
                    posterUrl = item.imageUrl,
                    isLive = true,
                    playlistUrls = urls,
                    playlistTitles = titles,
                    playlistIndex = idx
                )
            }
        }
    }

    private fun showMovieDetailDialog(item: LatestMediaItem) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(Color.parseColor("#0F172A"))
        }

        val posterView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(135), dp(200)).apply {
                marginEnd = dp(16)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        Glide.with(this)
            .load(item.imageUrl)
            .placeholder(R.drawable.logo_notah)
            .error(R.drawable.logo_notah)
            .centerCrop()
            .into(posterView)

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvTitle = TextView(this).apply {
            text = item.title
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }

        val tvMeta = TextView(this).apply {
            text = "Carregando nota IMDb e detalhes..."
            setTextColor(Color.parseColor("#FACC15"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(8))
        }

        val plotScroll = ScrollView(this).apply {
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(92)
            ).apply { bottomMargin = dp(12) }
        }
        val tvPlot = TextView(this).apply {
            text = "Buscando sinopse..."
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13.5f
        }
        plotScroll.addView(tvPlot)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }

        var dialogRef: AlertDialog? = null

        val btnPlay = createMovieActionButton("▶ Assistir Agora", "#B91C1C", "#FF1E2D", Color.WHITE) {
            dialogRef?.dismiss()
            playMovieDirect(item)
        }

        var isFav = UserLibraryManager.isMovieFavorite(this, item.id)
        val btnFav = createMovieActionButton(
            if (isFav) "★ Nos Favoritos" else "⭐ Favoritar",
            if (isFav) "#CA8A04" else "#1E293B",
            if (isFav) "#FACC15" else "#EA580C",
            if (isFav) Color.parseColor("#0F172A") else Color.WHITE
        ) {}

        btnFav.setOnClickListener {
            isFav = UserLibraryManager.toggleFavoriteMovie(
                this,
                SavedMovieItem(item.id, item.title, item.imageUrl, item.extension)
            )
            btnFav.text = if (isFav) "★ Nos Favoritos" else "⭐ Favoritar"
            btnFav.background = makeFocusableBg(
                normalHex = if (isFav) "#CA8A04" else "#1E293B",
                focusedHex = if (isFav) "#FACC15" else "#EA580C",
                normalStrokeHex = if (isFav) "#FDE047" else "#64748B",
                focusedStrokeHex = "#FFFFFF",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
            btnFav.setTextColor(if (isFav) Color.parseColor("#0F172A") else Color.WHITE)
            Toast.makeText(
                this,
                if (isFav) "Filme adicionado aos Favoritos!" else "Filme removido dos Favoritos.",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnPlay.nextFocusRightId = btnFav.id
        btnPlay.nextFocusLeftId = btnPlay.id
        btnFav.nextFocusLeftId = btnPlay.id
        btnFav.nextFocusRightId = btnFav.id

        btnRow.addView(btnPlay)
        btnRow.addView(btnFav)

        rightCol.addView(tvTitle)
        rightCol.addView(tvMeta)
        rightCol.addView(plotScroll)
        rightCol.addView(btnRow)

        root.addView(posterView)
        root.addView(rightCol)

        dialogRef = AlertDialog.Builder(this)
            .setView(root)
            .setCancelable(true)
            .create()

        dialogRef.setOnShowListener {
            btnPlay.post { btnPlay.requestFocus() }
        }
        dialogRef.show()

        lifecycleScope.launch {
            val info = fetchVodExtraInfo(item.id)
            val metaParts = mutableListOf<String>()
            if (info.rating.isNotBlank()) metaParts.add("★ IMDb ${info.rating}")
            if (info.year.isNotBlank()) metaParts.add(info.year)
            if (info.duration.isNotBlank()) metaParts.add(info.duration)
            if (info.genre.isNotBlank()) metaParts.add(info.genre)
            if (item.addedEpochSec > 0L) {
                val addedDate = SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(Date(item.addedEpochSec * 1000L))
                metaParts.add("Adicionado em $addedDate")
            }

            tvMeta.text = if (metaParts.isNotEmpty()) metaParts.joinToString("  •  ") else "Filme recém-adicionado"
            tvPlot.text = info.plot.ifBlank { "Sinopse não informada pelo servidor para este título." }
        }
    }

    private fun playMovieDirect(item: LatestMediaItem) {
        UserLibraryManager.addRecentMovie(
            this,
            SavedMovieItem(item.id, item.title, item.imageUrl, item.extension)
        )
        val dns = session.getDns().orEmpty()
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        val url = XtreamApi.buildVodStreamUrl(dns, user, pass, item.id, item.extension)
        AppSettingsManager.openVideo(
            context = this,
            url = url,
            title = item.title,
            posterUrl = item.imageUrl,
            isLive = false
        )
    }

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

    private suspend fun fetchVodExtraInfo(vodId: Int): LatestVodExtraInfo = withContext(Dispatchers.IO) {
        val dns = session.getDns().orEmpty().trimEnd('/')
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        if (dns.isBlank() || user.isBlank()) return@withContext LatestVodExtraInfo()

        try {
            val url = URL("$dns/player_api.php?username=$user&password=$pass&action=get_vod_info&vod_id=$vodId")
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
                val release = optCleanString(info, "releasedate", "releaseDate", "year")
                val year = if (release.length >= 4) release.substring(0, 4) else release
                val duration = optCleanString(info, "duration")
                LatestVodExtraInfo(plot, rating, genre, year, duration)
            } else {
                conn.disconnect()
                LatestVodExtraInfo()
            }
        } catch (_: Exception) {
            LatestVodExtraInfo()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun makeFocusableBg(
        normalHex: String,
        focusedHex: String,
        normalStrokeHex: String = "#64748B",
        focusedStrokeHex: String = "#FFFFFF",
        radiusDp: Int = 10,
        normalStrokeDp: Int = 1,
        focusedStrokeDp: Int = 3
    ): StateListDrawable {
        val focusedDrawable = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(focusedHex))
            setStroke(dp(focusedStrokeDp), Color.parseColor(focusedStrokeHex))
        }
        val normalDrawable = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(normalHex))
            setStroke(dp(normalStrokeDp), Color.parseColor(normalStrokeHex))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedDrawable)
            addState(intArrayOf(android.R.attr.state_pressed), focusedDrawable)
            addState(intArrayOf(), normalDrawable)
        }
    }

    private fun createMovieActionButton(
        label: String,
        normalHex: String,
        focusedHex: String,
        textColor: Int,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            id = View.generateViewId()
            text = label
            setTextColor(textColor)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            background = makeFocusableBg(
                normalHex = normalHex,
                focusedHex = focusedHex,
                normalStrokeHex = "#64748B",
                focusedStrokeHex = "#FFFFFF",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(12) }
            setOnClickListener { onClick() }
        }.also { FocusAnimator.attach(it, scale = 1.07f) }
    }

    private inner class LatestPosterAdapter(
        private val onClick: (LatestMediaItem, Int, List<LatestMediaItem>) -> Unit
    ) : RecyclerView.Adapter<LatestPosterAdapter.VH>() {

        private var items: List<LatestMediaItem> = emptyList()
        private val dateFormat = SimpleDateFormat("dd/MM", Locale("pt", "BR"))

        fun submitList(newItems: List<LatestMediaItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        inner class VH(val binding: ItemLatestPosterBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemLatestPosterBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            FocusAnimator.attach(b.root, scale = 1.05f)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.binding.tvTitle.text = item.title

            when (item.type) {
                LatestMediaType.MOVIE -> {
                    holder.binding.tvTypeBadge.text = "FILME"
                    holder.binding.tvTypeBadge.setBackgroundColor(Color.parseColor("#CCFF6B1A"))
                }
                LatestMediaType.SERIES -> {
                    holder.binding.tvTypeBadge.text = "SÉRIE"
                    holder.binding.tvTypeBadge.setBackgroundColor(Color.parseColor("#CC3B82F6"))
                }
                LatestMediaType.LIVE -> {
                    holder.binding.tvTypeBadge.text = "TV"
                    holder.binding.tvTypeBadge.setBackgroundColor(Color.parseColor("#CC10B981"))
                }
            }

            holder.binding.tvDateBadge.text = formatDateBadge(item.addedEpochSec)

            Glide.with(holder.itemView.context)
                .load(item.imageUrl)
                .placeholder(R.drawable.logo_notah)
                .error(R.drawable.logo_notah)
                .centerCrop()
                .into(holder.binding.ivPoster)

            holder.binding.root.setOnClickListener {
                onClick(item, position, items)
            }
        }

        private fun formatDateBadge(epochSec: Long): String {
            if (epochSec <= 0L) return "NOVO"
            val itemCal = Calendar.getInstance().apply { timeInMillis = epochSec * 1000L }
            val nowCal = Calendar.getInstance()
            val sameYear = itemCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)
            val dayDiff = nowCal.get(Calendar.DAY_OF_YEAR) - itemCal.get(Calendar.DAY_OF_YEAR)
            return when {
                sameYear && dayDiff == 0 -> "HOJE"
                sameYear && dayDiff == 1 -> "ONTEM"
                else -> dateFormat.format(Date(epochSec * 1000L))
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
