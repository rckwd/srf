package com.srf.scanner

import android.content.Context
import android.content.SharedPreferences

/**
 * Penyimpanan pengaturan terisolasi di `srf_settings_prefs`
 * terpisah dari antrean offline dan riwayat scan (`srf_queue_db`).
 */
class SettingsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("srf_settings_prefs", Context.MODE_PRIVATE)

    var allowShopee: Boolean
        get() = prefs.getBoolean("filter_shopee", true)
        set(value) = prefs.edit().putBoolean("filter_shopee", value).apply()

    var allowTiktok: Boolean
        get() = prefs.getBoolean("filter_tiktok", true)
        set(value) = prefs.edit().putBoolean("filter_tiktok", value).apply()

    var allowLazada: Boolean
        get() = prefs.getBoolean("filter_lazada", true)
        set(value) = prefs.edit().putBoolean("filter_lazada", value).apply()

    var appUrl: String
        get() = prefs.getString("app_url", "") ?: ""
        set(value) = prefs.edit().putString("app_url", value.trim()).apply()

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(value) = prefs.edit().putString("api_key", value.trim()).apply()

    var deviceName: String
        get() = prefs.getString("device_name", "HP-PACKING") ?: "HP-PACKING"
        set(value) = prefs.edit().putString("device_name", value.trim()).apply()

    var ttsEnabled: Boolean
        get() = prefs.getBoolean("tts_global", true)
        set(value) = prefs.edit().putBoolean("tts_global", value).apply()

    fun isMarketplaceAllowed(mp: String): Boolean {
        return when (mp.uppercase()) {
            "SHOPEE" -> allowShopee
            "TIKTOK" -> allowTiktok
            "LAZADA" -> allowLazada
            else -> true
        }
    }

    fun getActiveMarketplaceLabel(): String {
        val list = mutableListOf<String>()
        if (allowShopee) list.add("SHOPEE")
        if (allowTiktok) list.add("TIKTOK")
        if (allowLazada) list.add("LAZADA")
        return if (list.isEmpty()) {
            "SEMUA MARKETPLACE OFF — SCAN DITOLAK"
        } else {
            "MARKETPLACE AKTIF: " + list.joinToString(" • ")
        }
    }
}
