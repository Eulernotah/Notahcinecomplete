package com.notahtv.online.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.AppSettingsManager
import com.notahtv.online.data.SavedMovieItem
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.UserLibraryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.VodStreamItem
import com.notahtv.online.databinding.ActivityMediaGridBinding
import com.notahtv.online.ui.adapter.CategoryAdapter
import com.notahtv.online.ui.adapter.PosterAdapter
import com.notahtv.online.ui.adapter.PosterCardItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private data class VodExtraInfo(
    val plot: String = "",
    val rating: String = "",
    val genre: String = "",
    val year: String = "",
    val duration: String = ""
)

class VodActivity : AppCompatActivity() {

    companion object {
        private const val CAT_FAVORITES = "__FAVORITES__"
        private const val CAT_RECENTS = "__RECENTS__"
    }

    private lateinit var binding: ActivityMediaGridBinding
    private lateinit var session: SessionManager
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var posterAdapter: PosterAdapter

    private var currentCategoryId: String = ""
    private var currentMovies: List<VodStreamItem> = emptyList()
    private var currentSavedCards: List<PosterCardItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMediaGridBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        binding.tvScreenTitle.text = getString(R.string.menu_movies)
        binding.btnBack.setOnClickListener { finish() }

        categoryAdapter = CategoryAdapter { category ->
            if (AppSettingsManager.isParentalEnabled(this) && AppSettingsManager.isAdultCategory(category.categoryName)) {
                AppSettingsManager.promptParentalPin(this, "🔒 ${category.categoryName}") {
                    loadCategoryMovies(category.categoryId)
                }
            } else {
                loadCategoryMovies(category.categoryId)
            }
        }

        posterAdapter = PosterAdapter { item ->
            showMovieDetailDialog(item)
        }

        binding.rvCategories.layoutManager = TvVerticalLayoutManager(this, binding.rvCategories)
        binding.rvCategories.adapter = categoryAdapter
        binding.rvCategories.itemAnimator = null

