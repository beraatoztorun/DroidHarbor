package com.droidharbor.android

import android.content.Context

object NotificationPreferences {
    private const val PREFS = "droidharbor_notifications"
    private const val ALLOWED = "allowed_packages"

    fun allowedPackages(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(ALLOWED, emptySet())
            ?.toSet().orEmpty()

    fun saveAllowedPackages(context: Context, packages: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(ALLOWED, packages).apply()
    }

    fun isAllowed(context: Context, packageName: String): Boolean =
        allowedPackages(context).contains(packageName)

    fun pause(context: Context, durationMs: Long) {
        val until = if (durationMs < 0) Long.MAX_VALUE else System.currentTimeMillis() + durationMs
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("paused_until", until).apply()
    }
    fun resume(context: Context) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("paused_until").apply() }
    fun isPaused(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("paused_until", 0) > System.currentTimeMillis()
}
