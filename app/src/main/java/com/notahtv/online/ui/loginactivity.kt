package com.notahtv.online.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.notahtv.online.R
import com.notahtv.online.config.DnsConfig
import com.notahtv.online.data.CatalogCache
import com.notahtv.online.data.DeviceIdentity
import com.notahtv.online.data.M3uParser
import com.notahtv.online.data.PanelApi
import com.notahtv.online.data.RemotePlaylist
import com.notahtv.online.data.SessionManager
import com.notahtv.online.data.XtreamApi
import com.notahtv.online.databinding.ActivityLoginBinding
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var session: SessionManager
    private lateinit var deviceMac: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Garante que nenhum link de painel apareça na tela (mesmo em layouts alternativos)
        hidePanelUrlTexts(binding.root)

        session = SessionManager(this)
        deviceMac = DeviceIdentity.getMac(this)

        binding.tvDeviceMac.text = deviceMac
        applyRemoteBranding()

        FocusAnimator.attach(
            binding.btnSyncMac, binding.btnLogin, binding.btnOpenM3uDialog, binding.btnAutoTest,
            scale = 1.04f
        )

        binding.etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptXtreamLogin()
                true
            } else {
                false
            }
        }

        binding.btnSyncMac.setOnClickListener { syncByMac() }
        binding.btnLogin.setOnClickListener { attemptXtreamLogin() }
        binding.btnOpenM3uDialog.setOnClickListener { openM3uDialog() }
        binding.btnAutoTest.setOnClickListener { triggerAutoTest() }

        binding.btnSyncMac.requestFocus()
    }

    private fun hidePanelUrlTexts(view: View) {
        if (view is TextView && view !is EditText) {
            val txt = view.text?.toString().orEmpty().lowercase()
            if (txt.contains("sites.google.com") || txt.contains("painel:") || txt.contains("view/notahtv")) {
                view.text = "Envie este MAC ao suporte para ativação"
            }
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                hidePanelUrlTexts(view.getChildAt(i))
            }
        }
    }

    private fun applyRemoteBranding() {
        val cfg = DnsConfig.cachedConfig
        if (cfg.appMessage.isNotBlank()) binding.tvAppMessage.text = cfg.appMessage
        if (cfg.logoUrl.isNotBlank()) {
            Glide.with(this)
                .load(cfg.logoUrl)
                .placeholder(R.drawable.logo_notah)
                .error(R.drawable.logo_notah)
                .into(binding.ivLoginLogo)
        }
        if (cfg.backgroundUrl.isNotBlank()) {
            Glide.with(this)
                .load(cfg.backgroundUrl)
                .centerCrop()
                .into(binding.ivBackground)
        }
        if (cfg.testApiUrl.isNotBlank()) {
            binding.btnAutoTest.visibility = View.VISIBLE
        }
        hidePanelUrlTexts(binding.root)
    }

    private fun openM3uDialog() {
        val input = EditText(this).apply {
            hint = "http://servidor.com/get.php?username=..."
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Entrar com Link M3U")
            .setView(input)
            .setPositiveButton("Conectar") { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    activateM3uOrUpgradeToXtream(url, "Lista M3U")
                } else {
                    showError("Informe um link M3U válido começando com http:// ou https://")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun attemptXtreamLogin(
        userOverride: String? = null,
        passOverride: String? = null,
        preferredDns: String = "",
        playlistName: String = "Lista Principal",
        fallbackM3uUrl: String = ""
    ) {
        val user = (userOverride ?: binding.etUsername.text.toString()).trim()
        val pass = (passOverride ?: binding.etPassword.text.toString()).trim()
        val cleanDns = normalizeDns(preferredDns)

        if (user.isEmpty() || pass.isEmpty()) {
            if (fallbackM3uUrl.isNotBlank()) {
                CatalogCache.clear()
                session.saveM3uSession(fallbackM3uUrl, playlistName)
                goToHome()
                return
            }
            showError("Informe usuário e senha para continuar.")
            return
        }

        setLoading(true)
        binding.tvError.visibility = View.GONE

        lifecycleScope.launch {
            val result = XtreamApi.loginWithFailover(user, pass, cleanDns)
            setLoading(false)

            if (result.success) {
                CatalogCache.clear()
                val info = result.authResponse?.userInfo
                session.saveXtreamSession(
                    dns = result.activeDns,
                    username = user,
                    password = pass,
                    expDateUnix = info?.expDate,
                    status = info?.status,
                    playlistName = playlistName
                )
                goToHome()
            } else if (fallbackM3uUrl.isNotBlank()) {
                // Fallback seguro: se o servidor não respondeu na API Xtream, abre direto como M3U
                CatalogCache.clear()
                session.saveM3uSession(fallbackM3uUrl, playlistName)
                goToHome()
            } else {
                showError(result.errorMessage.ifBlank { "Falha ao autenticar." })
            }
        }
    }

    private fun normalizeDns(raw: String): String {
        return DnsConfig.normalizeDns(raw)
    }

    private fun syncByMac() {
        setLoading(true)
        binding.tvError.visibility = View.GONE

        lifecycleScope.launch {
            val resp = PanelApi.fetchPlaylistsByMac(deviceMac)
            // Aplica e salva imediatamente os DNS atualizados retornados pelo painel
            if (resp.config != null) {
                DnsConfig.applyRemoteConfig(this@LoginActivity, resp.config)
                applyRemoteBranding()
            }
            setLoading(false)

            if (!resp.ok) {
                showError(resp.error ?: "Erro ao conectar pelo MAC. Tente novamente.")
                return@launch
            }

            val playlists = resp.playlists
            if (playlists.isEmpty()) {
                showError("Nenhuma lista ativa encontrada para o MAC $deviceMac. Envie este MAC ao suporte.")
                return@launch
            }

            session.savePlaylistsCache(playlists)
            if (playlists.size == 1) {
                activateRemotePlaylist(playlists[0])
            } else {
                showPlaylistPicker(playlists)
            }
        }
    }

    private fun showPlaylistPicker(playlists: List<RemotePlaylist>) {
        val names = playlists.map { "${it.nomeLista.ifBlank { "Lista" }} (${it.tipo.ifBlank { "XTREAM" }})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Selecione uma Lista")
            .setItems(names) { _, which -> activateRemotePlaylist(playlists[which]) }
            .show()
    }

    private fun activateRemotePlaylist(pl: RemotePlaylist) {
        val cleanName = pl.nomeLista.trim().ifBlank { "Lista Principal" }
        val cleanM3u = pl.m3uUrl.trim()
        val cleanUser = pl.usuario.trim()
        val cleanPass = pl.senha.trim()
        val cleanDns = normalizeDns(pl.dns)

        if (cleanM3u.isNotBlank() && (pl.tipo.equals("M3U", ignoreCase = true) || cleanUser.isBlank())) {
            activateM3uOrUpgradeToXtream(cleanM3u, cleanName)
        } else {
            attemptXtreamLogin(
                userOverride = cleanUser,
                passOverride = cleanPass,
                preferredDns = cleanDns,
                playlistName = cleanName
            )
        }
    }

    private fun activateM3uOrUpgradeToXtream(m3uUrl: String, playlistName: String) {
        setLoading(true)
        binding.tvError.visibility = View.GONE
        lifecycleScope.launch {
            val resolvedUrl = M3uParser.resolveFinalUrl(m3uUrl)
            val extracted = M3uParser.extractXtreamCredentials(resolvedUrl)
            setLoading(false)
            if (extracted != null) {
                attemptXtreamLogin(
                    userOverride = extracted.username,
                    passOverride = extracted.password,
                    preferredDns = extracted.dns,
                    playlistName = playlistName,
                    fallbackM3uUrl = resolvedUrl
                )
            } else {
                CatalogCache.clear()
                session.saveM3uSession(resolvedUrl, playlistName)
                goToHome()
            }
        }
    }

    private fun triggerAutoTest() {
        val url = DnsConfig.cachedConfig.testApiUrl
        if (url.isBlank()) {
            showError("Teste automático indisponível no momento.")
            return
        }
        setLoading(true)
        binding.tvError.visibility = View.GONE

        lifecycleScope.launch {
            val test = PanelApi.requestAutoTest(url, deviceMac)
            setLoading(false)
            if (!test.success) {
                showError(test.error)
                return@launch
            }
            if (test.m3uUrl.isNotBlank()) {
                activateM3uOrUpgradeToXtream(test.m3uUrl, "Teste Automático")
            } else {
                attemptXtreamLogin(
                    userOverride = test.username,
                    passOverride = test.password,
                    preferredDns = test.dns,
                    playlistName = "Teste Automático"
                )
            }
        }
    }

    private fun goToHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    private fun setLoading(loading: Boolean) {
        binding.progressLogin.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnLogin.isEnabled = !loading
        binding.btnSyncMac.isEnabled = !loading
        binding.btnOpenM3uDialog.isEnabled = !loading
        binding.btnAutoTest.isEnabled = !loading
    }

    private fun showError(msg: String) {
        binding.tvError.text = msg
        binding.tvError.visibility = View.VISIBLE
    }
}