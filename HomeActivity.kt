package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.notahtv.online.R
import com.notahtv.online.config.DnsConfig
import com.notahtv.online.data.CatalogCache
import com.notahtv.online.data.DeviceIdentity
import com.notahtv.online.data.M3uParser
import com.notahtv.online.data.PanelApi
import com.notahtv.online.data.RemotePlaylist
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.WatchHistoryItem
import com.notahtv.online.data.WatchHistoryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.databinding.ActivityHomeBinding
import com.notahtv.online.databinding.ItemCineLiveBinding
import com.notahtv.online.databinding.ItemRecentPosterBinding
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CineMediaItem(
    val id: Int,
    val title: String,
    val imageUrl: String,
    val isSeries: Boolean,
    val extension: String? = "mp4",
    val plot: String? = null
)

class HomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHomeBinding
    private lateinit var session: SessionManager

    private lateinit var continueAdapter: ContinueRowAdapter
    private lateinit var moviesAdapter: PosterRowAdapter
    private lateinit var seriesAdapter: PosterRowAdapter
    private lateinit var animeAdapter: PosterRowAdapter
    private lateinit var liveAdapter: LiveRowAdapter

    private var heroPool: List<CineMediaItem> = emptyList()
    private var heroOffset: Int = 0
    private var currentLeftHero: CineMediaItem? = null
    private var currentRightHero: CineMediaItem? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            binding.tvClock.text = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())
            uiHandler.postDelayed(this, 30_000)
        }
    }
    private val dualHeroRunnable = object : Runnable {
        override fun run() {
            if (heroPool.size >= 2) {
                heroOffset = (heroOffset + 2) % heroPool.size
                renderDualHero()
            }
            uiHandler.postDelayed(this, 6500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        session = SessionManager(this)
        if (!session.isLoggedIn()) {
            goToLogin()
            return
        }

        if (session.isM3uMode()) {
            val extracted = M3uParser.extractXtreamCredentials(session.getM3uUrl().orEmpty())
            if (extracted != null) {
                session.saveXtreamSession(
                    dns = extracted.dns,
                    username = extracted.username,
                    password = extracted.password,
                    expDateUnix = "",
                    status = "Active",
                    playlistName = session.getPlaylistName()
                )
            }
        }

        applyRemoteBranding()
        updateHeaderInfo()
        binding.tabHome.isSelected = true

        FocusAnimator.attach(
            binding.tabHome, binding.tabLive, binding.tabMovies, binding.tabSeries,
            binding.tabKids, binding.tabAnime, binding.tabSports, binding.tabContinue,
            binding.heroLeftCard, binding.heroRightCard,
            binding.btnStreamNetflix, binding.btnStreamPrime, binding.btnStreamDisney,
            binding.btnStreamMax, binding.btnStreamGloboplay, binding.btnStreamApple,
            binding.btnQuickSports, binding.btnSwitchList, binding.btnLogout,
            scale = 1.04f
        )

        setupRecyclerRows()
        setupNavigationClicks()

        binding.tabHome.requestFocus()
        loadCinemaFeed()
    }

    override fun onResume() {
        super.onResume()
        refreshContinueWatchingRow()
    }

    override fun onStart() {
        super.onStart()
        uiHandler.post(clockRunnable)
        uiHandler.postDelayed(dualHeroRunnable, 6500)
    }

    override fun onStop() {
        super.onStop()
        uiHandler.removeCallbacks(clockRunnable)
        uiHandler.removeCallbacks(dualHeroRunnable)
    }

    private fun setupRecyclerRows() {
        continueAdapter = ContinueRowAdapter { item ->
            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, item.url)
                putExtra(PlayerActivity.EXTRA_TITLE, item.title)
                putExtra(PlayerActivity.EXTRA_POSTER, item.posterUrl)
                putExtra(PlayerActivity.EXTRA_IS_LIVE, item.isLive)
                putExtra(PlayerActivity.EXTRA_RESUME_MS, item.positionMs)
            })
        }
        binding.rvHomeContinue.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvHomeContinue.adapter = continueAdapter

        moviesAdapter = PosterRowAdapter { openMedia(it) }
        binding.rvTopMovies.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvTopMovies.adapter = moviesAdapter

        seriesAdapter = PosterRowAdapter { openMedia(it) }
        binding.rvTopSeries.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvTopSeries.adapter = seriesAdapter

        animeAdapter = PosterRowAdapter { openMedia(it) }
        binding.rvTopAnime.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvTopAnime.adapter = animeAdapter

        liveAdapter = LiveRowAdapter { ch, list, pos ->
            val dns = session.getDns().orEmpty()
            val user = session.getUsername().orEmpty()
            val pass = session.getPassword().orEmpty()
            val urls = ArrayList(list.map { XtreamApi.buildLiveStreamUrl(dns, user, pass, it.streamId) })
            val titles = ArrayList(list.map { it.name })
            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, urls[pos])
                putExtra(PlayerActivity.EXTRA_TITLE, ch.name)
                putExtra(PlayerActivity.EXTRA_POSTER, ch.streamIcon.orEmpty())
                putExtra(PlayerActivity.EXTRA_IS_LIVE, true)
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_URLS, urls)
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_TITLES, titles)
                putExtra(PlayerActivity.EXTRA_PLAYLIST_INDEX, pos)
            })
        }
        binding.rvHomeLive.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvHomeLive.adapter = liveAdapter
    }

    private fun setupNavigationClicks() {
        binding.tabHome.setOnClickListener { binding.scrollHome.smoothScrollTo(0, 0) }
        binding.tabLive.setOnClickListener {
            if (session.isM3uMode()) openM3u("TV AO VIVO", null, false)
            else startActivity(Intent(this, LiveTvActivity::class.java))
        }
        binding.tabMovies.setOnClickListener {
            if (session.isM3uMode()) openM3u("FILMES", arrayListOf("filme", "vod"), false)
            else startActivity(Intent(this, VodActivity::class.java))
        }
        binding.tabSeries.setOnClickListener {
            if (session.isM3uMode()) openM3u("SÉRIES", arrayListOf("serie", "série"), false)
            else startActivity(Intent(this, SeriesActivity::class.java))
        }
        binding.tabKids.setOnClickListener {
            if (session.isM3uMode()) openM3u("ÁREA KIDS", null, true)
            else startActivity(Intent(this, KidsHubActivity::class.java))
        }
        binding.tabAnime.setOnClickListener {
            openStreamingVod(
                name = "ANIMES & TOKUSATSU",
                accentHex = "#FF6B1A",
                keywords = arrayListOf(
                    "anime", "animes", "tokusatsu", "tokusatsus",
                    "kamen rider", "super sentai", "ultraman", "power rangers",
                    "jaspion", "jiraiya", "changeman", "jiban", "metal hero"
                ),
                strictOnly = true
            )
        }
        binding.tabSports.setOnClickListener {
            startActivity(Intent(this, SportsActivity::class.java))
        }
        binding.tabContinue.setOnClickListener {
            startActivity(Intent(this, ContinueWatchingActivity::class.java))
        }

        binding.heroLeftCard.setOnClickListener { currentLeftHero?.let { openMedia(it) } }
        binding.heroRightCard.setOnClickListener { currentRightHero?.let { openMedia(it) } }

        binding.btnStreamNetflix.setOnClickListener { openStreamingVod("NETFLIX", "#E50914", arrayListOf("netflix")) }
        binding.btnStreamPrime.setOnClickListener { openStreamingVod("PRIME VIDEO", "#00A8E1", arrayListOf("prime", "amazon")) }
        binding.btnStreamDisney.setOnClickListener { openStreamingVod("DISNEY+", "#3B82F6", arrayListOf("disney", "star+", "star plus")) }
        binding.btnStreamMax.setOnClickListener { openStreamingVod("MAX / HBO", "#9B6DFF", arrayListOf("max", "hbo")) }
        binding.btnStreamGloboplay.setOnClickListener { openStreamingVod("GLOBOPLAY", "#FF5722", arrayListOf("globoplay", "globo")) }
        binding.btnStreamApple.setOnClickListener { openStreamingVod("APPLE TV+", "#D1D5DB", arrayListOf("apple", "paramount")) }
        binding.btnQuickSports.setOnClickListener { startActivity(Intent(this, SportsActivity::class.java)) }

        binding.btnSwitchList.setOnClickListener { openMultiListSwitcher() }
        binding.btnLogout.setOnClickListener {
            CatalogCache.clear()
            session.clear()
            goToLogin()
        }
    }

    private fun refreshContinueWatchingRow() {
        val list = WatchHistoryManager.getHistory(this)
        if (list.isEmpty()) {
            binding.sectionContinue.visibility = View.GONE
        } else {
            binding.sectionContinue.visibility = View.VISIBLE
            continueAdapter.submitList(list)
        }
    }

    private fun loadCinemaFeed() {
        if (session.isM3uMode()) return
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        lifecycleScope.launch {
            val vodCatsDef = async { XtreamApi.getVodCategories(dns, user, pass) }
            val seriesCatsDef = async { XtreamApi.getSeriesCategories(dns, user, pass) }
            val liveCatsDef = async { XtreamApi.getLiveCategories(dns, user, pass) }

            val vodCats = vodCatsDef.await()
            val seriesCats = seriesCatsDef.await()
            val liveCats = liveCatsDef.await()

            val topVodCat = vodCats.firstOrNull {
                val n = it.categoryName.lowercase()
                n.contains("lanç") || n.contains("lanc") || n.contains("novidad") || n.contains("2026") || n.contains("2025")
            } ?: vodCats.firstOrNull()

            val topSeriesCat = seriesCats.firstOrNull {
                val n = it.categoryName.lowercase()
                n.contains("lanç") || n.contains("lanc") || n.contains("netflix") || n.contains("novidad")
            } ?: seriesCats.firstOrNull()

            val animeCat = seriesCats.firstOrNull {
                val n = it.categoryName.lowercase()
                (n.contains("anime") || n.contains("tokusatsu")) && !n.contains("dorama")
            }

            val featuredLiveCat = liveCats.firstOrNull {
                val n = it.categoryName.lowercase()
                n.contains("abert") || n.contains("esport") || n.contains("filme") || n.contains("hd")
            } ?: liveCats.firstOrNull()

            val moviesDef = async { topVodCat?.let { XtreamApi.getVodStreams(dns, user, pass, it.categoryId) } ?: emptyList() }
            val seriesDef = async { topSeriesCat?.let { XtreamApi.getSeries(dns, user, pass, it.categoryId) } ?: emptyList() }
            val animeDef = async { animeCat?.let { XtreamApi.getSeries(dns, user, pass, it.categoryId) } ?: emptyList() }
            val liveDef = async { featuredLiveCat?.let { XtreamApi.getLiveStreams(dns, user, pass, it.categoryId) } ?: emptyList() }

            val topMovies = moviesDef.await()
                .sortedByDescending { it.streamId }
                .take(15)
                .map { CineMediaItem(it.streamId, it.name, it.streamIcon.orEmpty(), false, it.containerExtension) }

            val topSeries = seriesDef.await()
                .sortedByDescending { it.seriesId }
                .take(15)
                .map { CineMediaItem(it.seriesId, it.name, it.cover.orEmpty(), true, plot = it.plot) }

            val topAnime = animeDef.await()
                .sortedByDescending { it.seriesId }
                .take(12)
                .map { CineMediaItem(it.seriesId, it.name, it.cover.orEmpty(), true, plot = it.plot) }

            val topLive = liveDef.await().take(15)

            moviesAdapter.submitList(topMovies)
            seriesAdapter.submitList(topSeries)
            liveAdapter.submitList(topLive)

            if (topAnime.isNotEmpty()) {
                binding.sectionAnime.visibility = View.VISIBLE
                animeAdapter.submitList(topAnime)
            }

            // Monta pool dos 2 banners widescreen intercalando filmes e séries
            val pool = ArrayList<CineMediaItem>()
            val mWithImg = topMovies.filter { it.imageUrl.isNotBlank() }
            val sWithImg = topSeries.filter { it.imageUrl.isNotBlank() }
            val max = maxOf(mWithImg.size, sWithImg.size)
            for (i in 0 until max) {
                if (i < mWithImg.size) pool.add(mWithImg[i])
                if (i < sWithImg.size) pool.add(sWithImg[i])
            }
            heroPool = pool
            heroOffset = 0
            renderDualHero()
        }
    }

    private fun renderDualHero() {
        if (heroPool.isEmpty()) return
        val left = heroPool[heroOffset % heroPool.size]
        val right = heroPool[(heroOffset + 1) % heroPool.size]

        currentLeftHero = left
        currentRightHero = right

        binding.tvHeroLeftBadge.text = if (left.isSeries) "SÉRIE EM DESTAQUE" else "FILME EM DESTAQUE"
        binding.tvHeroLeftTitle.text = left.title
        Glide.with(this)
            .load(left.imageUrl)
            .transition(DrawableTransitionOptions.withCrossFade(500))
            .centerCrop()
            .into(binding.ivHeroLeft)

        binding.tvHeroRightBadge.text = if (right.isSeries) "SÉRIE RECENTE" else "FILME RECENTE"
        binding.tvHeroRightTitle.text = right.title
        Glide.with(this)
            .load(right.imageUrl)
            .transition(DrawableTransitionOptions.withCrossFade(500))
            .centerCrop()
            .into(binding.ivHeroRight)
    }

    private fun openMedia(item: CineMediaItem) {
        val dns = session.getDns().orEmpty()
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        if (item.isSeries) {
            startActivity(Intent(this, SeriesDetailActivity::class.java).apply {
                putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, item.id)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_TITLE, item.title)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_COVER, item.imageUrl)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_PLOT, item.plot)
            })
        } else {
            val url = XtreamApi.buildVodStreamUrl(dns, user, pass, item.id, item.extension)
            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, url)
                putExtra(PlayerActivity.EXTRA_TITLE, item.title)
                putExtra(PlayerActivity.EXTRA_POSTER, item.imageUrl)
                putExtra(PlayerActivity.EXTRA_IS_LIVE, false)
            })
        }
    }

    private fun openStreamingVod(
        name: String,
        accentHex: String,
        keywords: ArrayList<String>,
        strictOnly: Boolean = false
    ) {
        if (session.isM3uMode()) {
            openM3u(name, keywords, false)
            return
        }
        startActivity(Intent(this, StreamingHubActivity::class.java).apply {
            putExtra(StreamingHubActivity.EXTRA_PLATFORM_NAME, name)
            putExtra(StreamingHubActivity.EXTRA_ACCENT_COLOR, accentHex)
            putStringArrayListExtra(StreamingHubActivity.EXTRA_KEYWORDS, keywords)
            putExtra(StreamingHubActivity.EXTRA_STRICT_ONLY, strictOnly)
        })
    }

    private fun openM3u(title: String, keywords: ArrayList<String>?, kidsOnly: Boolean) {
        startActivity(Intent(this, M3uActivity::class.java).apply {
            putExtra(M3uActivity.EXTRA_SCREEN_TITLE, title)
            putExtra(M3uActivity.EXTRA_KIDS_ONLY, kidsOnly)
            if (keywords != null) putStringArrayListExtra(M3uActivity.EXTRA_KEYWORDS, keywords)
        })
    }

    private fun applyRemoteBranding() {
        val cfg = DnsConfig.cachedConfig
        if (cfg.logoUrl.isNotBlank()) {
            Glide.with(this)
                .load(cfg.logoUrl)
                .placeholder(R.drawable.logo_notah)
                .error(R.drawable.logo_notah)
                .into(binding.ivHomeLogo)
        }
        if (cfg.backgroundUrl.isNotBlank()) {
            Glide.with(this).load(cfg.backgroundUrl).centerCrop().into(binding.ivHomeBackground)
        }
    }

    private fun updateHeaderInfo() {
        val listName = session.getPlaylistName()
        val mac = DeviceIdentity.getMac(this)
        binding.tvAccountInfo.text = "$listName  •  MAC: $mac"
    }

    private fun openMultiListSwitcher() {
        val mac = DeviceIdentity.getMac(this)
        Toast.makeText(this, "Buscando listas do MAC...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val resp = PanelApi.fetchPlaylistsByMac(mac)
            val list = if (resp.ok && resp.playlists.isNotEmpty()) {
                session.savePlaylistsCache(resp.playlists)
                resp.playlists
            } else {
                session.getPlaylistsCache()
            }
            if (list.isEmpty()) {
                Toast.makeText(this@HomeActivity, "Nenhuma lista vinculada ao MAC $mac.", Toast.LENGTH_LONG).show()
                return@launch
            }
            val names = list.map { "${it.nomeLista} (${it.tipo})" }.toTypedArray()
            AlertDialog.Builder(this@HomeActivity)
                .setTitle("Multi-listas (MAC: $mac)")
                .setItems(names) { _, which -> switchToPlaylist(list[which]) }
                .show()
        }
    }

    private fun switchToPlaylist(pl: RemotePlaylist) {
        CatalogCache.clear()
        if (pl.tipo.equals("M3U", ignoreCase = true) && pl.m3uUrl.isNotBlank()) {
            val extracted = M3uParser.extractXtreamCredentials(pl.m3uUrl)
            if (extracted != null) loginXtreamAndReload(extracted.username, extracted.password, extracted.dns, pl.nomeLista)
            else {
                session.saveM3uSession(pl.m3uUrl, pl.nomeLista)
                updateHeaderInfo()
            }
            return
        }
        loginXtreamAndReload(pl.usuario, pl.senha, pl.dns, pl.nomeLista)
    }

    private fun loginXtreamAndReload(user: String, pass: String, dns: String, name: String) {
        lifecycleScope.launch {
            val res = XtreamApi.loginWithFailover(user, pass, dns)
            if (res.success) {
                val info = res.authResponse?.userInfo
                session.saveXtreamSession(res.activeDns, user, pass, info?.expDate, info?.status, name)
                updateHeaderInfo()
                loadCinemaFeed()
                Toast.makeText(this@HomeActivity, "Lista ativada: $name", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@HomeActivity, res.errorMessage, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun goToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    private class PosterRowAdapter(
        private val onClick: (CineMediaItem) -> Unit
    ) : RecyclerView.Adapter<PosterRowAdapter.VH>() {
        private var items: List<CineMediaItem> = emptyList()
        fun submitList(list: List<CineMediaItem>) { items = list; notifyDataSetChanged() }
        inner class VH(val binding: ItemRecentPosterBinding) : RecyclerView.ViewHolder(binding.root)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemRecentPosterBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.binding.tvRecentTitle.text = item.title
            Glide.with(holder.itemView.context)
                .load(item.imageUrl)
                .placeholder(R.drawable.logo_notah)
                .error(R.drawable.logo_notah)
                .centerCrop()
                .into(holder.binding.ivRecentPoster)
            holder.binding.root.setOnClickListener { onClick(item) }
        }
        override fun getItemCount() = items.size
    }

    private class ContinueRowAdapter(
        private val onClick: (WatchHistoryItem) -> Unit
    ) : RecyclerView.Adapter<ContinueRowAdapter.VH>() {
        private var items: List<WatchHistoryItem> = emptyList()
        fun submitList(list: List<WatchHistoryItem>) { items = list; notifyDataSetChanged() }
        inner class VH(val binding: ItemRecentPosterBinding) : RecyclerView.ViewHolder(binding.root)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemRecentPosterBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.binding.tvRecentTitle.text = item.title
            Glide.with(holder.itemView.context)
                .load(item.posterUrl)
                .placeholder(R.drawable.logo_notah)
                .error(R.drawable.logo_notah)
                .centerCrop()
                .into(holder.binding.ivRecentPoster)
            holder.binding.root.setOnClickListener { onClick(item) }
        }
        override fun getItemCount() = items.size
    }

    private class LiveRowAdapter(
        private val onClick: (LiveStreamItem, List<LiveStreamItem>, Int) -> Unit
    ) : RecyclerView.Adapter<LiveRowAdapter.VH>() {
        private var items: List<LiveStreamItem> = emptyList()
        fun submitList(list: List<LiveStreamItem>) { items = list; notifyDataSetChanged() }
        inner class VH(val binding: ItemCineLiveBinding) : RecyclerView.ViewHolder(binding.root)
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemCineLiveBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.binding.tvLiveTitle.text = item.name
            Glide.with(holder.itemView.context)
                .load(item.streamIcon)
                .placeholder(R.drawable.logo_notah)
                .error(R.drawable.logo_notah)
                .fitCenter()
                .into(holder.binding.ivLiveThumb)
            holder.binding.root.setOnClickListener { onClick(item, items, position) }
        }
        override fun getItemCount() = items.size
    }
}
