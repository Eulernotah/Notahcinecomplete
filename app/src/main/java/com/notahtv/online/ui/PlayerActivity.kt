package com.notahtv.online.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.notahtv.online.data.WatchHistoryManager
import com.notahtv.online.databinding.ActivityPlayerBinding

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
    private var playlistIndex: Int = 0
    private var retryCount: Int = 0
    private var triedAltLiveFormat: Boolean = false

    private val hideHandler = Handler(Looper.getMainLooper())
    private val hideHeaderRunnable = Runnable {
        binding.overlayHeader.visibility = View.GONE
    }
    private val retryRunnable = Runnable {
        playCurrentUrl()
    }
    private val saveProgressRunnable = object : Runnable {
        override fun run() {
            persistCurrentProgress()
            hideHandler.postDelayed(this, 10_000)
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
        playlistIndex = intent.getIntExtra(EXTRA_PLAYLIST_INDEX, 0)

        binding.tvPlayingTitle.text = streamTitle
        showHeaderTemporarily()
    }

    override fun onStart() {
        super.onStart()
        initPlayer()
        hideHandler.postDelayed(saveProgressRunnable, 10_000)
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
                        showHeaderTemporarily()
                        persistCurrentProgress()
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
            durationMs = dur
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
        const val EXTRA_PLAYLIST_INDEX = "playlist_index"
    }
}
