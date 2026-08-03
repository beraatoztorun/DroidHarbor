package com.droidharbor.android

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.Build
import android.provider.MediaStore
import java.io.File

class IncomingFileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val path = intent.getStringExtra("path") ?: return
        val name = intent.getStringExtra("name") ?: "DroidHarbor-dosya"
        val id = intent.getIntExtra("notification_id", 0)
        val pending = File(path)
        if (intent.action == ACTION_ACCEPT && pending.exists()) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DroidHarbor")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Dosya oluşturulamadı")
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        pending.inputStream().use { it.copyTo(output) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                } else {
                    @Suppress("DEPRECATION")
                    val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DroidHarbor")
                    check(folder.exists() || folder.mkdirs()) { "İndirme klasörü oluşturulamadı" }
                    pending.inputStream().use { input -> File(folder, name).outputStream().use { input.copyTo(it) } }
                }
            }
        }
        pending.delete()
        context.getSystemService(NotificationManager::class.java).cancel(id)
    }

    companion object {
        const val ACTION_ACCEPT = "com.droidharbor.android.ACCEPT_FILE"
        const val ACTION_REJECT = "com.droidharbor.android.REJECT_FILE"
    }
}
