package com.notahtv.online.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

object DeviceIdentity {

    private const val PREFS = "notah_device_id"
    private const val KEY_MAC = "virtual_mac"
    private const val KEY_DEVICE_KEY = "device_key"

    @SuppressLint("HardwareIds")
    fun getMac(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_MAC, null)
        if (!saved.isNullOrBlank()) return saved

        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: System.currentTimeMillis().toString()
        val hash = sha256(androidId)
        // Locally administered unicast MAC (starts with 02:)
        val bytes = listOf("02", hash.substring(0, 2), hash.substring(2, 4), hash.substring(4, 6), hash.substring(6, 8), hash.substring(8, 10))
        val mac = bytes.joinToString(":").uppercase()
        prefs.edit().putString(KEY_MAC, mac).apply()
        return mac
    }

    @SuppressLint("HardwareIds")
    fun getDeviceKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_DEVICE_KEY, null)
        if (!saved.isNullOrBlank()) return saved

        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: System.currentTimeMillis().toString()
        val hash = sha256("KEY_$androidId")
        val numeric = hash.substring(0, 8).toLong(16) % 900000L + 100000L
        val key = numeric.toString()
        prefs.edit().putString(KEY_DEVICE_KEY, key).apply()
        return key
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02X".format(it) }
    }
}
