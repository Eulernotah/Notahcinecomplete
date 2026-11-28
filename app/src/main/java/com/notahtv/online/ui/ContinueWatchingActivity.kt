package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.WatchHistoryItem
import com.notahtv.online.data.WatchHistoryManager
import com.notahtv.online.databinding.ActivityContinueWatchingBinding
import com.notahtv.online.databinding.ItemContinueWatchingBinding
import java.util.concurrent.TimeUnit

class ContinueWatchingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityContinueWatchingBinding
    private lateinit var adapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityContinueWatchingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        FocusAnimator.attach(binding.btnBack, binding.btnClearHistory, scale = 1.05f)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnClearHistory.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Limpar Histórico")
                .setMessage("Deseja apagar todo o histórico de Continuar Assistindo?")
                .setPositiveButton("Limpar") { _, _ ->
                    WatchHistoryManager.clearAll(this)
                    refreshHistory()
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        adapter = HistoryAdapter { item ->
            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, item.url)
                putExtra(PlayerActivity.EXTRA_TITLE, item.title)
                putExtra(PlayerActivity.EXTRA_POSTER, item.posterUrl)
                putExtra(PlayerActivity.EXTRA_IS_LIVE, item.isLive)
                putExtra(PlayerActivity.EXTRA_RESUME_MS, item.positionMs)
            })
        }

        binding.rvHistory.layoutManager = GridLayoutManager(this, 5)
        binding.rvHistory.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        refreshHistory()
    }

    private fun refreshHistory() {
        val list = WatchHistoryManager.getHistory(this)
        adapter.submitList(list)
        binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private class HistoryAdapter(
        private val onClick: (WatchHistoryItem) -> Unit
    ) : RecyclerView.Adapter<HistoryAdapter.VH>() {

        private var items: List<WatchHistoryItem> = emptyList()

        fun submitList(list: List<WatchHistoryItem>) {
            items = list
            notifyDataSetChanged()
        }

        inner class VH(val binding: ItemContinueWatchingBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemContinueWatchingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.binding.tvTitle.text = item.title

            Glide.with(holder.itemView.context)
                .load(item.posterUrl)
                .placeholder(R.drawable.logo_notah)
                .error(R.drawable.logo_notah)
                .centerCrop()
                .into(holder.binding.ivPoster)

            if (item.isLive) {
                holder.binding.pbWatched.progress = 100
                holder.binding.tvResumeInfo.text = "AO VIVO • Retomar canal"
            } else if (item.durationMs > 0 && item.positionMs > 0) {
                val pct = ((item.positionMs * 100) / item.durationMs).toInt().coerceIn(1, 100)
                holder.binding.pbWatched.progress = pct
                holder.binding.tvResumeInfo.text = "Continuar de ${formatTime(item.positionMs)} ($pct%)"
            } else {
                holder.binding.pbWatched.progress = 0
                holder.binding.tvResumeInfo.text = "Assistir novamente"
            }

            holder.binding.root.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size

        private fun formatTime(ms: Long): String {
            val hours = TimeUnit.MILLISECONDS.toHours(ms)
            val mins = TimeUnit.MILLISECONDS.toMinutes(ms) % 60
            val secs = TimeUnit.MILLISECONDS.toSeconds(ms) % 60
            return if (hours > 0) String.format("%d:%02d:%02d", hours, mins, secs)
            else String.format("%02d:%02d", mins, secs)
        }
    }
}
