package com.notahtv.online.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.notahtv.online.R
import com.notahtv.online.data.AppSettingsManager
import com.notahtv.online.data.SavedSeriesItem
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.UserLibraryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.SeriesItem
import com.notahtv.online.databinding.ActivityMediaGridBinding
import com.notahtv.online.ui.adapter.CategoryAdapter
import com.notahtv.online.ui.adapter.PosterAdapter
import com.notahtv.online.ui.adapter.PosterCardItem
import kotlinx.coroutines.launch

class SeriesActivity : AppCompatActivity() {

    companion object {
        private const val CAT_FAVORITES = "__FAVORITES__"
        private const val CAT_RECENTS = "__RECENTS__"
    }

    private lateinit var binding: ActivityMediaGridBinding
    private lateinit var session: SessionManager
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var posterAdapter: PosterAdapter

    private var currentCategoryId: String = ""
    private var currentSeries: List<SeriesItem> = emptyList()
    private var currentSavedCards: List<PosterCardItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMediaGridBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        binding.tvScreenTitle.text = getString(R.string.menu_series)
        binding.btnBack.setOnClickListener { finish() }

        categoryAdapter = CategoryAdapter { category ->
            if (AppSettingsManager.isParentalEnabled(this) && AppSettingsManager.isAdultCategory(category.categoryName)) {
                AppSettingsManager.promptParentalPin(this, "🔒 ${category.categoryName}") {
                    loadCategorySeries(category.categoryId)
                }
            } else {
                loadCategorySeries(category.categoryId)
            }
        }

        posterAdapter = PosterAdapter { item ->
            UserLibraryManager.addRecentSeries(
                this,
                SavedSeriesItem(item.id, item.title, item.imageUrl.orEmpty(), item.plot)
            )
            startActivity(Intent(this, SeriesDetailActivity::class.java).apply {
                putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, item.id)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_TITLE, item.title)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_COVER, item.imageUrl)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_PLOT, item.plot)
            })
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

    private fun loadCategories() {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val rawCategories = XtreamApi.getSeriesCategories(dns, user, pass)
            if (rawCategories.isNotEmpty()) {
                val favCat = rawCategories[0].copy(categoryId = CAT_FAVORITES, categoryName = "⭐ FAVORITOS")
                val recentCat = rawCategories[0].copy(categoryId = CAT_RECENTS, categoryName = "🕒 RECENTES")
                val allCategories = listOf(favCat, recentCat) + rawCategories

                val safeFirst = rawCategories.firstOrNull {
                    !AppSettingsManager.isParentalEnabled(this@SeriesActivity) || !AppSettingsManager.isAdultCategory(it.categoryName)
                } ?: rawCategories[0]
                categoryAdapter.submitList(allCategories, safeFirst.categoryId)
                loadCategorySeries(safeFirst.categoryId)
            } else {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun loadCategorySeries(categoryId: String) {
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
            currentSeries = XtreamApi.getSeries(dns, user, pass, categoryId)
            currentSavedCards = emptyList()
            binding.progressBar.visibility = View.GONE
            applySearch()
        }
    }

    private fun loadVirtualCategory(categoryId: String) {
        binding.progressBar.visibility = View.GONE
        val saved = if (categoryId == CAT_FAVORITES) {
            UserLibraryManager.getFavoriteSeries(this)
        } else {
            UserLibraryManager.getRecentSeries(this)
        }
        currentSeries = emptyList()
        currentSavedCards = saved.map {
            PosterCardItem(it.id, it.title, it.imageUrl, plot = it.plot)
        }
        applySearch()
    }

    private fun applySearch() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        val filtered = if (currentCategoryId == CAT_FAVORITES || currentCategoryId == CAT_RECENTS) {
            currentSavedCards.filter { query.isBlank() || it.title.lowercase().contains(query) }
        } else {
            currentSeries.filter {
                query.isBlank() || it.name.lowercase().contains(query)
            }.map {
                PosterCardItem(it.seriesId, it.name, it.cover, plot = it.plot)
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
