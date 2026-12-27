package com.notahtv.online.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.notahtv.online.R
import com.notahtv.online.config.DnsConfig
import com.notahtv.online.data.AppSettingsManager
import com.notahtv.online.data.AppUpdateManager
import com.notahtv.online.data.CatalogCache
import com.notahtv.online.data.DeviceIdentity
import com.notahtv.online.data.M3uParser
import com.notahtv.online.data.PanelApi
import com.notahtv.online.data.RemotePlaylist
import com.notahtv.online.data.SavedMovieItem
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.UserLibraryManager
import com.notahtv.online.data.WatchHistoryItem
import com.notahtv.online.data.WatchHistoryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.data.model.LiveStreamItem
import com.notahtv.online.databinding.ActivityHomeBinding
import com.notahtv.online.databinding.ItemCineLiveBinding
import com.notahtv.online.databinding.ItemRecentPosterBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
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

private data class HomeVodExtraInfo(
    val plot: String = "",
    val rating: String = "",
    val genre: String = "",
    val year: String = "",
    val duration: String = ""
)

private data class RemoteHomeSection(
    val title: String,
    val type: String,
    val keywords: List<String>
)

private data class RemotePopupConfig(
    val id: String,
    val active: Boolean,
    val title: String,
    val message: String,
    val imageUrl: String,
    val showOnce: Boolean
)

private data class RemoteUpdateConfig(
    val versionCode: Long,
    val versionName: String,
    val changelog: String,
    val apkUrl: String,
    val mandatory: Boolean
)

private data class RemoteHomeConfig(
    val showFeaturedLive: Boolean = false,
    val splitContinueWatching: Boolean = true,
    val sections: List<RemoteHomeSection> = defaultRemoteSections(),
    val popup: RemotePopupConfig? = null,
    val update: RemoteUpdateConfig? = null
)

private fun defaultRemoteSections(): List<RemoteHomeSection> = listOf(
    RemoteHomeSection(
        title = "Doramas Mais Assistidos",
        type = "series",
        keywords = listOf("dorama", "coreano", "k-drama", "asia")
    ),
    RemoteHomeSection(
        title = "Marvel & DC Mais Assistidos",
        type = "filmes",
        keywords = listOf("marvel", "vingadores", "homem-aranha", "batman", "superman", "liga da justica", "dc", "deadpool", "thor")
    ),
    RemoteHomeSection(
        title = "Comédias Mais Assistidas",
        type = "filmes",
        keywords = listOf("comedia", "comedy", "stand-up")
    )
)

class HomeActivity : AppCompatActivity() {

    companion object {
        private const val REMOTE_CONFIG_URL =
            "https://raw.githubusercontent.com/Eulernotah/Notahcinecomplete/main/config.json"
        private const val PREFS_POPUP = "notah_remote_popup_prefs"
    }

    private lateinit var binding: ActivityHomeBinding
    private lateinit var session: SessionManager

    private lateinit var continueAdapter: ContinueRowAdapter
    private lateinit var moviesAdapter: PosterRowAdapter
    private lateinit var seriesAdapter: PosterRowAdapter
    private lateinit var animeAdapter: PosterRowAdapter
    private lateinit var liveAdapter: LiveRowAdapter

    private var remoteConfig: RemoteHomeConfig = RemoteHomeConfig()
    private var dynamicSectionsContainer: LinearLayout? = null
    private var continueFilterBar: LinearLayout? = null
    private var activeContinueTab: String = "todos"
    private var fullContinueHistory: List<WatchHistoryItem> = emptyList()
    private var headerSearchBtn: TextView? = null
    private var headerConfigBtn: TextView? = null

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

        AppSettingsManager.syncToXtreamApi(this)
        applyRemoteBranding()
        updateHeaderInfo()
        attachSettingsHeaderButton()
        AppUpdateManager.checkForUpdate(this, silent = true)
        binding.tabHome.isSelected = true

