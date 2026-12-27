package com.notahtv.online.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.WatchHistoryManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.databinding.ActivityPlayerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null

    private var streamUrl: String = ""
    private var streamTitle: String = ""
    private var streamPoster: String = ""
    private var isLive: Boolean = false
    private var resumeMs: Long = 0L
    private var hasAppliedResume: Boolean = false

    private var playlistUrls: ArrayList<String> = arrayListOf()
    private var playlistTitles: ArrayList<String> = arrayListOf()
    private var playlistIds: ArrayList<String> = arrayListOf()
    private var playlistIndex: Int = 0
    private var seriesId: Int = 0
    private var episodeId: String = ""
    private var retryCount: Int = 0
    private var triedAltLiveFormat: Boolean = false
    private var nextEpDismissedForUrl: String? = null
    private var nextEpCountdownSec: Int = 0

    private val hideHandler = Handler(Looper.getMainLooper())
    private val hideHeaderRunnable = Runnable {
        if (!binding.playerView.isControllerFullyVisible) {
            binding.overlayHeader.visibility = View.GONE
        }
    }
    private val retryRunnable = Runnable {
        playCurrentUrl()
    }
    private val nextEpCountdownRunnable = object : Runnable {
        override fun run() {
            nextEpCountdownSec -= 1
            if (nextEpCountdownSec <= 0) {
                hideNextEpOverlay()
                switchEpisode(1)
            } else {
                binding.tvNextEpLabel.text = "PRÓXIMO EPISÓDIO EM ${nextEpCountdownSec}s"
                hideHandler.postDelayed(this, 1000)
            }
        }
    }
    private val saveProgressRunnable = object : Runnable {
        override fun run() {
            persistCurrentProgress()
            checkNearEndPrompt()
            hideHandler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        streamUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        streamTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        streamPoster = intent.getStringExtra(EXTRA_POSTER).orEmpty()
        isLive = intent.getBooleanExtra(EXTRA_IS_LIVE, false)
        resumeMs = intent.getLongExtra(EXTRA_RESUME_MS, -1L)
        if (!isLive && resumeMs < 0L) {
            resumeMs = WatchHistoryManager.findSavedPosition(this, streamUrl)
        }

        playlistUrls = intent.getStringArrayListExtra(EXTRA_PLAYLIST_URLS) ?: arrayListOf()
        playlistTitles = intent.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES) ?: arrayListOf()
        playlistIds = intent.getStringArrayListExtra(EXTRA_PLAYLIST_IDS) ?: arrayListOf()
        playlistIndex = intent.getIntExtra(EXTRA_PLAYLIST_INDEX, 0)
        seriesId = intent.getIntExtra(EXTRA_SERIES_ID, 0)
        episodeId = intent.getStringExtra(EXTRA_EPISODE_ID).orEmpty()

        binding.tvPlayingTitle.text = streamTitle
        binding.btnPrevEpisode.setOnClickListener { switchEpisode(-1) }
        binding.btnNextEpisode.setOnClickListener { switchEpisode(1) }
        binding.btnNextEpPlay.setOnClickListener { switchEpisode(1) }
        binding.btnNextEpCancel.setOnClickListener {
            nextEpDismissedForUrl = streamUrl
            hideNextEpOverlay()
        }

        FocusAnimator.attach(binding.btnPrevEpisode, scale = 1.06f)
        FocusAnimator.attach(binding.btnNextEpisode, scale = 1.06f)
        FocusAnimator.attach(binding.btnNextEpCancel, scale = 1.06f)
        FocusAnimator.attach(binding.btnNextEpPlay, scale = 1.06f)

        binding.playerView.setControllerVisibilityListener(
            androidx.media3.ui.PlayerView.ControllerVisibilityListener { visibility ->
                if (visibility == View.VISIBLE) {
                    binding.overlayHeader.visibility = View.VISIBLE
                    updateEpisodeButtons()
                    hideHandler.removeCallbacks(hideHeaderRunnable)
                } else {
                    hideHandler.removeCallbacks(hideHeaderRunnable)
                    hideHandler.postDelayed(hideHeaderRunnable, 1200)
                }
            }
        )

        updateEpisodeButtons()
        hydrateEpisodesIfNeeded()
        showHeaderTemporarily()
    }

    override fun onStart() {
        super.onStart()
        initPlayer()
        hideHandler.postDelayed(saveProgressRunnable, 5_000)
    }

    override fun onPause() {
        super.onPause()
        persistCurrentProgress()
    }

    override fun onStop() {
        super.onStop()
        persistCurrentProgress()
        releasePlayer()
    }

    @OptIn(UnstableApi::class)
    private fun initPlayer() {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("NotahTVOnline/8.0 (AndroidTV)")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)

        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpFactory)

        // Buffer otimizado para IPTV: abertura rápida (1,5s) e boa reserva contra oscilações no Wi-Fi
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 45_000, 1_500, 3_000)
            .build()

        val exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()

        binding.playerView.player = exo
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        binding.tvPlayerStatus.text = "Carregando..."
                        showHeaderTemporarily()
                    }
                    Player.STATE_READY -> {
                        retryCount = 0
                        if (!isLive && !hasAppliedResume && resumeMs > 5000L) {
                            hasAppliedResume = true
                            exo.seekTo(resumeMs)
                        }
                        binding.tvPlayerStatus.text = if (isLive) "AO VIVO" else ""
                        updateEpisodeButtons()
                        showHeaderTemporarily()
                        persistCurrentProgress()
                    }
                    Player.STATE_ENDED -> {
                        if (!isLive && hasNextEpisode()) {
                            showNextEpOverlay(autoCountdownSeconds = 5)
                        }
                    }
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                hideHandler.removeCallbacks(retryRunnable)
                if (retryCount < 3) {
                    retryCount++
                    // Em TV ao vivo, tenta alternar automaticamente entre .m3u8 e .ts na 2ª tentativa
                    if (isLive && retryCount == 2 && !triedAltLiveFormat) {
                        val alt = toggleLiveExtension(streamUrl)
                        if (alt != null) {
                            triedAltLiveFormat = true
                            streamUrl = alt
                        }
                    }
                    binding.tvPlayerStatus.text = "Reconectando ($retryCount/3)..."
                    showHeaderTemporarily()
                    hideHandler.postDelayed(retryRunnable, 2000)
                } else {
                    binding.tvPlayerStatus.text = "Erro ao reproduzir"
                    binding.overlayHeader.visibility = View.VISIBLE
                }
            }
        })

        player = exo
        playCurrentUrl()
    }

    private fun playCurrentUrl() {
        if (streamUrl.isBlank()) return
        val exo = player ?: return
        binding.tvPlayingTitle.text = streamTitle
        showHeaderTemporarily()
        exo.setMediaItem(MediaItem.fromUri(streamUrl))
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun persistCurrentProgress() {
        val exo = player ?: return
        if (streamUrl.isBlank()) return
        val pos = if (isLive) 0L else exo.currentPosition
        val dur = if (isLive) 0L else exo.duration.coerceAtLeast(0L)
        WatchHistoryManager.saveProgress(
            context = this,
            url = streamUrl,
            title = streamTitle,
            posterUrl = streamPoster,
            isLive = isLive,
            positionMs = pos,
            durationMs = dur,
            seriesId = seriesId,
            episodeId = episodeId
        )
    }

    private fun releasePlayer() {
        hideHandler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }

    private fun showHeaderTemporarily() {
        binding.overlayHeader.visibility = View.VISIBLE
        hideHandler.removeCallbacks(hideHeaderRunnable)
        hideHandler.postDelayed(hideHeaderRunnable, 4500)
    }

    private fun toggleLiveExtension(url: String): String? {
        return when {
            url.endsWith(".m3u8", ignoreCase = true) -> url.dropLast(5) + ".ts"
            url.endsWith(".ts", ignoreCase = true) -> url.dropLast(3) + ".m3u8"
            else -> null
        }
    }

    private fun hasNextEpisode(): Boolean =
        !isLive && playlistUrls.isNotEmpty() && playlistIndex < playlistUrls.lastIndex

    private fun hasPrevEpisode(): Boolean =
        !isLive && playlistUrls.isNotEmpty() && playlistIndex > 0

    private fun updateEpisodeButtons() {
        val showPrev = hasPrevEpisode()
        val showNext = hasNextEpisode()
        binding.btnPrevEpisode.visibility = if (showPrev) View.VISIBLE else View.GONE
        binding.btnNextEpisode.visibility = if (showNext) View.VISIBLE else View.GONE
    }

    private fun hideNextEpOverlay() {
        hideHandler.removeCallbacks(nextEpCountdownRunnable)
        nextEpCountdownSec = 0
        binding.nextEpOverlay.visibility = View.GONE
    }

    private fun showNextEpOverlay(autoCountdownSeconds: Int = 0) {
        if (!hasNextEpisode()) return
        if (autoCountdownSeconds <= 0 && nextEpDismissedForUrl == streamUrl) return
        val nextTitle = playlistTitles.getOrElse(playlistIndex + 1) { "Próximo episódio" }
        binding.tvNextEpTitle.text = nextTitle
        hideHandler.removeCallbacks(nextEpCountdownRunnable)
        if (autoCountdownSeconds > 0) {
            nextEpCountdownSec = autoCountdownSeconds
            binding.tvNextEpLabel.text = "PRÓXIMO EPISÓDIO EM ${nextEpCountdownSec}s"
            hideHandler.postDelayed(nextEpCountdownRunnable, 1000)
        } else {
            binding.tvNextEpLabel.text = "PRÓXIMO EPISÓDIO"
        }
        binding.nextEpOverlay.visibility = View.VISIBLE
    }

    private fun checkNearEndPrompt() {
        if (isLive || !hasNextEpisode()) return
        val exo = player ?: return
        val dur = exo.duration
        val pos = exo.currentPosition
        if (dur > 60_000L && dur - pos in 1..30_000L) {
            showNextEpOverlay(autoCountdownSeconds = 0)
        }
    }

    private fun switchEpisode(delta: Int) {
        if (isLive || playlistUrls.isEmpty()) return
        val target = playlistIndex + delta
        if (target !in playlistUrls.indices) return
        persistCurrentProgress()
        hideHandler.removeCallbacks(retryRunnable)
        hideNextEpOverlay()
        nextEpDismissedForUrl = null
        playlistIndex = target
        streamUrl = playlistUrls[playlistIndex]
        streamTitle = playlistTitles.getOrElse(playlistIndex) { "Episódio ${playlistIndex + 1}" }
        episodeId = playlistIds.getOrElse(playlistIndex) { "" }
        resumeMs = 0L
        hasAppliedResume = false
        retryCount = 0
        updateEpisodeButtons()
        playCurrentUrl()
    }

    private fun extractEpisodeIdFromUrl(url: String): String? {
        val m = Regex("""/series/[^/]+/[^/]+/(\d+)(?:\.[a-z0-9]+)?(?:\?|$)""", RegexOption.IGNORE_CASE).find(url)
        return m?.groupValues?.getOrNull(1)
    }

    private fun extractSeriesTitleFromTitle(title: String): String {
        val m = Regex("""^(.*?)\s*[-–—]\s*[TS]\d{1,3}\s*E\d{1,4}\b""", RegexOption.IGNORE_CASE).find(title.trim())
        return (m?.groupValues?.getOrNull(1) ?: title).trim()
    }

    private fun normalizeText(text: String): String {
        val d = Normalizer.normalize(text.lowercase(Locale("pt", "BR")), Normalizer.Form.NFD)
        return d.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun hydrateEpisodesIfNeeded() {
        if (isLive || playlistUrls.isNotEmpty()) return
        val epFromUrl = episodeId.ifBlank { extractEpisodeIdFromUrl(streamUrl).orEmpty() }
        val looksLikeSeries = seriesId > 0 || epFromUrl.isNotBlank() ||
            streamUrl.contains("/series/", ignoreCase = true) ||
            WatchHistoryManager.extractSeriesKey(streamTitle, streamUrl, isLive) != null
        if (!looksLikeSeries) return

        val session = SessionManager(this)
        val dns = session.getDns().orEmpty()
        val user = session.getUsername().orEmpty()
        val pass = session.getPassword().orEmpty()
        if (dns.isBlank() || user.isBlank()) return

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                var targetSeriesId = seriesId
                val guessedTitle = extractSeriesTitleFromTitle(streamTitle)
                if (targetSeriesId <= 0 && guessedTitle.isNotBlank()) {
                    val targetNorm = normalizeText(guessedTitle)
                    val catalog = XtreamApi.getSeries(dns, user, pass)
                    val found = catalog.firstOrNull { normalizeText(it.name) == targetNorm }
                        ?: catalog.firstOrNull {
                            val n = normalizeText(it.name)
                            n.isNotBlank() && (n.startsWith(targetNorm) || targetNorm.startsWith(n))
                        }
                    if (found != null) targetSeriesId = found.seriesId
                }
                if (targetSeriesId <= 0) return@launch

                val info = XtreamApi.getSeriesInfo(dns, user, pass, targetSeriesId) ?: return@launch
                val sortedMap = info.episodes?.toSortedMap(compareBy { it.toIntOrNull() ?: 999 }) ?: return@launch
                val urls = ArrayList<String>()
                val titles = ArrayList<String>()
                val ids = ArrayList<String>()
                val sTitle = info.info?.name?.takeIf { it.isNotBlank() } ?: guessedTitle

                sortedMap.forEach { (key, eps) ->
                    val sNumDefault = key.toIntOrNull() ?: 1
                    eps.forEach { ep ->
                        val sNum = if (ep.season > 0) ep.season else sNumDefault
                        urls.add(XtreamApi.buildSeriesEpisodeUrl(dns, user, pass, ep.id, ep.containerExtension))
                        titles.add("$sTitle - T${sNum}E${ep.episodeNum}")
                        ids.add(ep.id)
                    }
                }
                val idx = ids.indexOfFirst { epFromUrl.isNotBlank() && it == epFromUrl }
                    .let { if (it >= 0) it else urls.indexOf(streamUrl) }

                if (idx >= 0 && urls.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        seriesId = targetSeriesId
                        episodeId = ids[idx]
                        playlistUrls = urls
                        playlistTitles = titles
                        playlistIds = ids
                        playlistIndex = idx
                        updateEpisodeButtons()
                        persistCurrentProgress()
                    }
                }
            } catch (_: Exception) {
                // ignora silenciosamente se não for possível resolver a série
            }
        }
    }

    private fun switchChannel(delta: Int) {
        if (!isLive || playlistUrls.isEmpty()) return
        hideHandler.removeCallbacks(retryRunnable)
        val size = playlistUrls.size
        playlistIndex = (playlistIndex + delta + size) % size
        streamUrl = playlistUrls[playlistIndex]
        streamTitle = playlistTitles.getOrElse(playlistIndex) { "Canal ${playlistIndex + 1}" }
        retryCount = 0
        triedAltLiveFormat = false
        playCurrentUrl()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> {
                if (isLive && playlistUrls.isNotEmpty() && !binding.playerView.isControllerFullyVisible) {
                    switchChannel(-1)
                    return true
                }
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isLive && playlistUrls.isNotEmpty() && !binding.playerView.isControllerFullyVisible) {
                    switchChannel(1)
                    return true
                }
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (!isLive && hasNextEpisode()) {
                    switchEpisode(1)
                    return true
                }
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (!isLive && hasPrevEpisode()) {
                    switchEpisode(-1)
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                showHeaderTemporarily()
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        const val EXTRA_URL = "stream_url"
        const val EXTRA_TITLE = "stream_title"
        const val EXTRA_POSTER = "stream_poster"
        const val EXTRA_IS_LIVE = "is_live"
        const val EXTRA_RESUME_MS = "resume_ms"
        const val EXTRA_PLAYLIST_URLS = "playlist_urls"
        const val EXTRA_PLAYLIST_TITLES = "playlist_titles"
        const val EXTRA_PLAYLIST_IDS = "playlist_ids"
        const val EXTRA_PLAYLIST_INDEX = "playlist_index"
        const val EXTRA_SERIES_ID = "series_id"
        const val EXTRA_EPISODE_ID = "episode_id"
    }
}
