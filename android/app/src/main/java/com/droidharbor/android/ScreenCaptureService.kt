package com.droidharbor.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.InetAddress
import java.util.UUID
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class ScreenCaptureService : Service() {
    companion object {
        const val ACTION_START = "com.droidharbor.android.START_CAPTURE"
        const val ACTION_STOP = "com.droidharbor.android.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val STREAM_PORT = 47_832
        @Volatile var isRunning = false
            private set
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var socket: Socket? = null
    private var output: DataOutputStream? = null
    private val sending = AtomicBoolean(false)
    private var lastFrameAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopCapture()
            ACTION_START -> if (!isRunning) startCapture(intent)
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        createChannel()
        startForeground(2001, buildNotification())

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT_DATA)
        } ?: run { stopSelf(); return }

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, resultData)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopCapture() }
        }, Handler(mainLooper))

        val metrics = resources.displayMetrics
        val width = 720
        val height = ((metrics.heightPixels.toFloat() / metrics.widthPixels) * width).roundToInt().let { if (it % 2 == 0) it else it + 1 }
        workerThread = HandlerThread("DroidHarborCapture").also { it.start() }
        val handler = Handler(workerThread!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameAt < 55 || !sending.compareAndSet(false, true)) return@setOnImageAvailableListener
                lastFrameAt = now
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width
                val paddedWidth = width + rowPadding / pixelStride
                val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(buffer)
                val frame = Bitmap.createBitmap(padded, 0, 0, width, height)
                padded.recycle()
                handler.post {
                    try { sendFrame(frame) } finally { frame.recycle(); sending.set(false) }
                }
            } finally { image.close() }
        }, handler)

        virtualDisplay = projection?.createVirtualDisplay(
            "DroidHarborScreen", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, handler
        )
        isRunning = true
    }

    private fun sendFrame(bitmap: Bitmap) {
        val host = EventSender.savedHost(this) ?: return
        try {
            if (socket?.isConnected != true || socket?.isClosed == true) {
                closeNetwork()
                val address = InetAddress.getByName(host)
                require(LocalNetworkPolicy.allows(address))
                socket = Socket().apply { connect(InetSocketAddress(address, STREAM_PORT), 3_000); tcpNoDelay = true }
                output = DataOutputStream(BufferedOutputStream(socket!!.getOutputStream(), 256 * 1024))
                val timestamp = System.currentTimeMillis()
                val requestId = UUID.randomUUID().toString()
                val auth = org.json.JSONObject().put("timestamp", timestamp)
                    .put("requestId", requestId)
                    .put("auth", PairAuth.sign(EventSender.pairCode(this), timestamp, "screen", requestId))
                    .toString().toByteArray(Charsets.UTF_8)
                output?.writeInt(auth.size); output?.write(auth); output?.flush()
            }
            val bytes = java.io.ByteArrayOutputStream(256 * 1024).use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 58, it)
                it.toByteArray()
            }
            val encrypted = PairCrypto.encrypt(EventSender.pairCode(this), bytes)
            output?.writeInt(encrypted.size)
            output?.write(encrypted)
            output?.flush()
        } catch (_: Exception) { closeNetwork() }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 2, stopIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, "droidharbor_connection")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("DroidHarbor ekran yansıtma")
            .setContentText("Android ekranı Mac'e aktarılıyor")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Durdur", stopPending).build())
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("droidharbor_connection", "DroidHarbor bağlantı durumu", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun stopCapture() {
        isRunning = false
        imageReader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release(); virtualDisplay = null
        imageReader?.close(); imageReader = null
        val activeProjection = projection
        projection = null
        runCatching { activeProjection?.stop() }
        runCatching {
            output?.writeInt(0)
            output?.flush()
        }
        closeNetwork()
        workerThread?.quitSafely(); workerThread = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun closeNetwork() {
        runCatching { output?.close() }; output = null
        runCatching { socket?.close() }; socket = null
    }

    override fun onDestroy() { if (isRunning) stopCapture(); super.onDestroy() }
}
