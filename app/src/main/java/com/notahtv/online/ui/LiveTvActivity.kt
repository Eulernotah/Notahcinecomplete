package com.notahtv.online.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.AppSettingsManager
import com.notahtv.online.data.SessionManager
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

    private var currentCategoryChannels: List<LiveStreamItem> = emptyList()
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

    private fun loadEpgForChannel(channel: LiveStreamItem) {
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
                val safeFirst = categories.firstOrNull {
                    !AppSettingsManager.isParentalEnabled(this@LiveTvActivity) || !AppSettingsManager.isAdultCategory(it.categoryName)
                } ?: categories[0]
                categoryAdapter.submitList(categories, safeFirst.categoryId)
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
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            currentCategoryChannels = XtreamApi.getLiveStreams(dns, user, pass, categoryId)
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
        const val EXTRA_KIDS_ONLY = "kids_only"
        const val EXTRA_SPORTS_ONLY = "sports_only"
    }
}
