package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.notahtv.online.R
import com.notahtv.online.data.NativeSportMatch
import com.notahtv.online.data.SportsApi
import com.notahtv.online.databinding.ActivitySportsBinding
import com.notahtv.online.databinding.ItemSportBinding
import kotlinx.coroutines.launch

class SportsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySportsBinding
    private lateinit var adapter: SportsAdapter

    private var allMatches: List<NativeSportMatch> = emptyList()
    private var selectedKey: String = "ALL"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySportsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val filterButtons = listOf(
            binding.btnLeagueAll to "ALL",
            binding.btnLeagueBr to "BRASILEIRAO",
            binding.btnLeagueCopaBr to "COPA_BR",
            binding.btnLeagueLib to "LIBERTADORES",
            binding.btnLeagueUcl to "CHAMPIONS",
            binding.btnLeagueEuropa to "EUROPA",
            binding.btnLeagueNba to "NBA"
        )

        FocusAnimator.attach(
            binding.btnBack, binding.btnOpenSportsChannels, binding.btnReload,
            binding.btnLeagueAll, binding.btnLeagueBr, binding.btnLeagueCopaBr,
            binding.btnLeagueLib, binding.btnLeagueUcl, binding.btnLeagueEuropa, binding.btnLeagueNba,
            scale = 1.05f
        )

        binding.btnBack.setOnClickListener { finish() }
        binding.btnReload.setOnClickListener { loadMatches() }
        binding.btnOpenSportsChannels.setOnClickListener { openSportsChannels() }

        filterButtons.forEach { (btn, key) ->
            btn.setOnClickListener {
                selectedKey = key
                filterButtons.forEach { (b, k) ->
                    b.setBackgroundResource(if (k == selectedKey) R.drawable.bg_focusable_button else R.drawable.bg_glass_pill)
                }
                renderMatches()
            }
        }

        adapter = SportsAdapter { openSportsChannels() }
        binding.rvSports.layoutManager = LinearLayoutManager(this)
        binding.rvSports.adapter = adapter

        binding.btnLeagueAll.requestFocus()
        loadMatches()
    }

    private fun openSportsChannels() {
        startActivity(Intent(this, LiveTvActivity::class.java).apply {
            putExtra(LiveTvActivity.EXTRA_SPORTS_ONLY, true)
        })
    }

    private fun loadMatches() {
        binding.progressBar.visibility = View.VISIBLE
        binding.tvEmpty.visibility = View.GONE

        lifecycleScope.launch {
            allMatches = SportsApi.fetchAllTodayMatches()
            binding.progressBar.visibility = View.GONE
            renderMatches()
        }
    }

    private fun renderMatches() {
        val filtered = if (selectedKey == "ALL") {
            allMatches
        } else {
            allMatches.filter { it.leagueKey == selectedKey }
        }
        adapter.submitList(filtered)
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private class SportsAdapter(
        private val onClick: (NativeSportMatch) -> Unit
    ) : RecyclerView.Adapter<SportsAdapter.VH>() {

        private var items: List<NativeSportMatch> = emptyList()

        fun submitList(list: List<NativeSportMatch>) {
            items = list
            notifyDataSetChanged()
        }

        inner class VH(val binding: ItemSportBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemSportBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val m = items[position]
            holder.binding.tvMatchTitle.text = "${m.homeTeam}  x  ${m.awayTeam}"
            holder.binding.tvMatchLeague.text = "${m.leagueName}  •  ${m.statusText}"
            holder.binding.tvMatchScore.text = if (m.homeScore.isNotBlank() && m.awayScore.isNotBlank()) {
                "${m.homeScore} - ${m.awayScore}"
            } else {
                m.kickoffTimeBr.ifBlank { "HOJE" }
            }
            holder.binding.root.setOnClickListener { onClick(m) }
        }

        override fun getItemCount(): Int = items.size
    }
}
