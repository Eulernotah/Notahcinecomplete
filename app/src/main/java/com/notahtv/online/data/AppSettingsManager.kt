package com.notahtv.online.data

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.text.InputType
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.notahtv.online.ui.FocusAnimator
import com.notahtv.online.ui.PlayerActivity
import java.text.Normalizer
import java.util.Locale

object AppSettingsManager {

    private const val PREFS = "notah_app_settings"
    private const val KEY_PARENTAL_ENABLED = "parental_enabled"
    private const val KEY_PARENTAL_PIN = "parental_pin"
    private const val KEY_LAYOUT_MODE = "layout_mode"       // AUTO, MOBILE_2, COMPACT_3, TV_4
    private const val KEY_STREAM_FORMAT = "stream_format"   // m3u8, ts
    private const val KEY_PLAYER_MODE = "player_mode"       // INTERNAL, VLC, MX, ASK

    const val DEFAULT_PIN = "0000"

    const val LAYOUT_AUTO = "AUTO"
    const val LAYOUT_MOBILE_2 = "MOBILE_2"
    const val LAYOUT_COMPACT_3 = "COMPACT_3"
    const val LAYOUT_TV_4 = "TV_4"

    const val FORMAT_HLS = "m3u8"
    const val FORMAT_MPEGTS = "ts"

    const val PLAYER_INTERNAL = "INTERNAL"
    const val PLAYER_VLC = "VLC"
    const val PLAYER_MX = "MX"
    const val PLAYER_ASK = "ASK"

    private val adultKeywords = listOf(
        "+18", "18+", "adulto", "adultos", "adult", "xxx", "porno", "sexo",
        "sex ", " sexy", "erotic", "erotico", "playboy", "prive", "brazzers",
        "xvideos", "onlyfans", "hot ", "canal adulto", "filmes adultos", "sensual"
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun syncToXtreamApi(context: Context) {
        XtreamApi.liveStreamFormat = getStreamFormat(context)
    }

    // ==================== CONTROLE PARENTAL (+18) ====================

    fun isParentalEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PARENTAL_ENABLED, true)

