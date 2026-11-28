package com.notahtv.online.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.data.model.CategoryItem
import com.notahtv.online.data.model.EpisodeItem
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.databinding.ItemCategoryBinding
import com.notahtv.online.databinding.ItemChannelBinding
import com.notahtv.online.databinding.ItemEpisodeBinding
import com.notahtv.online.databinding.ItemPosterBinding

class CategoryAdapter(
    private val onSelect: (CategoryItem) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.VH>() {

    private var items: List<CategoryItem> = emptyList()
    private var selectedId: String = ""

    fun submitList(newItems: List<CategoryItem>, currentSelectedId: String = "") {
        items = newItems
        selectedId = currentSelectedId
        notifyDataSetChanged()
    }

    inner class VH(val binding: ItemCategoryBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemCategoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.tvCategoryName.text = item.categoryName
        holder.binding.tvCategoryName.isSelected = item.categoryId == selectedId
        holder.binding.root.setOnClickListener {
            selectedId = item.categoryId
            notifyDataSetChanged()
            onSelect(item)
        }
    }

    override fun getItemCount(): Int = items.size
}

class ChannelAdapter(
    private val onFocus: ((LiveStreamItem) -> Unit)? = null,
    private val onClick: (LiveStreamItem, Int) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.VH>() {
constructor(onClick: (LiveStreamItem, Int) -> Unit) : this(null, onClick)
    private var items: List<LiveStreamItem> = emptyList()

    fun submitList(newItems: List<LiveStreamItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun currentItems(): List<LiveStreamItem> = items

    inner class VH(val binding: ItemChannelBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemChannelBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.tvChannelName.text = item.name
        Glide.with(holder.itemView.context)
            .load(item.streamIcon)
            .placeholder(R.drawable.logo_notah)
            .error(R.drawable.logo_notah)
            .into(holder.binding.ivChannelLogo)

        holder.binding.root.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) onFocus?.invoke(item)
        }

        holder.binding.root.setOnClickListener {
            onFocus?.invoke(item)
            onClick(item, position)
        }
    }

    override fun getItemCount(): Int = items.size
}

data class PosterCardItem(
    val id: Int,
    val title: String,
    val imageUrl: String?,
    val extension: String? = null,
    val plot: String? = null
)

class PosterAdapter(
    private val onClick: (PosterCardItem) -> Unit
) : RecyclerView.Adapter<PosterAdapter.VH>() {

    private var items: List<PosterCardItem> = emptyList()

    fun submitList(newItems: List<PosterCardItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    inner class VH(val binding: ItemPosterBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemPosterBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.tvTitle.text = item.title
        Glide.with(holder.itemView.context)
            .load(item.imageUrl)
            .placeholder(R.drawable.logo_notah)
            .error(R.drawable.logo_notah)
            .centerCrop()
            .into(holder.binding.ivPoster)

        holder.binding.root.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size
}

class EpisodeAdapter(
    private val onClick: (EpisodeItem) -> Unit
) : RecyclerView.Adapter<EpisodeAdapter.VH>() {

    private var items: List<EpisodeItem> = emptyList()

    fun submitList(newItems: List<EpisodeItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    inner class VH(val binding: ItemEpisodeBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemEpisodeBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.tvEpisodeTag.text = "T${item.season} • E${item.episodeNum}"
        holder.binding.tvEpisodeTitle.text = item.title.ifBlank { "Episódio ${item.episodeNum}" }
        holder.binding.root.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size
}
