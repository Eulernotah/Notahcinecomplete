package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.notahtv.online.R
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.SeriesItem
import com.notahtv.online.databinding.ActivityMediaGridBinding
import com.notahtv.online.ui.adapter.CategoryAdapter
import com.notahtv.online.ui.adapter.PosterAdapter
import com.notahtv.online.ui.adapter.PosterCardItem
import kotlinx.coroutines.launch

class SeriesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMediaGridBinding
    private lateinit var session: SessionManager
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var posterAdapter: PosterAdapter

    private var currentSeries: List<SeriesItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMediaGridBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        binding.tvScreenTitle.text = getString(R.string.menu_series)
        binding.btnBack.setOnClickListener { finish() }

        categoryAdapter = CategoryAdapter { category ->
            loadCategorySeries(category.categoryId)
        }

        posterAdapter = PosterAdapter { item ->
            startActivity(Intent(this, SeriesDetailActivity::class.java).apply {
                putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, item.id)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_TITLE, item.title)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_COVER, item.imageUrl)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_PLOT, item.plot)
            })
        }

        binding.rvCategories.layoutManager = LinearLayoutManager(this)
        binding.rvCategories.adapter = categoryAdapter

        binding.rvMediaGrid.layoutManager = GridLayoutManager(this, 4)
        binding.rvMediaGrid.adapter = posterAdapter

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { applySearch() }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadCategories()
    }

    private fun loadCategories() {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val categories = XtreamApi.getSeriesCategories(dns, user, pass)
            if (categories.isNotEmpty()) {
                categoryAdapter.submitList(categories, categories[0].categoryId)
                loadCategorySeries(categories[0].categoryId)
            } else {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun loadCategorySeries(categoryId: String) {
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            currentSeries = XtreamApi.getSeries(dns, user, pass, categoryId)
            binding.progressBar.visibility = View.GONE
            applySearch()
        }
    }

    private fun applySearch() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        val filtered = currentSeries.filter {
            query.isBlank() || it.name.lowercase().contains(query)
        }.map {
            PosterCardItem(it.seriesId, it.name, it.cover, plot = it.plot)
        }
        posterAdapter.submitList(filtered)
    }
}