        binding.rvMediaGrid.layoutManager = GridLayoutManager(this, AppSettingsManager.getGridColumns(this))
        binding.rvMediaGrid.adapter = posterAdapter

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { applySearch() }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadCategories()
    }

    override fun onResume() {
        super.onResume()
        (binding.rvMediaGrid.layoutManager as? GridLayoutManager)?.spanCount = AppSettingsManager.getGridColumns(this)
        if (currentCategoryId == CAT_FAVORITES || currentCategoryId == CAT_RECENTS) {
            loadVirtualCategory(currentCategoryId)
        }
    }

    private fun showMovieDetailDialog(item: PosterCardItem) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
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

        root.clipChildren = false
        root.clipToPadding = false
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

        val btnPlay = createActionButton("▶ Assistir Agora", "#B91C1C", "#FF1E2D", Color.WHITE) {
            dialogRef?.dismiss()
            playMovie(item)
        }

        var isFav = UserLibraryManager.isMovieFavorite(this, item.id)
        val btnFav = createActionButton(
            if (isFav) "★ Nos Favoritos" else "⭐ Favoritar",
            if (isFav) "#CA8A04" else "#1E293B",
            if (isFav) "#FACC15" else "#EA580C",
            if (isFav) Color.parseColor("#0F172A") else Color.WHITE
        ) {}

        btnFav.setOnClickListener {
            isFav = UserLibraryManager.toggleFavoriteMovie(
                this,
                SavedMovieItem(item.id, item.title, item.imageUrl.orEmpty(), item.extension)
            )
            btnFav.text = if (isFav) "★ Nos Favoritos" else "⭐ Favoritar"
            btnFav.background = makeFocusablePillBg(
                normalHex = if (isFav) "#CA8A04" else "#1E293B",
                focusedHex = if (isFav) "#FACC15" else "#EA580C",
                normalStrokeHex = if (isFav) "#FDE047" else "#64748B"
            )
            btnFav.setTextColor(if (isFav) Color.parseColor("#0F172A") else Color.WHITE)
            Toast.makeText(
                this,
                if (isFav) "Filme adicionado aos Favoritos!" else "Filme removido dos Favoritos.",
                Toast.LENGTH_SHORT
            ).show()
            if (currentCategoryId == CAT_FAVORITES) {
                loadVirtualCategory(CAT_FAVORITES)
            }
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

        // Carrega sinopse, nota IMDb, gênero e duração direto da API Xtream
        lifecycleScope.launch {
            val info = fetchVodExtraInfo(item.id)
            val metaParts = mutableListOf<String>()
            if (info.rating.isNotBlank() && info.rating != "0") metaParts.add("★ IMDb ${info.rating}")
            if (info.year.isNotBlank()) metaParts.add(info.year)
            if (info.duration.isNotBlank()) metaParts.add(info.duration)
            if (info.genre.isNotBlank()) metaParts.add(info.genre)

            tvMeta.text = if (metaParts.isNotEmpty()) metaParts.joinToString("  •  ") else "Filme sob demanda"
            tvPlot.text = info.plot.ifBlank { "Sinopse não informada pelo servidor para este título." }
        }
    }

    private suspend fun fetchVodExtraInfo(vodId: Int): VodExtraInfo = withContext(Dispatchers.IO) {
        val dns = session.getDns().orEmpty().trimEnd('/')
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        if (dns.isBlank() || user.isBlank()) return@withContext VodExtraInfo()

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
                val root = JSONObject(raw)
                val info = root.optJSONObject("info") ?: JSONObject()
                val plot = info.optString("plot").ifBlank { info.optString("description") }.trim()
                val rating = info.optString("rating").ifBlank { info.optString("rating_5based") }.trim()
                val genre = info.optString("genre").trim()
                val release = info.optString("releasedate").ifBlank { info.optString("releaseDate") }.trim()
                val year = if (release.length >= 4) release.substring(0, 4) else release
                val duration = info.optString("duration").trim()
                VodExtraInfo(plot, rating, genre, year, duration)
            } else {
                conn.disconnect()
                VodExtraInfo()
            }
        } catch (_: Exception) {
            VodExtraInfo()
        }
    }

    private fun makeFocusablePillBg(
        normalHex: String,
        focusedHex: String,
        normalStrokeHex: String = "#64748B"
    ): StateListDrawable {
        val focused = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor(focusedHex))
            setStroke(dp(3), Color.WHITE)
        }
        val normal = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor(normalHex))
            setStroke(dp(1), Color.parseColor(normalStrokeHex))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun createActionButton(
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
            background = makeFocusablePillBg(normalHex, focusedHex)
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun playMovie(item: PosterCardItem) {
        UserLibraryManager.addRecentMovie(
            this,
            SavedMovieItem(item.id, item.title, item.imageUrl.orEmpty(), item.extension)
        )

        val dns = session.getDns().orEmpty()
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        val url = XtreamApi.buildVodStreamUrl(dns, user, pass, item.id, item.extension)

        AppSettingsManager.openVideo(
            context = this,
            url = url,
            title = item.title,
            posterUrl = item.imageUrl.orEmpty(),
            isLive = false
        )
    }

    private fun loadCategories() {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val rawCategories = XtreamApi.getVodCategories(dns, user, pass)
            if (rawCategories.isNotEmpty()) {
                val favCat = rawCategories[0].copy(categoryId = CAT_FAVORITES, categoryName = "⭐ FAVORITOS")
                val recentCat = rawCategories[0].copy(categoryId = CAT_RECENTS, categoryName = "🕒 RECENTES")
                val allCategories = listOf(favCat, recentCat) + rawCategories

                val safeFirst = rawCategories.firstOrNull {
                    !AppSettingsManager.isParentalEnabled(this@VodActivity) || !AppSettingsManager.isAdultCategory(it.categoryName)
                } ?: rawCategories[0]
                categoryAdapter.submitList(allCategories, safeFirst.categoryId)
                loadCategoryMovies(safeFirst.categoryId)
            } else {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun loadCategoryMovies(categoryId: String) {
        currentCategoryId = categoryId
        if (categoryId == CAT_FAVORITES || categoryId == CAT_RECENTS) {
            loadVirtualCategory(categoryId)
            return
        }

        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            currentMovies = XtreamApi.getVodStreams(dns, user, pass, categoryId)
            currentSavedCards = emptyList()
            binding.progressBar.visibility = View.GONE
            applySearch()
        }
    }

    private fun loadVirtualCategory(categoryId: String) {
        binding.progressBar.visibility = View.GONE
        val saved = if (categoryId == CAT_FAVORITES) {
            UserLibraryManager.getFavoriteMovies(this)
        } else {
            UserLibraryManager.getRecentMovies(this)
        }
        currentMovies = emptyList()
        currentSavedCards = saved.map {
            PosterCardItem(it.id, it.title, it.imageUrl, it.extension)
        }
        applySearch()
    }

    private fun applySearch() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        val filtered = if (currentCategoryId == CAT_FAVORITES || currentCategoryId == CAT_RECENTS) {
            currentSavedCards.filter { query.isBlank() || it.title.lowercase().contains(query) }
        } else {
            currentMovies.filter {
                query.isBlank() || it.name.lowercase().contains(query)
            }.map {
                PosterCardItem(it.streamId, it.name, it.streamIcon, it.containerExtension)
            }
        }
        posterAdapter.submitList(filtered)
    }

    private class TvVerticalLayoutManager(
        context: Context,
        private val recyclerView: RecyclerView
    ) : LinearLayoutManager(context) {
        override fun onInterceptFocusSearch(focused: View, direction: Int): View? {
            if (direction == View.FOCUS_DOWN || direction == View.FOCUS_UP) {
                val itemView = findContainingItemView(focused) ?: return focused
                val pos = getPosition(itemView)
                if (pos == RecyclerView.NO_POSITION) return focused
                val nextPos = if (direction == View.FOCUS_DOWN) pos + 1 else pos - 1
                if (nextPos < 0 || nextPos >= itemCount) return focused
                val nextView = findViewByPosition(nextPos)
                if (nextView != null) return nextView
                scrollToPosition(nextPos)
                recyclerView.post { findViewByPosition(nextPos)?.requestFocus() }
                return focused
            }
            return super.onInterceptFocusSearch(focused, direction)
        }
    }
}
