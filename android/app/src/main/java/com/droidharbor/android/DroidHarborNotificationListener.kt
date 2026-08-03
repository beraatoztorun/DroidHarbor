package com.droidharbor.android

import android.app.Notification
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.media.AudioManager
import android.app.KeyguardManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap

class DroidHarborNotificationListener : NotificationListenerService() {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var heartbeatTask: ScheduledFuture<*>? = null
    private val recentNotifications = ConcurrentHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        PhoneFileServer.start(applicationContext)
        PhoneCommandServer.start(applicationContext)
        MacDiscovery.start(applicationContext)
        heartbeatTask?.cancel(false)
        heartbeatTask = executor.scheduleWithFixedDelay({
            // Keep the whole iteration isolated: one temporary Android/network error
            // must never terminate every future heartbeat.
            runCatching {
                val event = JSONObject()
                    .put("version", 1)
                    .put("type", "heartbeat")
                    .put("deviceName", "Android telefon")
                    .put("timestamp", System.currentTimeMillis())
                    .put("trustedSsid", ConnectionPreferences.trustedSsid(this))
                    .put("currentSsid", ConnectionPreferences.currentSsid(this))
                    .put("networkAllowed", ConnectionPreferences.networkAllowed(this))
                val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val audio = getSystemService(AudioManager::class.java)
                event.put("battery", if (level >= 0 && scale > 0) level * 100 / scale else -1)
                    .put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
                    .put("ringerMode", when (audio.ringerMode) {
                        AudioManager.RINGER_MODE_SILENT -> "silent"
                        AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                        else -> "normal"
                    })
                EventSender.send(this, event)
            }
        }, 0, 10, TimeUnit.SECONDS)
    }

    override fun onListenerDisconnected() {
        heartbeatTask?.cancel(false)
        heartbeatTask = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (NotificationPreferences.isPaused(this) || !ConnectionPreferences.networkAllowed(this)) return
        if (sbn.packageName == packageName) return
        if (!NotificationPreferences.isAllowed(this, sbn.packageName)) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = sbn.notification.extras
        val notificationTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        var body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (PrivacyPreferences.enabled(this) && getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            body = "Telefon kilitli • İçerik gizlendi"
        }
        if (notificationTitle.isBlank() && body.isBlank()) return

        val now = System.currentTimeMillis()
        val notificationWhen = sbn.notification.`when`
        val eventId = "${sbn.packageName}|${sbn.key}|${sbn.postTime}|$notificationWhen|$notificationTitle|$body"
        val previous = recentNotifications.put(eventId, now)
        val isDuplicate = previous != null && now - previous < 60_000
        if (isDuplicate) return
        if (recentNotifications.size > 200) {
            recentNotifications.entries.removeIf { now - it.value > 60_000 }
        }

        val appName = runCatching {
            val info = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(sbn.packageName)

        val event = JSONObject()
            .put("version", 1)
            .put("type", "notification")
            .put("deviceName", "Android telefon")
            .put("timestamp", System.currentTimeMillis())
            .put("eventId", eventId)
            .put("title", if (notificationTitle.isBlank()) appName else "$appName • $notificationTitle")
            .put("body", body)
            .put("packageName", sbn.packageName)
            .put("appName", appName)

        executor.execute { runCatching { EventSender.send(this, event) } }
    }

    override fun onDestroy() {
        heartbeatTask?.cancel(false)
        executor.shutdownNow()
        super.onDestroy()
    }
}
