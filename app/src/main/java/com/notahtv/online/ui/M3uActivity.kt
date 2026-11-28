package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.notahtv.online.data.M3uEntry
import com.notahtv.online.data.M3uParser
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.model.CategoryItem
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.databinding.ActivityLiveTvBinding
import com.notahtv.online.ui.adapter.CategoryAdapter
import com.notahtv.online.ui.adapter.ChannelAdapter
import kotlinx.coroutines.launch

class M3uActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLiveTvBinding
    private lateinit var session: SessionManager
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var allEntries: List<M3uEntry> = emptyList()
    private var visibleEntries: List<M3uEntry> = emptyList()
    private var selectedGroup: String = ""
    private var kidsOnly: Boolean = false
    private var keywords: List<String> = emptyList()

    private val kidsKeywords = listOf(
        "kids", "infantil", "desenho", "desenhos", "animacao", "animação",
        "disney", "cartoon", "nick", "gloob", "anime"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLiveTvBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        kidsOnly = intent.getBooleanExtra(EXTRA_KIDS_ONLY, false)
        keywords = intent.getStringArrayListExtra(EXTRA_KEYWORDS) ?: emptyList()

        binding.epgPanel.visibility = View.GONE
        binding.btnBack.setOnClickListener { finish() }

        categoryAdapter = CategoryAdapter { category ->
            selectedGroup = category.categoryId
            applyFilter()
        }

        channelAdapter = ChannelAdapter { _, position ->
            if (position !in visibleEntries.indices) return@ChannelAdapter
            val chosen = visibleEntries[position]
            val urls = ArrayList(visibleEntries.map { it.url })
            val titles = ArrayList(visibleEntries.map { it.title })

            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, chosen.url)
                putExtra(PlayerActivity.EXTRA_TITLE, chosen.title)
                putExtra(PlayerActivity.EXTRA_IS_LIVE, true)
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_URLS, urls)
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_TITLES, titles)
                putExtra(PlayerActivity.EXTRA_PLAYLIST_INDEX, position)
            })
        }

        binding.rvCategories.layoutManager = LinearLayoutManager(this)
        binding.rvCategories.adapter = categoryAdapter

        binding.rvChannels.layoutManager = LinearLayoutManager(this)
        binding.rvChannels.adapter = channelAdapter

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { applyFilter() }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadM3u()
    }

    private fun isKids(text: String): Boolean {
        val low = text.lowercase()
        return kidsKeywords.any { low.contains(it) }
    }

    private fun matchesKeywords(text: String): Boolean {
        if (keywords.isEmpty()) return true
        val low = text.lowercase()
        return keywords.any { low.contains(it) }
    }

    private fun loadM3u() {
        val m3uUrl = session.getM3uUrl().orEmpty()
        if (m3uUrl.isBlank()) {
            Toast.makeText(this, "Nenhuma lista M3U configurada.", Toast.LENGTH_LONG).show()
            return
        }

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val raw = M3uParser.fetchAndParse(m3uUrl)
            allEntries = raw.filter { entry ->
                val okKids = !kidsOnly || isKids(entry.group) || isKids(entry.title)
                val okKw = matchesKeywords(entry.group) || matchesKeywords(entry.title)
                okKids && okKw
            }

            binding.progressBar.visibility = View.GONE
            if (allEntries.isEmpty()) {
                Toast.makeText(this@M3uActivity, "Nenhum item encontrado nesta lista M3U.", Toast.LENGTH_LONG).show()
                return@launch
            }

            val groups = allEntries.map { it.group }.distinct().sorted()
            val catItems = listOf(CategoryItem("", "Todos (${allEntries.size})")) +
                groups.map { CategoryItem(it, it) }
            categoryAdapter.submitList(catItems, "")
            applyFilter()
        }
    }

    private fun applyFilter() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        visibleEntries = allEntries.filter { e ->
            val matchGroup = selectedGroup.isBlank() || e.group == selectedGroup
            val matchQuery = query.isBlank() || e.title.lowercase().contains(query)
            matchGroup && matchQuery
        }

        val mapped = visibleEntries.mapIndexed { idx, e ->
            LiveStreamItem(idx, e.title, e.logo, e.group)
        }
        channelAdapter.submitList(mapped)
    }

    companion object {
        const val EXTRA_SCREEN_TITLE = "screen_title"
        const val EXTRA_KIDS_ONLY = "kids_only"
        const val EXTRA_KEYWORDS = "keywords"
    }
}