        (binding.tabHome.parent as? ViewGroup)?.apply {
            clipChildren = false
            clipToPadding = false
            (parent as? ViewGroup)?.apply {
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
        }
        FocusAnimator.attach(
            binding.tabHome, binding.tabLatest, binding.tabLive, binding.tabMovies, binding.tabSeries,
            binding.tabKids, binding.tabAnime, binding.tabSports, binding.tabContinue,
            binding.heroLeftCard, binding.heroRightCard,
            binding.btnStreamNetflix, binding.btnStreamPrime, binding.btnStreamDisney,
            binding.btnStreamMax, binding.btnStreamGloboplay, binding.btnStreamApple,
            binding.btnQuickSports, binding.btnSwitchList, binding.btnLogout,
            scale = 1.05f
        )
        wireTopBarDpadNavigation()

        setupRecyclerRows()
        setupNavigationClicks()
        ensureDynamicContainers()

        binding.tabHome.requestFocus()
        loadRemoteConfigAndFeed()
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
            handleContinueItemClick(item)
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
            AppSettingsManager.openVideo(
                context = this,
                url = urls[pos],
                title = ch.name,
                posterUrl = ch.streamIcon.orEmpty(),
                isLive = true,
                playlistUrls = urls,
                playlistTitles = titles,
                playlistIndex = pos
            )
        }
        binding.rvHomeLive.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvHomeLive.adapter = liveAdapter
    }

    private fun handleContinueItemClick(item: WatchHistoryItem) {
        val seriesKey = WatchHistoryManager.extractSeriesKey(item.title, item.url, item.isLive)
        if (seriesKey != null) {
            val savedPool = UserLibraryManager.getRecentSeries(this) + UserLibraryManager.getFavoriteSeries(this)
            val matchedSeries = savedPool.firstOrNull {
                val t = it.title.trim().lowercase()
                t == seriesKey || t.contains(seriesKey) || seriesKey.contains(t)
            }
            if (matchedSeries != null) {
                val epLabel = WatchHistoryManager.formatDisplayTitle(item.title)
                showTvChoiceDialog(
                    title = "📺 ${matchedSeries.title}",
                    items = listOf(
                        "📂 Ver todos os episódios da série",
                        "▶ Continuar $epLabel"
                    ),
                    negativeLabel = "✕ Fechar"
                ) { which ->
                    if (which == 0) {
                        startActivity(Intent(this, SeriesDetailActivity::class.java).apply {
                            putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, matchedSeries.id)
                            putExtra(SeriesDetailActivity.EXTRA_SERIES_TITLE, matchedSeries.title)
                            putExtra(SeriesDetailActivity.EXTRA_SERIES_COVER, matchedSeries.imageUrl)
                            putExtra(SeriesDetailActivity.EXTRA_SERIES_PLOT, matchedSeries.plot)
                        })
                    } else {
                        AppSettingsManager.openVideo(
                            context = this,
                            url = item.url,
                            title = item.title,
                            posterUrl = item.posterUrl,
                            isLive = item.isLive,
                            resumeMs = item.positionMs
                        )
                    }
                }
                return
            }
        }
        AppSettingsManager.openVideo(
            context = this,
            url = item.url,
            title = item.title,
            posterUrl = item.posterUrl,
            isLive = item.isLive,
            resumeMs = item.positionMs
        )
    }

    private fun setupNavigationClicks() {
        binding.tabHome.setOnClickListener { binding.scrollHome.smoothScrollTo(0, 0) }
        binding.tabLatest.setOnClickListener {
            if (session.isM3uMode()) openM3u("ÚLTIMOS ADICIONADOS", null, false)
            else startActivity(Intent(this, LatestAddedActivity::class.java))
        }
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
            openStreamingVod("ANIMES", "#FF6B1A", arrayListOf("anime", "animes", "dorama"))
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

    private fun ensureDynamicContainers() {
        val mainContainer = binding.scrollHome.getChildAt(0) as? ViewGroup
        if (mainContainer != null && dynamicSectionsContainer == null) {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            mainContainer.addView(container)
            dynamicSectionsContainer = container
        }

        val continueParent = binding.rvHomeContinue.parent as? LinearLayout
        if (continueParent != null && continueFilterBar == null) {
            continueParent.clipChildren = false
            continueParent.clipToPadding = false
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                isFocusable = false
                setPadding(dp(6), dp(6), dp(6), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val rvIndex = continueParent.indexOfChild(binding.rvHomeContinue)
            continueParent.addView(bar, rvIndex.coerceAtLeast(0))
            continueFilterBar = bar
        }
    }

    private fun setFeaturedLiveVisible(visible: Boolean) {
        val vis = if (visible) View.VISIBLE else View.GONE
        val mainContainer = binding.scrollHome.getChildAt(0) as? ViewGroup
        val liveParent = binding.rvHomeLive.parent as? ViewGroup
        if (liveParent != null && liveParent != mainContainer) {
            liveParent.visibility = vis
        } else {
            binding.rvHomeLive.visibility = vis
            if (mainContainer != null) {
                val idx = mainContainer.indexOfChild(binding.rvHomeLive)
                if (idx > 0) {
                    val prev = mainContainer.getChildAt(idx - 1)
                    if (prev is TextView) prev.visibility = vis
                }
            }
        }
    }

    private fun isSeriesHistoryItem(item: WatchHistoryItem): Boolean {
        if (item.isLive) return false
        val u = item.url.lowercase()
        val t = item.title.lowercase()
        return u.contains("/series/") ||
            t.contains("temporada") ||
            t.contains("episódio") ||
            t.contains("episodio") ||
            Regex("\\bs\\d{1,2}e\\d{1,2}\\b").containsMatchIn(t) ||
            Regex("\\bt\\d{1,2}\\s*e\\d{1,2}\\b").containsMatchIn(t)
    }

    private fun refreshContinueWatchingRow(refocusKey: String? = null) {
        fullContinueHistory = WatchHistoryManager.getHistory(this)
        val streamButtons = listOf(
            binding.btnStreamNetflix, binding.btnStreamPrime, binding.btnStreamDisney,
            binding.btnStreamMax, binding.btnStreamGloboplay, binding.btnStreamApple,
            binding.btnQuickSports
        )
        if (fullContinueHistory.isEmpty()) {
            binding.sectionContinue.visibility = View.GONE
            streamButtons.forEach { it.nextFocusDownId = View.NO_ID }
            return
        }
        binding.sectionContinue.visibility = View.VISIBLE

        if (!remoteConfig.splitContinueWatching) {
            continueFilterBar?.visibility = View.GONE
            streamButtons.forEach { it.nextFocusDownId = View.NO_ID }
            continueAdapter.submitList(fullContinueHistory)
            return
        }

        val canais = fullContinueHistory.filter { it.isLive || it.url.lowercase().contains("/live/") }
        val series = fullContinueHistory.filter { !it.isLive && !it.url.lowercase().contains("/live/") && isSeriesHistoryItem(it) }
        val filmes = fullContinueHistory.filter { !it.isLive && !it.url.lowercase().contains("/live/") && !isSeriesHistoryItem(it) }

        val bar = continueFilterBar
        if (bar != null) {
            bar.visibility = View.VISIBLE
            bar.removeAllViews()
            val tabs = listOf(
                Pair("todos", "Todos (${fullContinueHistory.size})"),
                Pair("canais", "Canais (${canais.size})"),
                Pair("filmes", "Filmes (${filmes.size})"),
                Pair("series", "Séries (${series.size})")
            )
            val createdPills = mutableListOf<Pair<String, TextView>>()
            tabs.forEach { (key, label) ->
                val pill = createFilterPill(label, activeContinueTab == key) {
                    activeContinueTab = key
                    refreshContinueWatchingRow(refocusKey = key)
                }
                bar.addView(pill)
                createdPills.add(key to pill)
            }
            createdPills.forEachIndexed { idx, (_, pill) ->
                pill.nextFocusLeftId = if (idx > 0) createdPills[idx - 1].second.id else pill.id
                pill.nextFocusRightId = if (idx < createdPills.lastIndex) createdPills[idx + 1].second.id else pill.id
                pill.nextFocusUpId = binding.btnStreamNetflix.id
                pill.nextFocusDownId = binding.rvHomeContinue.id
            }
            val firstPillId = createdPills.firstOrNull()?.second?.id ?: View.NO_ID
            streamButtons.forEach { it.nextFocusDownId = firstPillId }

            if (refocusKey != null) {
                val targetPill = createdPills.firstOrNull { it.first == refocusKey }?.second
                targetPill?.post { targetPill.requestFocus() }
            }
        }

        val filtered = when (activeContinueTab) {
            "canais" -> canais
            "filmes" -> filmes
            "series" -> series
            else -> fullContinueHistory
        }
        continueAdapter.submitList(if (filtered.isNotEmpty()) filtered else fullContinueHistory)
    }

    private fun createFilterPill(text: String, selected: Boolean, onClick: () -> Unit): TextView {
        val bg = makeFocusableBg(
            normalHex = if (selected) "#B91C1C" else "#1E293B",
            focusedHex = "#E50914",
            normalStrokeHex = if (selected) "#FCA5A5" else "#475569",
            focusedStrokeHex = "#FFFFFF",
            radiusDp = 18,
            normalStrokeDp = if (selected) 2 else 1,
            focusedStrokeDp = 3
        )
        return TextView(this).apply {
            id = View.generateViewId()
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            background = bg
            setPadding(dp(15), dp(7), dp(15), dp(7))
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(10)
            }
            setOnClickListener { onClick() }
        }.also { FocusAnimator.attach(it, scale = 1.07f) }
    }

    private fun loadRemoteConfigAndFeed() {
        lifecycleScope.launch {
            remoteConfig = fetchRemoteConfig()
            setFeaturedLiveVisible(remoteConfig.showFeaturedLive)
            refreshContinueWatchingRow()
            if (!maybeShowUpdateDialog(remoteConfig.update)) {
                maybeShowRemotePopup(remoteConfig.popup)
            }
            loadCinemaFeed()
        }
    }

    private suspend fun fetchRemoteConfig(): RemoteHomeConfig = withContext(Dispatchers.IO) {
        try {
            val url = URL("$REMOTE_CONFIG_URL?t=${System.currentTimeMillis()}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode in 200..299) {
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                parseRemoteConfig(raw)
            } else {
                conn.disconnect()
                RemoteHomeConfig()
            }
        } catch (_: Exception) {
            RemoteHomeConfig()
        }
    }

    private fun parseRemoteConfig(raw: String): RemoteHomeConfig {
        val obj = JSONObject(raw)
        val showLive = obj.optBoolean("mostrar_tv_destaque", false)
        val splitContinue = obj.optBoolean("continuar_assistindo_dividido", true)

        val sections = mutableListOf<RemoteHomeSection>()
        val arr = obj.optJSONArray("secoes_home")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val title = item.optString("titulo").trim()
                val type = item.optString("tipo", "filmes").trim().lowercase()
                val kwArr = item.optJSONArray("palavras_chave")
                val kws = mutableListOf<String>()
                if (kwArr != null) {
                    for (j in 0 until kwArr.length()) {
                        val kw = kwArr.optString(j).trim()
                        if (kw.isNotBlank()) kws.add(kw)
                    }
                }
                if (title.isNotBlank() && kws.isNotEmpty()) {
                    sections.add(RemoteHomeSection(title, type, kws))
                }
            }
        }

        val popupObj = obj.optJSONObject("popup")
        val popup = popupObj?.let {
            RemotePopupConfig(
                id = it.optString("id", "aviso_01"),
                active = it.optBoolean("ativo", false),
                title = it.optString("titulo", "Aviso NOTAH CINE TV"),
                message = it.optString("mensagem", ""),
                imageUrl = it.optString("imagem_url", "").trim(),
                showOnce = it.optBoolean("mostrar_uma_vez", true)
            )
        }

        val updObj = obj.optJSONObject("atualizacao")
        val update = updObj?.let {
            RemoteUpdateConfig(
                versionCode = it.optLong("versao_codigo", 0L),
                versionName = it.optString("versao_nome", "").trim(),
                changelog = it.optString("novidades", "").trim(),
                apkUrl = it.optString("link_apk", "").trim(),
                mandatory = it.optBoolean("obrigatoria", false)
            )
        }

        return RemoteHomeConfig(
            showFeaturedLive = showLive,
            splitContinueWatching = splitContinue,
            sections = if (sections.isNotEmpty()) sections else defaultRemoteSections(),
            popup = popup,
            update = update
        )
    }

    @Suppress("DEPRECATION")
    private fun getInstalledVersionCode(): Long {
        return try {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                pInfo.versionCode.toLong()
            }
        } catch (_: Exception) {
            1L
        }
    }

    private fun maybeShowUpdateDialog(update: RemoteUpdateConfig?): Boolean {
        if (update == null || update.apkUrl.isBlank()) return false
        val currentCode = getInstalledVersionCode()
        if (update.versionCode <= currentCode) return false

        val labelVer = if (update.versionName.isNotBlank()) " (v${update.versionName})" else ""
        val msg = if (update.changelog.isNotBlank()) {
            update.changelog + "\n\nToque em \"Atualizar Agora\" para baixar a nova versão."
        } else {
            "Uma nova versão do NOTAH CINE TV está disponível. Toque em \"Atualizar Agora\" para baixar."
        }

        val builder = AlertDialog.Builder(this)
            .setTitle("🚀 Nova Atualização Disponível$labelVer")
            .setMessage(msg)
            .setCancelable(!update.mandatory)
            .setPositiveButton("⬇ Atualizar Agora") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.apkUrl)))
                } catch (_: Exception) {
                    Toast.makeText(this, "Não foi possível abrir o link de atualização.", Toast.LENGTH_LONG).show()
                }
            }

        if (!update.mandatory) {
            builder.setNegativeButton("Depois", null)
        }
        builder.show()
        return true
    }

    private fun maybeShowRemotePopup(popup: RemotePopupConfig?) {
        if (popup == null || !popup.active) return
        if (popup.message.isBlank() && popup.imageUrl.isBlank()) return

        val prefs = getSharedPreferences(PREFS_POPUP, MODE_PRIVATE)
        val lastSeenId = prefs.getString("last_popup_id", "")
        if (popup.showOnce && lastSeenId == popup.id) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            setBackgroundColor(Color.parseColor("#111827"))
        }

        if (popup.imageUrl.isNotBlank()) {
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(200)
                ).apply { bottomMargin = dp(12) }
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            Glide.with(this).load(popup.imageUrl).into(iv)
            container.addView(iv)
        }

        if (popup.message.isNotBlank()) {
            val tv = TextView(this).apply {
                text = popup.message
                setTextColor(Color.parseColor("#E5E7EB"))
                textSize = 15f
            }
            container.addView(tv)
        }

        AlertDialog.Builder(this)
            .setTitle(popup.title)
            .setView(container)
            .setCancelable(true)
            .setPositiveButton("Entendi") { dialog, _ ->
                prefs.edit().putString("last_popup_id", popup.id).apply()
                dialog.dismiss()
            }
            .setOnCancelListener {
                prefs.edit().putString("last_popup_id", popup.id).apply()
            }
            .show()
    }

    private fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(Locale("pt", "BR")), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun loadCinemaFeed() {
        if (session.isM3uMode()) return
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        lifecycleScope.launch {
            val vodCatsDef = async { XtreamApi.getVodCategories(dns, user, pass) }
            val seriesCatsDef = async { XtreamApi.getSeriesCategories(dns, user, pass) }
            val liveCatsDef = async {
                if (remoteConfig.showFeaturedLive) XtreamApi.getLiveCategories(dns, user, pass) else emptyList()
            }

            val vodCats = vodCatsDef.await()
            val seriesCats = seriesCatsDef.await()
            val liveCats = liveCatsDef.await()

            val topVodCat = vodCats.firstOrNull {
                val n = normalize(it.categoryName)
                n.contains("lanc") || n.contains("novidad") || n.contains("2026") || n.contains("2025")
            } ?: vodCats.firstOrNull()

            val topSeriesCat = seriesCats.firstOrNull {
                val n = normalize(it.categoryName)
                n.contains("lanc") || n.contains("netflix") || n.contains("novidad")
            } ?: seriesCats.firstOrNull()

            val animeCat = seriesCats.firstOrNull { normalize(it.categoryName).contains("anime") }

            val featuredLiveCat = if (remoteConfig.showFeaturedLive) {
                liveCats.firstOrNull {
                    val n = normalize(it.categoryName)
                    n.contains("abert") || n.contains("esport") || n.contains("filme") || n.contains("hd")
                } ?: liveCats.firstOrNull()
            } else null

            val moviesDef = async { topVodCat?.let { XtreamApi.getVodStreams(dns, user, pass, it.categoryId) } ?: emptyList() }
            val seriesDef = async { topSeriesCat?.let { XtreamApi.getSeries(dns, user, pass, it.categoryId) } ?: emptyList() }
            val animeDef = async { animeCat?.let { XtreamApi.getSeries(dns, user, pass, it.categoryId) } ?: emptyList() }
            val liveDef = async {
                if (remoteConfig.showFeaturedLive) {
                    featuredLiveCat?.let { XtreamApi.getLiveStreams(dns, user, pass, it.categoryId) } ?: emptyList()
                } else {
                    emptyList()
                }
            }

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

            moviesAdapter.submitList(topMovies)
            seriesAdapter.submitList(topSeries)

            if (remoteConfig.showFeaturedLive) {
                val topLive = liveDef.await().take(15)
                liveAdapter.submitList(topLive)
            } else {
                liveAdapter.submitList(emptyList())
                setFeaturedLiveVisible(false)
            }

            if (topAnime.isNotEmpty()) {
                binding.sectionAnime.visibility = View.VISIBLE
                animeAdapter.submitList(topAnime)
            }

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

            dynamicSectionsContainer?.removeAllViews()
            for (sec in remoteConfig.sections) {
                val normKws = sec.keywords.map { normalize(it) }
                val items: List<CineMediaItem> = if (sec.type == "series") {
                    val matchedCats = seriesCats.filter { cat ->
                        val cn = normalize(cat.categoryName)
                        normKws.any { cn.contains(it) }
                    }.take(2)

                    val collected = mutableListOf<CineMediaItem>()
                    for (c in matchedCats) {
                        val list = XtreamApi.getSeries(dns, user, pass, c.categoryId)
                        collected.addAll(list.map {
                            CineMediaItem(it.seriesId, it.name, it.cover.orEmpty(), true, plot = it.plot)
                        })
                    }
                    if (collected.isEmpty()) {
                        collected.addAll(topSeries.filter { m ->
                            val tn = normalize(m.title)
                            normKws.any { tn.contains(it) }
                        })
                    }
                    collected.distinctBy { it.id }.sortedByDescending { it.id }.take(15)
                } else {
                    val matchedCats = vodCats.filter { cat ->
                        val cn = normalize(cat.categoryName)
                        normKws.any { cn.contains(it) }
                    }.take(3)

                    val collected = mutableListOf<CineMediaItem>()
                    for (c in matchedCats) {
                        val list = XtreamApi.getVodStreams(dns, user, pass, c.categoryId)
                        collected.addAll(list.map {
                            CineMediaItem(it.streamId, it.name, it.streamIcon.orEmpty(), false, it.containerExtension)
                        })
                    }
                    if (collected.isEmpty()) {
                        val searchCats = vodCats.filter { cat ->
                            val cn = normalize(cat.categoryName)
                            cn.contains("acao") || cn.contains("heroi") || cn.contains("lanc") || cn.contains("ficc")
                        }.take(2)
                        for (c in searchCats) {
                            val list = XtreamApi.getVodStreams(dns, user, pass, c.categoryId)
                            collected.addAll(
                                list.filter { m ->
                                    val tn = normalize(m.name)
                                    normKws.any { tn.contains(it) }
                                }.map {
                                    CineMediaItem(it.streamId, it.name, it.streamIcon.orEmpty(), false, it.containerExtension)
                                }
                            )
                        }
                    }
                    collected.distinctBy { it.id }.sortedByDescending { it.id }.take(15)
                }

                if (items.isNotEmpty()) {
                    addDynamicSectionRow(sec.title, items)
                }
            }
        }
    }

    private fun addDynamicSectionRow(title: String, items: List<CineMediaItem>) {
        val container = dynamicSectionsContainer ?: return
        val sectionLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val header = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(4), dp(12), dp(8))
        }

        val rv = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            clipToPadding = false
            setPadding(dp(8), 0, dp(8), 0)
            layoutManager = LinearLayoutManager(this@HomeActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = PosterRowAdapter { openMedia(it) }.also { it.submitList(items) }
        }

        sectionLayout.addView(header)
        sectionLayout.addView(rv)
        container.addView(sectionLayout)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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
        if (item.isSeries) {
            startActivity(Intent(this, SeriesDetailActivity::class.java).apply {
                putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, item.id)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_TITLE, item.title)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_COVER, item.imageUrl)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_PLOT, item.plot)
            })
        } else {
            showHomeMovieDetailDialog(item)
        }
    }

    private fun showHomeMovieDetailDialog(item: CineMediaItem) {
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

        val btnPlay = createMovieActionButton("▶ Assistir Agora", "#B91C1C", "#FF1E2D", Color.WHITE) {
            dialogRef?.dismiss()
            playMovieDirect(item)
        }

        var isFav = UserLibraryManager.isMovieFavorite(this, item.id)
        val btnFav = createMovieActionButton(
            if (isFav) "★ Nos Favoritos" else "⭐ Favoritar",
            if (isFav) "#CA8A04" else "#1E293B",
            if (isFav) "#FACC15" else "#EA580C",
            if (isFav) Color.parseColor("#0F172A") else Color.WHITE
        ) {}

        btnFav.setOnClickListener {
            isFav = UserLibraryManager.toggleFavoriteMovie(
                this,
                SavedMovieItem(item.id, item.title, item.imageUrl, item.extension)
            )
            btnFav.text = if (isFav) "★ Nos Favoritos" else "⭐ Favoritar"
            btnFav.background = makeFocusableBg(
                normalHex = if (isFav) "#CA8A04" else "#1E293B",
                focusedHex = if (isFav) "#FACC15" else "#EA580C",
                normalStrokeHex = if (isFav) "#FDE047" else "#64748B",
                focusedStrokeHex = "#FFFFFF",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
            btnFav.setTextColor(if (isFav) Color.parseColor("#0F172A") else Color.WHITE)
            Toast.makeText(
                this,
                if (isFav) "Filme adicionado aos Favoritos!" else "Filme removido dos Favoritos.",
                Toast.LENGTH_SHORT
            ).show()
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

        lifecycleScope.launch {
            val info = fetchHomeVodExtraInfo(item.id)
            val metaParts = mutableListOf<String>()
            if (info.rating.isNotBlank()) metaParts.add("★ IMDb ${info.rating}")
            if (info.year.isNotBlank()) metaParts.add(info.year)
            if (info.duration.isNotBlank()) metaParts.add(info.duration)
            if (info.genre.isNotBlank()) metaParts.add(info.genre)

            tvMeta.text = if (metaParts.isNotEmpty()) metaParts.joinToString("  •  ") else "Filme sob demanda"
            tvPlot.text = info.plot.ifBlank { "Sinopse não informada pelo servidor para este título." }
        }
    }

    private fun playMovieDirect(item: CineMediaItem) {
        UserLibraryManager.addRecentMovie(
            this,
            SavedMovieItem(item.id, item.title, item.imageUrl, item.extension)
        )
        val dns = session.getDns().orEmpty()
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        val url = XtreamApi.buildVodStreamUrl(dns, user, pass, item.id, item.extension)
        AppSettingsManager.openVideo(
            context = this,
            url = url,
            title = item.title,
            posterUrl = item.imageUrl,
            isLive = false
        )
    }

    private fun optCleanString(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (!obj.isNull(k)) {
                val v = obj.optString(k, "").trim()
                if (v.isNotBlank() && !v.equals("null", ignoreCase = true) && v != "0" && v != "N/A") {
                    return v
                }
            }
        }
        return ""
    }

    private suspend fun fetchHomeVodExtraInfo(vodId: Int): HomeVodExtraInfo = withContext(Dispatchers.IO) {
        val dns = session.getDns().orEmpty().trimEnd('/')
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        if (dns.isBlank() || user.isBlank()) return@withContext HomeVodExtraInfo()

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
                val info = JSONObject(raw).optJSONObject("info") ?: JSONObject()
                val plot = optCleanString(info, "plot", "description")
                val rating = optCleanString(info, "rating", "rating_5based")
                val genre = optCleanString(info, "genre")
                val release = optCleanString(info, "releasedate", "releaseDate", "year")
                val year = if (release.length >= 4) release.substring(0, 4) else release
                val duration = optCleanString(info, "duration")
                HomeVodExtraInfo(plot, rating, genre, year, duration)
            } else {
                conn.disconnect()
                HomeVodExtraInfo()
            }
        } catch (_: Exception) {
            HomeVodExtraInfo()
        }
    }

    private fun makeFocusableBg(
        normalHex: String,
        focusedHex: String,
        normalStrokeHex: String = "#64748B",
        focusedStrokeHex: String = "#FFFFFF",
        radiusDp: Int = 10,
        normalStrokeDp: Int = 1,
        focusedStrokeDp: Int = 3
    ): StateListDrawable {
        val focusedDrawable = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(focusedHex))
            setStroke(dp(focusedStrokeDp), Color.parseColor(focusedStrokeHex))
        }
        val normalDrawable = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(normalHex))
            setStroke(dp(normalStrokeDp), Color.parseColor(normalStrokeHex))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedDrawable)
            addState(intArrayOf(android.R.attr.state_pressed), focusedDrawable)
            addState(intArrayOf(), normalDrawable)
        }
    }

    private fun createMovieActionButton(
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
            background = makeFocusableBg(
                normalHex = normalHex,
                focusedHex = focusedHex,
                normalStrokeHex = "#64748B",
                focusedStrokeHex = "#FFFFFF",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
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

    private fun openStreamingVod(name: String, accentHex: String, keywords: ArrayList<String>) {
        if (session.isM3uMode()) {
            openM3u(name, keywords, false)
            return
        }
        startActivity(Intent(this, StreamingHubActivity::class.java).apply {
            putExtra(StreamingHubActivity.EXTRA_PLATFORM_NAME, name)
            putExtra(StreamingHubActivity.EXTRA_ACCENT_COLOR, accentHex)
            putStringArrayListExtra(StreamingHubActivity.EXTRA_KEYWORDS, keywords)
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

    private fun attachSettingsHeaderButton() {
        val headerParent = binding.btnSwitchList.parent as? LinearLayout ?: return
        headerParent.clipChildren = false
        headerParent.clipToPadding = false

        val configBtn = TextView(this).apply {
            id = View.generateViewId()
            text = "⚙ Config"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            background = makeFocusableBg(
                normalHex = "#9A6B0A",
                focusedHex = "#F59E0B",
                normalStrokeHex = "#F59E0B",
                focusedStrokeHex = "#FFFFFF",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { openSettingsPanel() }
        }
        val searchBtn = TextView(this).apply {
            id = View.generateViewId()
            text = "🔍 Buscar"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            background = makeFocusableBg(
                normalHex = "#1E293B",
                focusedHex = "#0284C7",
                normalStrokeHex = "#38BDF8",
                focusedStrokeHex = "#FFFFFF",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { openGlobalSearchDialog() }
        }
        val idx = headerParent.indexOfChild(binding.btnSwitchList).coerceAtLeast(0)
        headerParent.addView(searchBtn, idx)
        headerParent.addView(configBtn, idx + 1)

        headerSearchBtn = searchBtn
        headerConfigBtn = configBtn
        FocusAnimator.attach(searchBtn, configBtn, scale = 1.07f)
    }

    private fun wireTopBarDpadNavigation() {
        val searchBtn = headerSearchBtn
        val configBtn = headerConfigBtn
        val headerButtons = listOfNotNull(searchBtn, configBtn, binding.btnSwitchList, binding.btnLogout)
        headerButtons.forEachIndexed { idx, v ->
            v.nextFocusLeftId = if (idx > 0) headerButtons[idx - 1].id else v.id
            v.nextFocusRightId = if (idx < headerButtons.lastIndex) headerButtons[idx + 1].id else v.id
            v.nextFocusDownId = binding.tabHome.id
        }
        val tabs = listOf(
            binding.tabHome, binding.tabLatest, binding.tabLive, binding.tabMovies, binding.tabSeries,
            binding.tabKids, binding.tabAnime, binding.tabSports, binding.tabContinue
        )
        val defaultUpId = searchBtn?.id ?: configBtn?.id ?: binding.btnSwitchList.id
        tabs.forEachIndexed { idx, tab ->
            tab.nextFocusUpId = when {
                idx <= 4 -> defaultUpId
                idx == 5 && configBtn != null -> configBtn.id
                idx == 6 -> binding.btnSwitchList.id
                else -> binding.btnLogout.id
            }
            tab.nextFocusLeftId = if (idx > 0) tabs[idx - 1].id else tab.id
            tab.nextFocusRightId = if (idx < tabs.lastIndex) tabs[idx + 1].id else tab.id
        }
    }

    private fun createTvDialogButton(
        label: String,
        normalHex: String,
        focusedHex: String,
        normalStrokeHex: String = "#64748B",
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            id = View.generateViewId()
            text = label
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(10), dp(18), dp(10))
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            background = makeFocusableBg(
                normalHex = normalHex,
                focusedHex = focusedHex,
                normalStrokeHex = normalStrokeHex,
                focusedStrokeHex = "#FFFFFF",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
            setOnClickListener { onClick() }
        }.also { FocusAnimator.attach(it, scale = 1.05f) }
    }

    private fun showTvChoiceDialog(
        title: String,
        items: List<String>,
        checkedIndex: Int = -1,
        negativeLabel: String = "← Voltar",
        onNegative: (() -> Unit)? = null,
        onSelect: (Int) -> Unit
    ) {
        var dialogRef: AlertDialog? = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.parseColor("#0B0F1A"))
        }

        val header = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 17.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(4), 0, dp(4), dp(12))
        }
        root.addView(header)

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        val rowViews = mutableListOf<TextView>()
        items.forEachIndexed { idx, label ->
            val isChecked = idx == checkedIndex
            val displayLabel = if (checkedIndex >= 0) {
                (if (isChecked) "●  " else "○  ") + label
            } else {
                label
            }
            val row = TextView(this).apply {
                id = View.generateViewId()
                text = displayLabel
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(null, if (isChecked) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isFocusable = true
                isFocusableInTouchMode = false
                isClickable = true
                background = makeFocusableBg(
                    normalHex = if (isChecked) "#1E3A5F" else "#1E293B",
                    focusedHex = "#EA580C",
                    normalStrokeHex = if (isChecked) "#38BDF8" else "#334155",
                    focusedStrokeHex = "#FFFFFF",
                    radiusDp = 10,
                    normalStrokeDp = if (isChecked) 2 else 1,
                    focusedStrokeDp = 3
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    dialogRef?.dismiss()
                    onSelect(idx)
                }
            }
            FocusAnimator.attach(row, scale = 1.03f)
            listContainer.addView(row)
            rowViews.add(row)
        }

        val scroll = ScrollView(this).apply {
            isFocusable = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
            addView(listContainer)
        }
        root.addView(scroll)

        val btnBack = createTvDialogButton(
            label = negativeLabel,
            normalHex = "#334155",
            focusedHex = "#EF4444",
            normalStrokeHex = "#64748B"
        ) {
            dialogRef?.dismiss()
            onNegative?.invoke()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        root.addView(btnBack)

        rowViews.forEachIndexed { idx, row ->
            row.nextFocusUpId = if (idx > 0) rowViews[idx - 1].id else row.id
            row.nextFocusDownId = if (idx < rowViews.lastIndex) rowViews[idx + 1].id else btnBack.id
        }
        if (rowViews.isNotEmpty()) {
            btnBack.nextFocusUpId = rowViews.last().id
        }

        dialogRef = AlertDialog.Builder(this)
            .setView(root)
            .setCancelable(true)
            .create()

        dialogRef.setOnShowListener {
            val initial = if (checkedIndex in rowViews.indices) rowViews[checkedIndex] else rowViews.firstOrNull() ?: btnBack
            initial.post { initial.requestFocus() }
        }
        dialogRef.show()
    }

    private fun openGlobalSearchDialog() {
        var dialogRef: AlertDialog? = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.parseColor("#0B0F1A"))
        }

        val title = TextView(this).apply {
            text = "🔍 Busca Global"
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        }
        root.addView(title)

        val input = android.widget.EditText(this).apply {
            id = View.generateViewId()
            hint = "Digite o nome do filme, série ou canal..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setSingleLine(true)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = makeFocusableBg(
                normalHex = "#1E293B",
                focusedHex = "#0F172A",
                normalStrokeHex = "#475569",
                focusedStrokeHex = "#38BDF8",
                radiusDp = 10,
                normalStrokeDp = 1,
                focusedStrokeDp = 3
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        root.addView(input)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false
            clipToPadding = false
        }

        val btnCancel = createTvDialogButton("Cancelar", "#334155", "#EF4444") {
            dialogRef?.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(10) }
        }

        val btnSearch = createTvDialogButton("🔍 Pesquisar", "#0284C7", "#EA580C", "#38BDF8") {
            val q = input.text.toString().trim()
            if (q.length < 2) {
                Toast.makeText(this, "Digite pelo menos 2 letras.", Toast.LENGTH_SHORT).show()
            } else {
                dialogRef?.dismiss()
                performGlobalSearch(q)
            }
        }

        input.nextFocusDownId = btnSearch.id
        btnCancel.nextFocusUpId = input.id
        btnCancel.nextFocusRightId = btnSearch.id
        btnSearch.nextFocusUpId = input.id
        btnSearch.nextFocusLeftId = btnCancel.id

        btnRow.addView(btnCancel)
        btnRow.addView(btnSearch)
        root.addView(btnRow)

        dialogRef = AlertDialog.Builder(this)
            .setView(root)
            .setCancelable(true)
            .create()

        dialogRef.setOnShowListener {
            input.post { input.requestFocus() }
        }
        dialogRef.show()
    }

    private fun performGlobalSearch(query: String) {
        if (session.isM3uMode()) {
            openM3u("BUSCA: $query", arrayListOf(query), false)
            return
        }
        val dns = session.getDns() ?: return
        val user = session.getUsername() ?: return
        val pass = session.getPassword() ?: return

        val loading = AlertDialog.Builder(this)
            .setTitle("Buscando '$query'...")
            .setMessage("Pesquisando em Filmes, Séries e Canais...")
            .setCancelable(true)
            .show()

        lifecycleScope.launch {
            val normQ = normalize(query)
            val parentalOn = AppSettingsManager.isParentalEnabled(this@HomeActivity)

            val moviesDef = async { XtreamApi.getVodStreams(dns, user, pass, null) }
            val seriesDef = async { XtreamApi.getSeries(dns, user, pass, null) }
            val liveDef = async { XtreamApi.getLiveStreams(dns, user, pass, null) }

            val foundMovies = moviesDef.await().filter {
                normalize(it.name).contains(normQ) && (!parentalOn || !AppSettingsManager.isAdultCategory(it.name))
            }.take(15)

            val foundSeries = seriesDef.await().filter {
                normalize(it.name).contains(normQ) && (!parentalOn || !AppSettingsManager.isAdultCategory(it.name))
            }.take(15)

            val foundLive = liveDef.await().filter {
                normalize(it.name).contains(normQ) && (!parentalOn || !AppSettingsManager.isAdultCategory(it.name))
            }.take(12)

            loading.dismiss()

            val entries = mutableListOf<Pair<String, () -> Unit>>()
            foundMovies.forEach { m ->
                entries.add("🎬 ${m.name}" to {
                    openMedia(CineMediaItem(m.streamId, m.name, m.streamIcon.orEmpty(), false, m.containerExtension))
                })
            }
            foundSeries.forEach { s ->
                entries.add("📺 ${s.name}" to {
                    openMedia(CineMediaItem(s.seriesId, s.name, s.cover.orEmpty(), true, plot = s.plot))
                })
            }
            foundLive.forEach { ch ->
                entries.add("📡 ${ch.name}" to {
                    val url = XtreamApi.buildLiveStreamUrl(dns, user, pass, ch.streamId)
                    AppSettingsManager.openVideo(
                        context = this@HomeActivity,
                        url = url,
                        title = ch.name,
                        posterUrl = ch.streamIcon.orEmpty(),
                        isLive = true
                    )
                })
            }

            if (entries.isEmpty()) {
                Toast.makeText(this@HomeActivity, "Nenhum resultado encontrado para '$query'.", Toast.LENGTH_LONG).show()
                return@launch
            }

            showTvChoiceDialog(
                title = "🔍 Resultados para '$query' (${entries.size})",
                items = entries.map { it.first },
                negativeLabel = "✕ Fechar"
            ) { which ->
                entries[which].second.invoke()
            }
        }
    }

    private fun openSettingsPanel() {
        var dialogRef: AlertDialog? = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(18), dp(20), dp(16))
            setBackgroundColor(Color.parseColor("#0B0F1A"))
        }

        val header = TextView(this).apply {
            text = "⚙ Configurações"
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(14))
        }
        root.addView(header)

        fun makeTile(title: String, subtitle: String, onClick: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                id = View.generateViewId()
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isFocusable = true
                isFocusableInTouchMode = false
                isClickable = true
                background = makeFocusableBg(
                    normalHex = "#1E293B",
                    focusedHex = "#EA580C",
                    normalStrokeHex = "#B45309",
                    focusedStrokeHex = "#FFFFFF",
                    radiusDp = 12,
                    normalStrokeDp = 1,
                    focusedStrokeDp = 3
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(6), dp(6), dp(6), dp(6))
                }
                addView(TextView(this@HomeActivity).apply {
                    text = title
                    setTextColor(Color.WHITE)
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                })
                addView(TextView(this@HomeActivity).apply {
                    text = subtitle
                    setTextColor(Color.parseColor("#FEF3C7"))
                    textSize = 11.5f
                    setPadding(0, dp(3), 0, 0)
                })
                setOnClickListener { onClick() }
            }.also { FocusAnimator.attach(it, scale = 1.04f) }
        }

        val parentalOn = AppSettingsManager.isParentalEnabled(this)
        val tileParental = makeTile(
            "🔒 Controle Parental (+18)",
            if (parentalOn) "Bloqueado • PIN ativo" else "Desativado"
        ) {
            dialogRef?.dismiss()
            openParentalSettingsDialog()
        }
        val tileLayout = makeTile(
            "📱 Alterar Layout",
            AppSettingsManager.getLayoutLabel(this)
        ) {
            dialogRef?.dismiss()
            openLayoutSettingsDialog()
        }
        val tileStream = makeTile(
            "📡 Formato de Stream",
            AppSettingsManager.getStreamFormatLabel(this)
        ) {
            dialogRef?.dismiss()
            openStreamFormatDialog()
        }
        val tilePlayer = makeTile(
            "🎬 Player Externo",
            AppSettingsManager.getPlayerLabel(this)
        ) {
            dialogRef?.dismiss()
            openPlayerModeDialog()
        }
        val tileClear = makeTile(
            "🗑️ Limpar Histórico",
            "Apagar Continuar Assistindo e Recentes"
        ) {
            openClearHistoryConfirmDialog()
        }
        val tileList = makeTile(
            "📋 Mudar Lista",
            "Trocar lista vinculada ao MAC"
        ) {
            dialogRef?.dismiss()
            openMultiListSwitcher()
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(tileParental)
            addView(tileLayout)
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(tileStream)
            addView(tilePlayer)
        }
        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(tileClear)
            addView(tileList)
        }

        root.addView(row1)
        root.addView(row2)
        root.addView(row3)

        val mac = DeviceIdentity.getMac(this)
        val devKey = DeviceIdentity.getDeviceKey(this)
        val footer = TextView(this).apply {
            text = "Endereço MAC: $mac\nChave do dispositivo: $devKey"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(10))
        }
        root.addView(footer)

        val btnClose = createTvDialogButton("✕ Fechar", "#334155", "#EF4444") {
            dialogRef?.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(6), dp(2), dp(6), dp(2)) }
        }
        root.addView(btnClose)

        // Navegação D-pad explícita na grade 2x3 + botão Fechar
        tileParental.nextFocusRightId = tileLayout.id
        tileParental.nextFocusDownId = tileStream.id
        tileLayout.nextFocusLeftId = tileParental.id
        tileLayout.nextFocusDownId = tilePlayer.id

        tileStream.nextFocusUpId = tileParental.id
        tileStream.nextFocusRightId = tilePlayer.id
        tileStream.nextFocusDownId = tileClear.id
        tilePlayer.nextFocusUpId = tileLayout.id
        tilePlayer.nextFocusLeftId = tileStream.id
        tilePlayer.nextFocusDownId = tileList.id

        tileClear.nextFocusUpId = tileStream.id
        tileClear.nextFocusRightId = tileList.id
        tileClear.nextFocusDownId = btnClose.id
        tileList.nextFocusUpId = tilePlayer.id
        tileList.nextFocusLeftId = tileClear.id
        tileList.nextFocusDownId = btnClose.id

        btnClose.nextFocusUpId = tileClear.id

        val scroll = ScrollView(this).apply {
            isFocusable = false
            clipChildren = false
            clipToPadding = false
            addView(root)
        }
        dialogRef = AlertDialog.Builder(this)
            .setView(scroll)
            .setCancelable(true)
            .create()

        dialogRef.setOnShowListener {
            tileParental.post { tileParental.requestFocus() }
        }
        dialogRef.show()
    }

    private fun openClearHistoryConfirmDialog() {
        var confirmDialog: AlertDialog? = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.parseColor("#0B0F1A"))
        }
        root.addView(TextView(this).apply {
            text = "🗑️ Limpar Histórico"
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        })
        root.addView(TextView(this).apply {
            text = "Deseja apagar todo o histórico de Canais, Filmes e Séries assistidos?"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 14f
            setPadding(0, 0, 0, dp(16))
        })
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false
            clipToPadding = false
        }
        val btnCancel = createTvDialogButton("Cancelar", "#334155", "#64748B") {
            confirmDialog?.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(10) }
        }
        val btnConfirm = createTvDialogButton("🗑️ Apagar", "#B91C1C", "#EF4444", "#FCA5A5") {
            confirmDialog?.dismiss()
            WatchHistoryManager.clearAll(this)
            UserLibraryManager.clearRecents(this)
            refreshContinueWatchingRow()
            Toast.makeText(this, "Histórico apagado com sucesso!", Toast.LENGTH_SHORT).show()
        }
        btnCancel.nextFocusRightId = btnConfirm.id
        btnConfirm.nextFocusLeftId = btnCancel.id
        btnRow.addView(btnCancel)
        btnRow.addView(btnConfirm)
        root.addView(btnRow)

        confirmDialog = AlertDialog.Builder(this)
            .setView(root)
            .setCancelable(true)
            .create()
        confirmDialog.setOnShowListener {
            btnCancel.post { btnCancel.requestFocus() }
        }
        confirmDialog.show()
    }

    private fun openParentalSettingsDialog() {
        val enabled = AppSettingsManager.isParentalEnabled(this)
        val options = listOf(
            if (enabled) "🔓 Desativar bloqueio +18" else "🔒 Ativar bloqueio +18 (PIN: 0000)",
            "🔑 Alterar senha (PIN)"
        )
        showTvChoiceDialog(
            title = "🔒 Controle Parental (+18)",
            items = options,
            negativeLabel = "← Voltar",
            onNegative = { openSettingsPanel() }
        ) { which ->
            if (which == 0) {
                AppSettingsManager.promptParentalPin(this, "Confirmar PIN atual") {
                    AppSettingsManager.setParentalEnabled(this, !enabled)
                    Toast.makeText(
                        this,
                        if (!enabled) "Controle Parental +18 ATIVADO!" else "Controle Parental +18 desativado.",
                        Toast.LENGTH_SHORT
                    ).show()
                    openSettingsPanel()
                }
            } else {
                AppSettingsManager.promptParentalPin(this, "Digite o PIN atual (padrão: 0000)") {
                    openChangePinDialog()
                }
            }
        }
    }

    private fun openChangePinDialog() {
        var pinDialog: AlertDialog? = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.parseColor("#0B0F1A"))
        }
        root.addView(TextView(this).apply {
            text = "🔑 Definir Novo PIN"
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        })
        val input = android.widget.EditText(this).apply {
            id = View.generateViewId()
            hint = "Novo PIN de 4 dígitos"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = makeFocusableBg("#1E293B", "#0F172A", "#475569", "#F59E0B", 10, 1, 3)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        root.addView(input)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false
            clipToPadding = false
        }
        val btnCancel = createTvDialogButton("Cancelar", "#334155", "#EF4444") {
            pinDialog?.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(10) }
        }
        val btnSave = createTvDialogButton("💾 Salvar", "#15803D", "#EA580C", "#4ADE80") {
            val newPin = input.text.toString().trim()
            if (newPin.length < 4) {
                Toast.makeText(this, "Digite pelo menos 4 números.", Toast.LENGTH_SHORT).show()
            } else {
                AppSettingsManager.setParentalPin(this, newPin)
                Toast.makeText(this, "Novo PIN salvo!", Toast.LENGTH_SHORT).show()
                pinDialog?.dismiss()
            }
        }
        input.nextFocusDownId = btnSave.id
        btnCancel.nextFocusUpId = input.id
        btnCancel.nextFocusRightId = btnSave.id
        btnSave.nextFocusUpId = input.id
        btnSave.nextFocusLeftId = btnCancel.id

        btnRow.addView(btnCancel)
        btnRow.addView(btnSave)
        root.addView(btnRow)

        pinDialog = AlertDialog.Builder(this)
            .setView(root)
            .setCancelable(true)
            .create()
        pinDialog.setOnShowListener { input.post { input.requestFocus() } }
        pinDialog.show()
    }

    private fun openLayoutSettingsDialog() {
        val modes = listOf(
            AppSettingsManager.LAYOUT_AUTO to "Automático (adapta TV e Celular)",
            AppSettingsManager.LAYOUT_MOBILE_2 to "Celular (2 colunas maiores)",
            AppSettingsManager.LAYOUT_COMPACT_3 to "Compacto (3 colunas)",
            AppSettingsManager.LAYOUT_TV_4 to "TV / Tela Grande (4 colunas)"
        )
        val current = AppSettingsManager.getLayoutMode(this)
        val checked = modes.indexOfFirst { it.first == current }.coerceAtLeast(0)
        showTvChoiceDialog(
            title = "📱 Layout de Filmes e Séries",
            items = modes.map { it.second },
            checkedIndex = checked,
            negativeLabel = "← Voltar",
            onNegative = { openSettingsPanel() }
        ) { which ->
            AppSettingsManager.setLayoutMode(this, modes[which].first)
            Toast.makeText(this, "Layout alterado: ${modes[which].second}", Toast.LENGTH_SHORT).show()
            openSettingsPanel()
        }
    }

    private fun openStreamFormatDialog() {
        val formats = listOf(
            AppSettingsManager.FORMAT_HLS to "HLS (.m3u8) — mais estável em Wi-Fi/4G",
            AppSettingsManager.FORMAT_MPEGTS to "MPEG-TS (.ts) — troca de canal mais rápida"
        )
        val current = AppSettingsManager.getStreamFormat(this)
        val checked = formats.indexOfFirst { it.first == current }.coerceAtLeast(0)
        showTvChoiceDialog(
            title = "📡 Formato de Stream Ao Vivo",
            items = formats.map { it.second },
            checkedIndex = checked,
            negativeLabel = "← Voltar",
            onNegative = { openSettingsPanel() }
        ) { which ->
            AppSettingsManager.setStreamFormat(this, formats[which].first)
            Toast.makeText(this, "Formato definido: ${AppSettingsManager.getStreamFormatLabel(this)}", Toast.LENGTH_SHORT).show()
            openSettingsPanel()
        }
    }

    private fun openPlayerModeDialog() {
        val players = listOf(
            AppSettingsManager.PLAYER_INTERNAL to "Player Interno (Padrão)",
            AppSettingsManager.PLAYER_VLC to "VLC Player (externo)",
            AppSettingsManager.PLAYER_MX to "MX Player (externo)",
            AppSettingsManager.PLAYER_ASK to "Escolher player ao abrir vídeo"
        )
        val current = AppSettingsManager.getPlayerMode(this)
        val checked = players.indexOfFirst { it.first == current }.coerceAtLeast(0)
        showTvChoiceDialog(
            title = "🎬 Player de Vídeo",
            items = players.map { it.second },
            checkedIndex = checked,
            negativeLabel = "← Voltar",
            onNegative = { openSettingsPanel() }
        ) { which ->
            AppSettingsManager.setPlayerMode(this, players[which].first)
            Toast.makeText(this, "Player definido: ${AppSettingsManager.getPlayerLabel(this)}", Toast.LENGTH_SHORT).show()
            openSettingsPanel()
        }
    }

    private fun openMultiListSwitcher() {
        val mac = DeviceIdentity.getMac(this)
        Toast.makeText(this, "Buscando listas do MAC...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val resp = PanelApi.fetchPlaylistsByMac(mac)
            if (resp.config != null) {
                DnsConfig.applyRemoteConfig(this@HomeActivity, resp.config)
            }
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
            val names = list.map { "${it.nomeLista} (${it.tipo})" }
            showTvChoiceDialog(
                title = "📋 Multi-listas (MAC: $mac)",
                items = names,
                negativeLabel = "✕ Fechar"
            ) { which ->
                switchToPlaylist(list[which])
            }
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
            holder.binding.tvRecentTitle.text = WatchHistoryManager.formatDisplayTitle(item.title)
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
