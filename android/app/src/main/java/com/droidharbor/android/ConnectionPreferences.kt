package com.droidharbor.android

import android.content.Context
import android.net.wifi.WifiManager

object ConnectionPreferences {
    private const val PREFS = "droidharbor_profiles"
    fun currentSsid(context: Context): String = runCatching {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        wifi.connectionInfo.ssid.trim('"').takeUnless { it == "<unknown ssid>" }.orEmpty()
    }.getOrDefault("")
    fun trustCurrent(context: Context): Boolean {
        val ssid = currentSsid(context); if (ssid.isBlank()) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("trusted_ssid", ssid).apply(); return true
    }
    fun trustedSsid(context: Context): String = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("trusted_ssid", "").orEmpty()
    fun clearTrusted(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("trusted_ssid").apply()
    }
    fun networkAllowed(context: Context): Boolean = trustedSsid(context).let { it.isBlank() || it == currentSsid(context) }
}
