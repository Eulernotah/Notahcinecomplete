package com.notahtv.online.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import com.notahtv.online.R
import com.notahtv.online.config.DnsConfig
import com.notahtv.online.data.SessionManager
import com.notahtv.online.databinding.ActivitySplashBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private val fallbackHandler = Handler(Looper.getMainLooper())
    private var navigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Restaura cache local instantaneamente e atualiza painel em segundo plano
        DnsConfig.restoreLocalCache(this)
        GlobalScope.launch(Dispatchers.IO) {
            DnsConfig.loadPanelConfig(context = applicationContext, forceRefresh = true)
        }

        val videoUri = Uri.parse("android.resource://$packageName/${R.raw.intro_notah}")
        binding.videoSplash.setVideoURI(videoUri)
        binding.videoSplash.setOnCompletionListener { navigateNext() }
        binding.videoSplash.setOnErrorListener { _, _, _ ->
            navigateNext()
            true
        }
        binding.videoSplash.setOnPreparedListener { mp ->
            mp.isLooping = false
            binding.videoSplash.start()
        }

        // Trava de segurança para avançar após 4s caso algum aparelho não suporte o codec
        fallbackHandler.postDelayed({ navigateNext() }, 4000)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_BACK) {
            navigateNext()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        super.onDestroy()
        fallbackHandler.removeCallbacksAndMessages(null)
    }

    private fun navigateNext() {
        if (navigated) return
        navigated = true
        fallbackHandler.removeCallbacksAndMessages(null)
        val session = SessionManager(this)
        val next = if (session.isLoggedIn()) HomeActivity::class.java else LoginActivity::class.java
        startActivity(Intent(this, next))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }
}
