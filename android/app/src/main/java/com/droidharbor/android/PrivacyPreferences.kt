package com.droidharbor.android

import android.content.Context

object PrivacyPreferences {
    private const val PREFS = "droidharbor_privacy"
    fun enabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("hide_when_locked", true)
    fun setEnabled(context: Context, enabled: Boolean) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("hide_when_locked", enabled).apply() }
}
