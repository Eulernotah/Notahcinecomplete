package com.notahtv.online.data

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import java.util.UUID

object DeviceIdentity {

    private const val PREFS = "notah_device_id"
    private const val KEY_MAC = "virtual_mac_v2"
    private const val KEY_DEVICE_KEY = "device_key_v2"

    // UUID oficial do Widevine DRM: retorna um ID único de hardware que NÃO muda ao reinstalar o APK
    private val WIDEVINE_UUID = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)

    @SuppressLint("HardwareIds")
    fun getMac(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_MAC, null)
        if (!saved.isNullOrBlank()) return saved

        val seed = getStableHardwareSeed(context)
        val hash = sha256("MAC_$seed")
        // Locally administered unicast MAC (starts with 02:)
        val bytes = listOf(
            "02",
            hash.substring(0, 2),
            hash.substring(2, 4),
            hash.substring(4, 6),
            hash.substring(6, 8),
            hash.substring(8, 10)
        )
        val mac = bytes.joinToString(":").uppercase()
        prefs.edit().putString(KEY_MAC, mac).apply()
        return mac
    }

    @SuppressLint("HardwareIds")
    fun getDeviceKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_DEVICE_KEY, null)
        if (!saved.isNullOrBlank()) return saved

        val seed = getStableHardwareSeed(context)
        val hash = sha256("KEY_$seed")
        val numeric = hash.substring(0, 8).toLong(16) % 900000L + 100000L
        val key = numeric.toString()
        prefs.edit().putString(KEY_DEVICE_KEY, key).apply()
        return key
    }

    @SuppressLint("HardwareIds")
    private fun getStableHardwareSeed(context: Context): String {
        // 1) Widevine Device Unique ID (único por aparelho físico, imune a reinstalação e troca de assinatura)
        val widevineId = getWidevineUniqueId()
        if (!widevineId.isNullOrBlank()) {
            return "WV_$widevineId"
        }

        // 2) Fallback para TV Boxes sem Widevine: combina ANDROID_ID (único por aparelho) com o hardware
        // evitando colisão de MAC entre TV Boxes idênticas do mesmo modelo/lote
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("9774d56d682e549c", ignoreCase = true) }

        val hwFingerprint = listOf(
            Build.BRAND,
            Build.MANUFACTURER,
            Build.MODEL,
            Build.DEVICE,
            Build.BOARD,
            Build.HARDWARE,
            Build.FINGERPRINT
        ).joinToString("|").trim()

        if (!androidId.isNullOrBlank()) {
            return "AID_${androidId}_HW_$hwFingerprint"
        }

        if (hwFingerprint.replace("|", "").isNotBlank()) {
            return "HW_$hwFingerprint"
        }

        return "UUID_${UUID.randomUUID()}"
    }

    @Suppress("DEPRECATION")
    private fun getWidevineUniqueId(): String? {
        var drm: MediaDrm? = null
        return try {
            drm = MediaDrm(WIDEVINE_UUID)
            val idBytes = drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID)
            if (idBytes.isNotEmpty()) {
                idBytes.joinToString("") { "%02X".format(it) }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    drm?.close()
                } else {
                    drm?.release()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02X".format(it) }
    }
}