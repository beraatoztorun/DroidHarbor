package com.droidharbor.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.DataInputStream
import java.net.ServerSocket
import java.util.concurrent.Executors

object PhoneFileServer {
    private const val PORT = 47_834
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
                        it.soTimeout = 10_000
                        runCatching {
                            val input = DataInputStream(it.getInputStream().buffered())
                            val headerSize = input.readInt()
                            require(headerSize in 1..65_536)
                            val header = ByteArray(headerSize).also(input::readFully)
                            val metadata = JSONObject(String(PairCrypto.decrypt(EventSender.pairCode(context), header), Charsets.UTF_8))
                            require(PairAuth.valid(EventSender.pairCode(context), metadata.optLong("timestamp"), "file", metadata.optString("requestId"), metadata.optString("auth")))
                            ConnectionRateLimiter.success(address)
                            val name = metadata.optString("name", "DroidHarbor-dosya").replace(Regex("[\\\\/]"), "_")
                            val size = metadata.getLong("size")
                            require(size in 0..500_000_000)
                            val encrypted = ByteArray(size.toInt()).also { input.readFully(it) }
                            val plain = PairCrypto.decrypt(EventSender.pairCode(context), encrypted)
                            val pendingFolder = java.io.File(context.cacheDir, "droidharbor_pending").apply { mkdirs() }
                            val pending = java.io.File(pendingFolder, java.util.UUID.randomUUID().toString())
                            pending.writeBytes(plain)
                            showApproval(context, pending, name)
                        }.onFailure { ConnectionRateLimiter.failure(address) }
                    }
                }
            }
            server = null
        }
    }

    private fun showApproval(context: Context, file: java.io.File, name: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("droidharbor_files", "DroidHarbor dosya istekleri", NotificationManager.IMPORTANCE_HIGH))
        val id = file.name.hashCode()
        fun actionIntent(action: String, requestCode: Int) = PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, IncomingFileReceiver::class.java).setAction(action)
                .putExtra("path", file.absolutePath).putExtra("name", name).putExtra("notification_id", id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(context, "droidharbor_files")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Mac dosya göndermek istiyor")
            .setContentText(name)
            .setAutoCancel(false)
            .addAction(Notification.Action.Builder(null, "Reddet", actionIntent(IncomingFileReceiver.ACTION_REJECT, id)).build())
            .addAction(Notification.Action.Builder(null, "Kabul et", actionIntent(IncomingFileReceiver.ACTION_ACCEPT, id + 1)).build())
            .build()
        manager.notify(id, notification)
    }
}
