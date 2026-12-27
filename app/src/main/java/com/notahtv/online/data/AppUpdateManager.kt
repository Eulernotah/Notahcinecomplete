package com.notahtv.online.data

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object AppUpdateManager {

    private const val RELEASES_API =
        "https://api.github.com/repos/Eulernotah/Notahcinecomplete/releases/latest"

    @Volatile
    private var checkedThisSession = false

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun getCurrentVersionName(context: AppCompatActivity): String {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pInfo.versionName.orEmpty().ifBlank { "1.0.0" }
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    private fun parseVersionParts(ver: String): List<Int> {
        return ver.removePrefix("v").removePrefix("V")
            .split(Regex("[^0-9]+"))
            .filter { it.isNotBlank() }
            .map { it.toIntOrNull() ?: 0 }
    }

    private fun isNewerVersion(remote: String, local: String): Boolean {
        val a = parseVersionParts(remote)
        val b = parseVersionParts(local)
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x > y) return true
            if (x < y) return false
        }
        return false
    }

    fun checkForUpdate(activity: AppCompatActivity, silent: Boolean = true) {
        if (silent && checkedThisSession) return
        checkedThisSession = true

        val currentVer = getCurrentVersionName(activity)
        if (!silent) {
            Toast.makeText(activity, "Verificando atualizações...", Toast.LENGTH_SHORT).show()
        }

        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url(RELEASES_API)
                    .header("User-Agent", "NotahCineTV-Android-Updater")
                    .header("Accept", "application/vnd.github+json")
                    .get()
                    .build()

                val result = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name", "").trim()
                    val assets = json.optJSONArray("assets")
                    var apkUrl: String? = null
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name", "")
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                                break
                            }
                        }
                    }
                    if (tag.isNotBlank() && apkUrl != null) Pair(tag, apkUrl) else null
                }

                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    if (result == null) {
                        if (!silent) Toast.makeText(activity, "Sem atualização encontrada.", Toast.LENGTH_SHORT).show()
                        return@withContext
                    }
                    val (tag, apkUrl) = result
                    val cleanTag = tag.removePrefix("v").removePrefix("V")
                    if (!isNewerVersion(cleanTag, currentVer)) {
                        if (!silent) Toast.makeText(activity, "Você já está na versão mais recente (v$currentVer).", Toast.LENGTH_SHORT).show()
                        return@withContext
                    }

                    AlertDialog.Builder(activity)
                        .setTitle("Nova versão disponível (v$cleanTag)")
                        .setMessage("Você está usando a v$currentVer. Deseja baixar e instalar a atualização agora?")
                        .setPositiveButton("Atualizar Agora") { _, _ ->
                            downloadAndInstall(activity, apkUrl)
                        }
                        .setNegativeButton("Depois", null)
                        .show()
                }
            } catch (_: Exception) {
                if (!silent) {
                    withContext(Dispatchers.Main) {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            Toast.makeText(activity, "Erro ao verificar atualização.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    private fun downloadAndInstall(activity: AppCompatActivity, apkUrl: String) {
        Toast.makeText(activity, "Baixando atualização...", Toast.LENGTH_LONG).show()
        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "notah-cine-update.apk")
                if (apkFile.exists()) apkFile.delete()

                val req = Request.Builder()
                    .url(apkUrl)
                    .header("User-Agent", "NotahCineTV-Android-Updater")
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IllegalStateException("Resposta vazia")
                    body.byteStream().use { input ->
                        FileOutputStream(apkFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    launchApkInstaller(activity, apkFile)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        Toast.makeText(activity, "Falha ao baixar atualização: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun launchApkInstaller(activity: AppCompatActivity, apkFile: File) {
        val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apkFile)
        } else {
            Uri.fromFile(apkFile)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(
                activity,
                "Permita 'Instalar apps desconhecidos' para atualizar o NOTAH CINE TV.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
