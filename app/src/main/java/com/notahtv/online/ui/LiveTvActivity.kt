package com.notahtv.online.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.AppSettingsManager
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.UserLibraryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.databinding.ActivityLiveTvBinding
import com.notahtv.online.ui.adapter.CategoryAdapter
import com.notahtv.online.ui.adapter.ChannelAdapter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LiveTvActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLiveTvBinding
    private lateinit var session: SessionManager
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var currentCategoryId: String = ""
    private var currentCategoryChannels: List<LiveStreamItem> = emptyList()
    private var focusedChannel: LiveStreamItem? = null
    private var favChannelBtn: TextView? = null
    private var kidsOnly: Boolean = false
    private var sportsOnly: Boolean = false
    private var epgJob: Job? = null

    private val kidsKeywords = listOf(
        "kids", "infantil", "desenho", "desenhos", "animacao", "animação",
        "disney", "cartoon", "nick", "gloob", "discovery kids", "anime"
    )
    private val sportsKeywords = listOf(
        "esport", "sport", "premiere", "espn", "combate", "futebol", "cazé", "caze", "dazn", "paramount", "tnt"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLiveTvBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        AppSettingsManager.syncToXtreamApi(this)
        kidsOnly = intent.getBooleanExtra(EXTRA_KIDS_ONLY, false)
        sportsOnly = intent.getBooleanExtra(EXTRA_SPORTS_ONLY, false)

        if (sportsOnly) {
            binding.tvLiveHeader.text = "CANAIS DE ESPORTES & EPG"
        }

        binding.btnBack.setOnClickListener { finish() }
        attachFavoriteChannelButton()

        categoryAdapter = CategoryAdapter { category ->
            if (AppSettingsManager.isParentalEnabled(this) && AppSettingsManager.isAdultCategory(category.categoryName)) {
                AppSettingsManager.promptParentalPin(this, "🔒 ${category.categoryName}") {
                    loadCategoryChannels(category.categoryId)
                }
            } else {
                loadCategoryChannels(category.categoryId)
            }
        }

        channelAdapter = ChannelAdapter(
            onFocus = { channel -> loadEpgForChannel(channel) },
            onClick = { channel, position ->
                val dns = session.getDns().orEmpty()
                val user = session.getUsername().orEmpty()
                val pass = session.getPassword().orEmpty()
                val visible = channelAdapter.currentItems()

                val urls = ArrayList(visible.map {
                    XtreamApi.buildLiveStreamUrl(dns, user, pass, it.streamId)
                })
                val titles = ArrayList(visible.map { it.name })

                AppSettingsManager.openVideo(
                    context = this,
                    url = urls[position],
                    title = channel.name,
                    posterUrl = channel.streamIcon.orEmpty(),
                    isLive = true,
                    playlistUrls = urls,
                    playlistTitles = titles,
                    playlistIndex = position
                )
            }
        )

        // LayoutManager travado na vertical para o foco NUNCA fugir para as pastas ao descer os canais
        binding.rvCategories.layoutManager = TvVerticalLayoutManager(this, binding.rvCategories)
        binding.rvCategories.adapter = categoryAdapter
        binding.rvCategories.itemAnimator = null

        binding.rvChannels.layoutManager = TvVerticalLayoutManager(this, binding.rvChannels)
        binding.rvChannels.adapter = channelAdapter
        binding.rvChannels.itemAnimator = null

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { applySearch() }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadCategories()
    }

    private fun attachFavoriteChannelButton() {
        val epgParent = binding.tvEpgChannelName.parent as? LinearLayout ?: return
        val btn = TextView(this).apply {
            text = "⭐ Favoritar Canal"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isFocusable = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
            setOnClickListener {
                val ch = focusedChannel ?: return@setOnClickListener
                val added = UserLibraryManager.toggleFavoriteChannel(this@LiveTvActivity, ch.streamId)
                updateFavoriteChannelButton(ch.streamId)
                Toast.makeText(
                    this@LiveTvActivity,
                    if (added) "${ch.name} adicionado aos Favoritos!" else "${ch.name} removido dos Favoritos.",
                    Toast.LENGTH_SHORT
                ).show()
                if (currentCategoryId == CAT_FAV_CHANNELS) {
                    loadCategoryChannels(CAT_FAV_CHANNELS)
                }
            }
        }
        favChannelBtn = btn
        val idx = epgParent.indexOfChild(binding.tvEpgChannelName).coerceAtLeast(0)
        epgParent.addView(btn, idx + 1)
    }

    private fun updateFavoriteChannelButton(streamId: Int) {
        val btn = favChannelBtn ?: return
        val isFav = UserLibraryManager.isChannelFavorite(this, streamId)
        btn.text = if (isFav) "★ Nos Favoritos (Remover)" else "⭐ Favoritar Canal"
        btn.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(if (isFav) Color.parseColor("#EAB308") else Color.parseColor("#1E293B"))
            setStroke(dp(1), if (isFav) Color.WHITE else Color.parseColor("#64748B"))
        }
        btn.setTextColor(if (isFav) Color.parseColor("#0F172A") else Color.WHITE)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun loadEpgForChannel(channel: LiveStreamItem) {
        focusedChannel = channel
        updateFavoriteChannelButton(channel.streamId)
        binding.tvEpgChannelName.text = channel.name
        Glide.with(this)
            .load(channel.streamIcon)
            .placeholder(R.drawable.logo_notah)
            .error(R.drawable.logo_notah)
            .into(binding.ivEpgChannelLogo)

        binding.tvEpgNowTime.text = ""
        binding.tvEpgNowTitle.text = "Carregando guia de programação..."
        binding.tvEpgNowDesc.text = ""
        binding.tvEpgUpcoming.text = ""

        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        epgJob?.cancel()
        epgJob = lifecycleScope.launch {
            delay(220)
            val programs = XtreamApi.getShortEpg(dns, user, pass, channel.streamId)
            if (programs.isEmpty()) {
                binding.tvEpgNowTitle.text = "Sem informações de EPG para este canal"
                binding.tvEpgNowDesc.text = "Pressione OK para abrir a transmissão ao vivo."
                binding.tvEpgUpcoming.text = "—"
            } else {
                val now = programs[0]
                binding.tvEpgNowTime.text = now.timeRange
                binding.tvEpgNowTitle.text = now.title
                binding.tvEpgNowDesc.text = now.description.ifBlank { "Transmissão ao vivo." }

                val upcoming = programs.drop(1)
                binding.tvEpgUpcoming.text = if (upcoming.isEmpty()) {
                    "Sem próximos programas informados."
                } else {
                    upcoming.joinToString("\n") { p -> "• ${p.timeRange}  ${p.title}" }
                }
            }
        }
    }

    private fun matchesKeywords(text: String?, list: List<String>): Boolean {
        val low = text.orEmpty().lowercase()
        return list.any { low.contains(it) }
    }

    private fun loadCategories() {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val rawCategories = XtreamApi.getLiveCategories(dns, user, pass)
            val categories = when {
                kidsOnly -> rawCategories.filter { matchesKeywords(it.categoryName, kidsKeywords) }
                sportsOnly -> rawCategories.filter { matchesKeywords(it.categoryName, sportsKeywords) }
                    .ifEmpty { rawCategories }
                else -> rawCategories
            }

            if (categories.isNotEmpty()) {
                val favCat = categories[0].copy(categoryId = CAT_FAV_CHANNELS, categoryName = "⭐ FAVORITOS")
                val allCats = if (!kidsOnly && !sportsOnly) listOf(favCat) + categories else categories
                val safeFirst = categories.firstOrNull {
                    !AppSettingsManager.isParentalEnabled(this@LiveTvActivity) || !AppSettingsManager.isAdultCategory(it.categoryName)
                } ?: categories[0]
                categoryAdapter.submitList(allCats, safeFirst.categoryId)
                if (!AppSettingsManager.isParentalEnabled(this@LiveTvActivity) || !AppSettingsManager.isAdultCategory(safeFirst.categoryName)) {
                    loadCategoryChannels(safeFirst.categoryId)
                } else {
                    binding.progressBar.visibility = View.GONE
                }
            } else {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun loadCategoryChannels(categoryId: String) {
        currentCategoryId = categoryId
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            currentCategoryChannels = if (categoryId == CAT_FAV_CHANNELS) {
                val favIds = UserLibraryManager.getFavoriteChannelIds(this@LiveTvActivity)
                if (favIds.isEmpty()) {
                    emptyList()
                } else {
                    val all = XtreamApi.getLiveStreams(dns, user, pass, null)
                    val byId = all.associateBy { it.streamId }
                    favIds.mapNotNull { byId[it] }
                }
            } else {
                XtreamApi.getLiveStreams(dns, user, pass, categoryId)
            }
            binding.progressBar.visibility = View.GONE
            applySearch()
            binding.rvChannels.scrollToPosition(0)
            currentCategoryChannels.firstOrNull()?.let { loadEpgForChannel(it) }
        }
    }

    private fun applySearch() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        val filtered = if (query.isBlank()) {
            currentCategoryChannels
        } else {
            currentCategoryChannels.filter { it.name.lowercase().contains(query) }
        }
        channelAdapter.submitList(filtered)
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
                if (nextPos < 0 || nextPos >= itemCount) {
                    return focused
                }

                val nextView = findViewByPosition(nextPos)
                if (nextView != null) {
                    return nextView
                }

                scrollToPosition(nextPos)
                recyclerView.post {
                    findViewByPosition(nextPos)?.requestFocus()
                }
                return focused
            }
            return super.onInterceptFocusSearch(focused, direction)
        }
    }

    companion object {
        private const val CAT_FAV_CHANNELS = "__FAV_CHANNELS__"
        const val EXTRA_KIDS_ONLY = "kids_only"
        const val EXTRA_SPORTS_ONLY = "sports_only"
    }
}