    fun setParentalEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PARENTAL_ENABLED, enabled).apply()
    }

    fun getParentalPin(context: Context): String =
        prefs(context).getString(KEY_PARENTAL_PIN, DEFAULT_PIN).orEmpty().ifBlank { DEFAULT_PIN }

    fun setParentalPin(context: Context, pin: String) {
        val clean = pin.trim().ifBlank { DEFAULT_PIN }
        prefs(context).edit().putString(KEY_PARENTAL_PIN, clean).apply()
    }

    fun isAdultCategory(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val norm = normalize(name)
        return adultKeywords.any { norm.contains(it) } ||
            Regex("\\b(xxx|18\\+|\\+18|porno|adulto|adultos|sexo)\\b").containsMatchIn(norm)
    }

    fun promptParentalPin(context: Context, title: String = "🔒 Conteúdo +18 Protegido", onUnlocked: () -> Unit) {
        fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()
        fun focusBg(normalHex: String, focusedHex: String, normalStrokeHex: String, focusedStrokeHex: String = "#FFFFFF"): StateListDrawable {
            val f = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor(focusedHex))
                setStroke(dp(3), Color.parseColor(focusedStrokeHex))
            }
            val n = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor(normalHex))
                setStroke(dp(1), Color.parseColor(normalStrokeHex))
            }
            return StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), f)
                addState(intArrayOf(android.R.attr.state_pressed), f)
                addState(intArrayOf(), n)
            }
        }

        var pinDialog: AlertDialog? = null
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.parseColor("#0B0F1A"))
        }
        root.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        })
        root.addView(TextView(context).apply {
            text = "Informe a senha do Controle Parental para acessar."
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13.5f
            setPadding(0, 0, 0, dp(12))
        })
        val input = EditText(context).apply {
            id = View.generateViewId()
            hint = "Digite o PIN (padrão: 0000)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = focusBg("#1E293B", "#0F172A", "#475569", "#F59E0B")
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        root.addView(input)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false
            clipToPadding = false
        }
        val btnCancel = TextView(context).apply {
            id = View.generateViewId()
            text = "Cancelar"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            background = focusBg("#334155", "#EF4444", "#64748B")
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(10) }
            setOnClickListener { pinDialog?.dismiss() }
        }.also { FocusAnimator.attach(it, scale = 1.05f) }

        val btnUnlock = TextView(context).apply {
            id = View.generateViewId()
            text = "🔓 Desbloquear"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            background = focusBg("#9A6B0A", "#EA580C", "#F59E0B")
            setOnClickListener {
                val entered = input.text.toString().trim()
                if (entered == getParentalPin(context)) {
                    pinDialog?.dismiss()
                    onUnlocked()
                } else {
                    Toast.makeText(context, "PIN incorreto.", Toast.LENGTH_SHORT).show()
                }
            }
        }.also { FocusAnimator.attach(it, scale = 1.05f) }

        input.nextFocusDownId = btnUnlock.id
        btnCancel.nextFocusUpId = input.id
        btnCancel.nextFocusRightId = btnUnlock.id
        btnUnlock.nextFocusUpId = input.id
        btnUnlock.nextFocusLeftId = btnCancel.id

        btnRow.addView(btnCancel)
        btnRow.addView(btnUnlock)
        root.addView(btnRow)

        pinDialog = AlertDialog.Builder(context)
            .setView(root)
            .setCancelable(true)
            .create()
        pinDialog.setOnShowListener { input.post { input.requestFocus() } }
        pinDialog.show()
    }

    // ==================== LAYOUT RESPONSIVO (CELULAR / TV) ====================

    fun getLayoutMode(context: Context): String =
        prefs(context).getString(KEY_LAYOUT_MODE, LAYOUT_AUTO) ?: LAYOUT_AUTO

    fun setLayoutMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_LAYOUT_MODE, mode).apply()
    }

    fun getLayoutLabel(context: Context): String = when (getLayoutMode(context)) {
        LAYOUT_MOBILE_2 -> "Celular (2 colunas)"
        LAYOUT_COMPACT_3 -> "Compacto (3 colunas)"
        LAYOUT_TV_4 -> "TV / Tela Grande (4 colunas)"
        else -> "Automático"
    }

    fun getGridColumns(context: Context): Int = when (getLayoutMode(context)) {
        LAYOUT_MOBILE_2 -> 2
        LAYOUT_COMPACT_3 -> 3
        LAYOUT_TV_4 -> 4
        else -> {
            val dm = context.resources.displayMetrics
            val widthDp = dm.widthPixels / dm.density
            val isPortrait = context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            when {
                isPortrait || widthDp < 560f -> 2
                widthDp < 820f -> 3
                else -> 4
            }
        }
    }

    // ==================== FORMATO DE STREAM (HLS / MPEG-TS) ====================

    fun getStreamFormat(context: Context): String =
        prefs(context).getString(KEY_STREAM_FORMAT, FORMAT_HLS) ?: FORMAT_HLS

    fun setStreamFormat(context: Context, format: String) {
        val clean = if (format == FORMAT_MPEGTS) FORMAT_MPEGTS else FORMAT_HLS
        prefs(context).edit().putString(KEY_STREAM_FORMAT, clean).apply()
        XtreamApi.liveStreamFormat = clean
    }

    fun getStreamFormatLabel(context: Context): String =
        if (getStreamFormat(context) == FORMAT_MPEGTS) "MPEG-TS (.ts)" else "HLS (.m3u8)"

    // ==================== PLAYER EXTERNO (INTERNO / VLC / MX) ====================

    fun getPlayerMode(context: Context): String =
        prefs(context).getString(KEY_PLAYER_MODE, PLAYER_INTERNAL) ?: PLAYER_INTERNAL

    fun setPlayerMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_PLAYER_MODE, mode).apply()
    }

    fun getPlayerLabel(context: Context): String = when (getPlayerMode(context)) {
        PLAYER_VLC -> "VLC Player"
        PLAYER_MX -> "MX Player"
        PLAYER_ASK -> "Escolher sempre"
        else -> "Player Interno"
    }

    fun openVideo(
        context: Context,
        url: String,
        title: String,
        posterUrl: String,
        isLive: Boolean,
        resumeMs: Long = 0L,
        playlistUrls: ArrayList<String>? = null,
        playlistTitles: ArrayList<String>? = null,
        playlistIndex: Int = 0,
        playlistIds: ArrayList<String>? = null,
        seriesId: Int = 0,
        episodeId: String = ""
    ) {
        val mode = getPlayerMode(context)
        if (mode != PLAYER_INTERNAL) {
            val launched = tryLaunchExternalPlayer(context, mode, url, title)
            if (launched) return
            Toast.makeText(
                context,
                "${getPlayerLabel(context)} não instalado. Abrindo no Player Interno.",
                Toast.LENGTH_SHORT
            ).show()
        }

        val intent = Intent(context, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URL, url)
            putExtra(PlayerActivity.EXTRA_TITLE, title)
            putExtra(PlayerActivity.EXTRA_POSTER, posterUrl)
            putExtra(PlayerActivity.EXTRA_IS_LIVE, isLive)
            if (resumeMs > 0L) putExtra(PlayerActivity.EXTRA_RESUME_MS, resumeMs)
            if (seriesId > 0) putExtra(PlayerActivity.EXTRA_SERIES_ID, seriesId)
            if (episodeId.isNotBlank()) putExtra(PlayerActivity.EXTRA_EPISODE_ID, episodeId)
            if (playlistUrls != null && playlistTitles != null) {
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_URLS, playlistUrls)
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_TITLES, playlistTitles)
                putExtra(PlayerActivity.EXTRA_PLAYLIST_INDEX, playlistIndex)
            }
            if (playlistIds != null) {
                putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_IDS, playlistIds)
            }
        }
        context.startActivity(intent)
    }

    private fun tryLaunchExternalPlayer(context: Context, mode: String, url: String, title: String): Boolean {
        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            putExtra("title", title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return when (mode) {
            PLAYER_VLC -> {
                tryStartWithPackage(context, baseIntent, "org.videolan.vlc")
            }
            PLAYER_MX -> {
                tryStartWithPackage(context, baseIntent, "com.mxtech.videoplayer.pro") ||
                    tryStartWithPackage(context, baseIntent, "com.mxtech.videoplayer.ad")
            }
            PLAYER_ASK -> {
                try {
                    context.startActivity(Intent.createChooser(baseIntent, "Abrir com player"))
                    true
                } catch (_: Exception) {
                    false
                }
            }
            else -> false
        }
    }

    private fun tryStartWithPackage(context: Context, baseIntent: Intent, pkg: String): Boolean {
        return try {
            val intent = Intent(baseIntent).apply { setPackage(pkg) }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(Locale("pt", "BR")), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
