package com.droidharbor.android

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import org.json.JSONObject
import java.net.ServerSocket
import java.util.concurrent.Executors

object PhoneCommandServer {
    private const val PORT = 47_835
    private val executor = Executors.newCachedThreadPool()
    @Volatile private var server: ServerSocket? = null

    fun start(context: Context) {
        if (server != null) return
        executor.execute {
            val active = runCatching { ServerSocket(PORT) }.getOrNull() ?: return@execute
            server = active
            while (!active.isClosed) {
                val socket = runCatching { active.accept() }.getOrNull() ?: break
                executor.execute {
                    socket.use {
                        if (!LocalNetworkPolicy.allows(it.inetAddress)) return@use
                        val address = it.inetAddress?.hostAddress.orEmpty()
                        if (ConnectionRateLimiter.blocked(address)) return@use
                        it.soTimeout = 5_000
                        val reader = it.getInputStream().bufferedReader()
                        val writer = it.getOutputStream().bufferedWriter()
                        val request = runCatching { JSONObject(String(PairCrypto.decrypt(EventSender.pairCode(context), android.util.Base64.decode(reader.readLine(), android.util.Base64.NO_WRAP)))) }.getOrNull()
                        if (request == null || !PairAuth.valid(EventSender.pairCode(context), request.optLong("timestamp"), request.optString("type"), request.optString("requestId"), request.optString("auth"))) {
                            ConnectionRateLimiter.failure(address)
                            return@use
                        }
                        ConnectionRateLimiter.success(address)
                        var ok = false
                        var message = "Komut uygulanamadı"
                        var ssid = ConnectionPreferences.trustedSsid(context)
                        if (request.optString("type") == "ringer_mode") {
                            val policy = context.getSystemService(NotificationManager::class.java)
                            if (policy.isNotificationPolicyAccessGranted) {
                                val audio = context.getSystemService(AudioManager::class.java)
                                val mode = when (request.optString("mode")) {
                                    "silent" -> AudioManager.RINGER_MODE_SILENT
                                    "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
                                    "normal" -> AudioManager.RINGER_MODE_NORMAL
                                    else -> -1
                                }
                                if (mode >= 0) ok = runCatching { audio.ringerMode = mode; true }.getOrDefault(false)
                                message = if (ok) "Telefonun ses modu değiştirildi" else "Ses modu değiştirilemedi"
                            }
                        } else {
                            when (request.optString("type")) {
                                "notification_pause" -> { NotificationPreferences.pause(context, request.optLong("duration")); ok = true; message = "Bildirim aktarımı duraklatıldı" }
                                "notification_resume" -> { NotificationPreferences.resume(context); ok = true; message = "Bildirim aktarımı devam ediyor" }
                                "trust_network" -> {
                                    ok = ConnectionPreferences.trustCurrent(context)
                                    ssid = ConnectionPreferences.trustedSsid(context)
                                    message = if (ok) "$ssid güvenilir ağ olarak kaydedildi" else "Wi-Fi adı okunamadı; telefonda Yakındaki cihazlar iznini kontrol et"
                                }
                                "clear_trusted_network" -> {
                                    ConnectionPreferences.clearTrusted(context); ssid = ""; ok = true
                                    message = "Güvenilir ağ kısıtlaması kaldırıldı"
                                }
                            }
                        }
                        val response = PairCrypto.encrypt(EventSender.pairCode(context), JSONObject()
                            .put("ok", ok).put("message", message).put("trustedSsid", ssid)
                            .put("currentSsid", ConnectionPreferences.currentSsid(context))
                            .put("networkAllowed", ConnectionPreferences.networkAllowed(context)).toString().toByteArray())
                        writer.write(android.util.Base64.encodeToString(response, android.util.Base64.NO_WRAP)); writer.newLine(); writer.flush()
                    }
                }
            }
            server = null
        }
    }
}
