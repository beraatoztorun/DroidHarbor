package com.droidharbor.android

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.ClipboardManager
import android.content.ClipData
import android.content.pm.PackageManager
import android.graphics.Color
import android.content.res.Configuration
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.provider.OpenableColumns
import android.net.Uri
import java.io.DataOutputStream
import java.net.Socket
import java.net.InetSocketAddress
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var nsdManager: NsdManager
    private var statusText by mutableStateOf("Mac aranıyor…")
    private var macHost by mutableStateOf("")
    private var notificationAccess by mutableStateOf(false)
    private var appNotificationsAllowed by mutableStateOf(false)
    private var selectedAppCount by mutableStateOf(0)
    private var connected by mutableStateOf(false)
    private var mirroring by mutableStateOf(false)
    private var soundControlAccess by mutableStateOf(false)
    private var transferProgress by mutableStateOf<Float?>(null)
    private var transferStatus by mutableStateOf("")
    private var pairingCode by mutableStateOf("")
    private var privacyEnabled by mutableStateOf(true)
    private var trustedSsid by mutableStateOf("")
    private var currentSsid by mutableStateOf("")
    private val cancelTransfer = AtomicBoolean(false)
    private var consecutiveProbeFailures = 0
    private val connectionHandler = Handler(Looper.getMainLooper())
    private val connectionProbe = object : Runnable {
        override fun run() {
            executor.execute {
                val reachable = runCatching { EventSender.send(this@MainActivity, baseEvent("presence")) }.getOrDefault(false)
                runOnUiThread {
                    if (reachable) {
                        consecutiveProbeFailures = 0
                        connected = true
                        statusText = "Mac bağlantısı doğrulandı"
                    } else {
                        consecutiveProbeFailures++
                        if (consecutiveProbeFailures >= 5) {
                            connected = false
                            statusText = "Mac bağlantısı kesildi"
                        } else if (connected) {
                            statusText = "Bağlantı kontrol ediliyor…"
                        }
                    }
                }
            }
            connectionHandler.postDelayed(this, 3_000)
        }
    }
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> appNotificationsAllowed = granted }
    private val wifiPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java)
                .setAction(ScreenCaptureService.ACTION_START)
                .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                .putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
            mirroring = true
            statusText = "Ekran Mac'e yansıtılıyor"
        } else statusText = "Ekran paylaşma izni verilmedi"
    }
    private val filePickerLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) sendFilesToMac(uris)
    }

    private val discovery = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) { statusText = "Mac aranıyor…" }
        override fun onServiceFound(service: NsdServiceInfo) {
            if (!service.serviceType.startsWith("_droidharbor._tcp")) return
            nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) = Unit
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host.hostAddress ?: return
                    executor.execute {
                        val verified = EventSender.verifyAndSaveHost(this@MainActivity, host)
                        runOnUiThread {
                            if (verified) {
                                macHost = host
                                connected = true
                                statusText = "Mac güvenli olarak bulundu"
                            } else if (pairingCode.length != 12) {
                                statusText = "Mac bulundu — güvenli eşleştirmeyi tamamla"
                            }
                        }
                    }
                }
            })
        }
        override fun onServiceLost(service: NsdServiceInfo) {
            // Bonjour announcements can briefly disappear during an ordinary Wi-Fi
            // refresh. The authenticated connection probe decides the real state.
        }
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, code: Int) {
            runOnUiThread { statusText = "Otomatik keşif kullanılamıyor" }
        }
        override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureSystemBars()
        createConnectionNotificationChannel()
        nsdManager = getSystemService(NSD_SERVICE) as NsdManager
        PhoneFileServer.start(applicationContext)
        PhoneCommandServer.start(applicationContext)
        MacDiscovery.start(applicationContext)
        macHost = EventSender.savedHost(this).orEmpty()
        pairingCode = EventSender.pairCode(this)
        privacyEnabled = PrivacyPreferences.enabled(this)
        handlePairingLink(intent)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
            wifiPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        setContent {
            DroidHarborTheme {
                DroidHarborHomeV2(
                    status = statusText,
                    connected = connected,
                    host = macHost,
                    notificationAccess = notificationAccess,
                    appNotificationsAllowed = appNotificationsAllowed,
                    selectedCount = selectedAppCount,
                    mirroring = mirroring,
                    soundControlAccess = soundControlAccess,
                    transferProgress = transferProgress,
                    transferStatus = transferStatus,
                    pairingCode = pairingCode,
                    privacyEnabled = privacyEnabled,
                    trustedSsid = trustedSsid,
                    currentSsid = currentSsid,
                    onHostChange = { macHost = it },
                    onPairingCodeChange = { pairingCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(12) },
                    onSavePairing = { EventSender.savePairCode(this, pairingCode); statusText = "Eşleştirme anahtarı kaydedildi" },
                    onClearPairing = { EventSender.clearPairing(this); pairingCode = ""; macHost = ""; connected = false; statusText = "Mac eşleşmesi kaldırıldı" },
                    onTogglePrivacy = { privacyEnabled = !privacyEnabled; PrivacyPreferences.setEnabled(this, privacyEnabled) },
                    onClearTrustedNetwork = { ConnectionPreferences.clearTrusted(this); refreshNetworkProfile(); statusText = "Güvenilir ağ kısıtlaması kaldırıldı" },
                    onConnect = { saveAndTest(macHost) },
                    onNotificationAccess = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    onAppNotifications = { requestAppNotificationPermission() },
                    onSelectApps = { startActivity(Intent(this, AppSelectionActivity::class.java)) },
                    onToggleMirroring = { if (mirroring) stopMirroring() else startMirroring() },
                    onSendClipboard = { sendClipboardToMac() },
                    onReceiveClipboard = { receiveClipboardFromMac() },
                    onSendFile = { filePickerLauncher.launch(arrayOf("*/*")) },
                    onCancelTransfer = { cancelTransfer.set(true) },
                    onSoundPermission = { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
                    onTest = { sendTest() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePairingLink(intent)
    }

    private fun handlePairingLink(intent: Intent?) {
        val code = intent?.data?.takeIf { it.scheme == "droidharbor" && it.host == "pair" }?.getQueryParameter("code")
            ?.uppercase()?.filter { it.isLetterOrDigit() }?.take(12).orEmpty()
        if (code.length == 12) {
            pairingCode = code
            EventSender.savePairCode(this, code)
            statusText = "QR ile güvenli eşleştirme tamamlandı"
        }
    }

    override fun onStart() {
        super.onStart()
        runCatching { nsdManager.discoverServices("_droidharbor._tcp", NsdManager.PROTOCOL_DNS_SD, discovery) }
        connectionHandler.removeCallbacks(connectionProbe)
        connectionHandler.post(connectionProbe)
    }

    override fun onResume() {
        super.onResume()
        notificationAccess = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
        appNotificationsAllowed = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        selectedAppCount = NotificationPreferences.allowedPackages(this).size
        mirroring = ScreenCaptureService.isRunning
        soundControlAccess = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        refreshNetworkProfile()
    }

    private fun refreshNetworkProfile() {
        trustedSsid = ConnectionPreferences.trustedSsid(this)
        currentSsid = ConnectionPreferences.currentSsid(this)
    }


    override fun onStop() {
        connectionHandler.removeCallbacks(connectionProbe)
        runCatching { nsdManager.stopServiceDiscovery(discovery) }
        super.onStop()
    }

    private fun saveAndTest(host: String) {
        val clean = host.trim()
        if (clean.isEmpty()) { statusText = "Mac IP adresini gir"; return }
        statusText = "Bağlantı kontrol ediliyor…"
        executor.execute {
            val result = EventSender.verifyAndSaveHost(this, clean)
            runOnUiThread {
                connected = result
                if (result) macHost = clean
                statusText = if (result) "Mac güvenli olarak doğrulandı" else "Mac doğrulanamadı — eşleştirme anahtarını kontrol et"
            }
        }
    }

    private fun createConnectionNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    "droidharbor_connection",
                    "DroidHarbor bağlantı durumu",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Arka plan bağlantısı ve yansıtma durumunu gösterir." }
            )
        }
    }

    private fun requestAppNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            appNotificationsAllowed = true
        }
    }

    private fun sendTest() {
        statusText = "Test gönderiliyor…"
        executor.execute {
            val event = baseEvent("test_notification")
                .put("title", "DroidHarbor bağlı")
                .put("body", "Android telefondan test bildirimi")
            val result = runCatching { EventSender.send(this, event) }.getOrDefault(false)
            runOnUiThread { statusText = if (result) "Test bildirimi gönderildi" else "Gönderilemedi" }
        }
    }

    private fun startMirroring() {
        if (EventSender.savedHost(this).isNullOrBlank()) {
            statusText = "Önce Mac IP adresini kaydet"
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && !appNotificationsAllowed) {
            requestAppNotificationPermission()
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun stopMirroring() {
        startService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
        mirroring = false
        statusText = "Ekran yansıtma durduruldu"
    }

    private fun sendClipboardToMac() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isBlank()) { statusText = "Telefon panosunda metin yok"; return }
        statusText = "Pano Mac'e gönderiliyor…"
        executor.execute {
            val event = baseEvent("clipboard_push").put("text", text)
            val sent = runCatching { EventSender.send(this, event) }.getOrDefault(false)
            runOnUiThread { statusText = if (sent) "Telefon panosu Mac'e kopyalandı" else "Pano gönderilemedi" }
        }
    }

    private fun receiveClipboardFromMac() {
        statusText = "Mac panosu alınıyor…"
        executor.execute {
            val response = runCatching { EventSender.request(this, baseEvent("clipboard_pull")) }.getOrNull()
            val text = response?.optString("text").orEmpty()
            runOnUiThread {
                if (text.isBlank()) statusText = "Mac panosunda metin yok"
                else {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Mac panosu", text))
                    statusText = "Mac panosu telefona kopyalandı"
                }
            }
        }
    }

    private fun sendFilesToMac(uris: List<Uri>) {
        val host = EventSender.savedHost(this)
        if (host.isNullOrBlank()) { statusText = "Önce Mac bağlantısını kur"; return }
        statusText = "${uris.size} dosya Mac'e gönderiliyor…"
        transferStatus = "1/${uris.size} hazırlanıyor"
        transferProgress = 0f
        cancelTransfer.set(false)
        executor.execute {
            var sentFiles = 0
            var failedFiles = 0
            uris.forEachIndexed { index, uri ->
                if (cancelTransfer.get()) return@forEachIndexed
                val metadata = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) null else {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        Pair(if (nameIndex >= 0) cursor.getString(nameIndex) else "DroidHarbor-dosya-${index + 1}", if (sizeIndex >= 0) cursor.getLong(sizeIndex) else -1L)
                    }
                }
                if (metadata == null || metadata.second < 0) { failedFiles++; return@forEachIndexed }
                runOnUiThread { transferStatus = "${index + 1}/${uris.size} • ${metadata.first}" }
                val success = runCatching {
                    Socket().use { socket ->
                        val address = InetAddress.getByName(host)
                        require(LocalNetworkPolicy.allows(address))
                        socket.connect(InetSocketAddress(address, 47_833), 3_000)
                        val output = DataOutputStream(socket.getOutputStream().buffered())
                        val plain = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Dosya açılamadı")
                        val encrypted = PairCrypto.encrypt(EventSender.pairCode(this), plain)
                        val timestamp = System.currentTimeMillis()
                        val requestId = UUID.randomUUID().toString()
                        val headerPlain = JSONObject().put("name", metadata.first).put("size", encrypted.size).put("timestamp", timestamp).put("requestId", requestId)
                            .put("auth", PairAuth.sign(EventSender.pairCode(this), timestamp, "file", requestId)).toString().toByteArray()
                        val header = PairCrypto.encrypt(EventSender.pairCode(this), headerPlain)
                        output.writeInt(header.size); output.write(header)
                        var sent = 0
                        while (sent < encrypted.size) {
                            if (cancelTransfer.get()) error("İptal edildi")
                            val count = minOf(64 * 1024, encrypted.size - sent)
                            output.write(encrypted, sent, count); sent += count
                            val overall = (index + sent.toFloat() / encrypted.size.coerceAtLeast(1)) / uris.size
                            runOnUiThread { transferProgress = overall }
                        }
                        output.flush()
                    }
                    true
                }.getOrDefault(false)
                if (success) sentFiles++ else if (!cancelTransfer.get()) failedFiles++
            }
            runOnUiThread {
                statusText = if (cancelTransfer.get()) "Çoklu dosya aktarımı iptal edildi"
                    else if (failedFiles == 0) "$sentFiles dosya Mac'e gönderildi"
                    else "$sentFiles dosya gönderildi, $failedFiles dosya başarısız"
                transferProgress = null; transferStatus = ""
            }
        }
    }

    private fun baseEvent(type: String) = JSONObject()
        .put("version", 1).put("type", type)
        .put("deviceName", "Android telefon")
        .put("timestamp", System.currentTimeMillis())
}

fun ComponentActivity.configureSystemBars() {
    val background = Color.rgb(17, 25, 37)
    window.statusBarColor = background
    window.navigationBarColor = background
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = false
        isAppearanceLightNavigationBars = false
    }
}

@Composable
fun DroidHarborTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = ComposeColor(0xFF7447FF),
        secondary = ComposeColor(0xFF2FD3C5),
        tertiary = ComposeColor(0xFFFFAE45),
        background = ComposeColor(0xFF111925),
        surface = ComposeColor(0xFF1B2533),
        surfaceVariant = ComposeColor(0xFF263246),
        onPrimary = ComposeColor.White,
        onBackground = ComposeColor(0xFFF5F7FF),
        onSurface = ComposeColor(0xFFF5F7FF),
        onSurfaceVariant = ComposeColor(0xFF99A8BC),
        error = ComposeColor(0xFFFF6E7D)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DroidHarborHome(
    status: String,
    connected: Boolean,
    host: String,
    notificationAccess: Boolean,
    appNotificationsAllowed: Boolean,
    selectedCount: Int,
    mirroring: Boolean,
    soundControlAccess: Boolean,
    transferProgress: Float?,
    transferStatus: String,
    pairingCode: String,
    onHostChange: (String) -> Unit,
    onPairingCodeChange: (String) -> Unit,
    onSavePairing: () -> Unit,
    onClearPairing: () -> Unit,
    onConnect: () -> Unit,
    onNotificationAccess: () -> Unit,
    onAppNotifications: () -> Unit,
    onSelectApps: () -> Unit,
    onToggleMirroring: () -> Unit,
    onSendClipboard: () -> Unit,
    onReceiveClipboard: () -> Unit,
    onSendFile: () -> Unit,
    onCancelTransfer: () -> Unit,
    onSoundPermission: () -> Unit,
    onTest: () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(Modifier.height(22.dp))
            Text("DroidHarbor", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("Android ve Mac, birlikte.", color = MaterialTheme.colorScheme.onSurfaceVariant)

            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (connected) ComposeColor(0xFF173E2B) else MaterialTheme.colorScheme.surface
                )
            ) {
                Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).background(
                            if (connected) ComposeColor(0xFF43D17A) else MaterialTheme.colorScheme.surfaceVariant,
                            CircleShape
                        ), contentAlignment = Alignment.Center
                    ) { Text(if (connected) "✓" else "–", fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                    Column(Modifier.padding(start = 16.dp).weight(1f)) {
                        Text(if (connected) "Telefon bağlı" else "Mac bağlantısı bekleniyor", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    }
                }
            }

            SectionTitle("Bağlantı")
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Aynı Wi-Fi veya telefon erişim noktası", fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = host,
                        onValueChange = onHostChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Mac IP adresi") },
                        placeholder = { Text("Mac uygulamasında görünen IP adresi") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp)
                    )
                    Button(onClick = onConnect, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Text(if (connected) "Bağlantıyı yenile" else "Mac'e bağlan")
                    }
                }
            }

            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Güvenli eşleştirme", fontWeight = FontWeight.SemiBold)
                    Text("Mac uygulamasında görünen 12 karakterlik anahtarı gir.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    OutlinedTextField(value = pairingCode, onValueChange = onPairingCodeChange, modifier = Modifier.fillMaxWidth(), label = { Text("Eşleştirme anahtarı") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    Button(onClick = onSavePairing, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) { Text("Anahtarı kaydet") }
                    TextButton(onClick = onClearPairing, modifier = Modifier.align(Alignment.End)) { Text("Bu Mac'in eşleşmesini kaldır") }
                }
            }

            SectionTitle("Ekran yansıtma")
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (mirroring) "Android ekranı Mac'e aktarılıyor" else "Telefon ekranını Mac'te görüntüle",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (mirroring) "720p yerel ağ akışı etkin" else "Android ekran paylaşma izni isteyecek.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onToggleMirroring,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = if (mirroring) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors()
                    ) { Text(if (mirroring) "Yansıtmayı durdur" else "Ekranı yansıt") }
                }
            }

            SectionTitle("Bildirimler")
            SettingCard(
                title = "Telefon bildirimlerine erişim",
                subtitle = if (notificationAccess) "İzin verildi" else "Telefon bildirimlerini aktarmak için gerekli",
                complete = notificationAccess,
                onClick = onNotificationAccess
            )
            SettingCard(
                title = "DroidHarbor durum bildirimleri",
                subtitle = if (appNotificationsAllowed) "İzin verildi" else "Bağlantı ve yansıtma durumunu göstermek için gerekli",
                complete = appNotificationsAllowed,
                onClick = onAppNotifications
            )
            SettingCard(
                title = "Aktarılacak uygulamalar",
                subtitle = if (selectedCount == 0) "Henüz uygulama seçilmedi" else "$selectedCount uygulama seçili",
                complete = selectedCount > 0,
                onClick = onSelectApps
            )

            SectionTitle("Ortak pano")
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Metin ve bağlantıları iki cihaz arasında aktar", fontWeight = FontWeight.SemiBold)
                    Button(onClick = onSendClipboard, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Text("Telefon panosunu Mac'e gönder")
                    }
                    Button(onClick = onReceiveClipboard, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Text("Mac panosunu telefona al")
                    }
                }
            }

            SectionTitle("Dosya aktarımı")
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Fotoğraf veya dosyayı Mac'e gönder", fontWeight = FontWeight.SemiBold)
                    Text("Mac'te İndirilenler/DroidHarbor klasörüne kaydedilir.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Button(onClick = onSendFile, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                        Text("Dosya seç ve Mac'e gönder")
                    }
                    if (transferProgress != null) {
                        Text("$transferStatus • %${(transferProgress * 100).toInt()}", fontSize = 13.sp)
                        androidx.compose.material3.LinearProgressIndicator(progress = { transferProgress }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = onCancelTransfer, modifier = Modifier.align(Alignment.End)) { Text("Aktarımı iptal et") }
                    }
                }
            }

            SectionTitle("Telefon ses kontrolü")
            SettingCard(
                title = "Ses modu erişimi",
                subtitle = "Mac'ten sessiz, titreşim ve sesli moda geçmek için gerekli",
                complete = soundControlAccess,
                onClick = onSoundPermission
            )

            TextButton(onClick = onTest, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Test bildirimi gönder")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DroidHarborHomeV2(
    status: String, connected: Boolean, host: String, notificationAccess: Boolean,
    appNotificationsAllowed: Boolean, selectedCount: Int, mirroring: Boolean,
    soundControlAccess: Boolean, transferProgress: Float?, transferStatus: String,
    pairingCode: String, privacyEnabled: Boolean, trustedSsid: String, currentSsid: String,
    onHostChange: (String) -> Unit, onPairingCodeChange: (String) -> Unit,
    onSavePairing: () -> Unit, onClearPairing: () -> Unit, onTogglePrivacy: () -> Unit,
    onClearTrustedNetwork: () -> Unit, onConnect: () -> Unit,
    onNotificationAccess: () -> Unit, onAppNotifications: () -> Unit, onSelectApps: () -> Unit,
    onToggleMirroring: () -> Unit, onSendClipboard: () -> Unit, onReceiveClipboard: () -> Unit,
    onSendFile: () -> Unit, onCancelTransfer: () -> Unit, onSoundPermission: () -> Unit,
    onTest: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Ana Sayfa" to "⌂", "Aktarım" to "⇄", "Bildirimler" to "●", "Ayarlar" to "⚙")
    androidx.compose.material3.Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
                tabs.forEachIndexed { index, item ->
                    TextButton(onClick = { tab = index }, modifier = Modifier.weight(1f).padding(horizontal = 3.dp).background(if (tab == index) ComposeColor(0xFF2A2250) else ComposeColor.Transparent, RoundedCornerShape(16.dp))) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(item.second, fontSize = 19.sp, color = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(item.first, fontSize = 10.sp, color = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                }
            }
        }
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            Text(when (tab) { 0 -> "DroidHarbor"; 1 -> "Aktarım"; 2 -> "Bildirimler"; else -> "Ayarlar" }, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(when (tab) { 0 -> "Android ve Mac, birlikte."; 1 -> "Cihazlar arasında güvenli aktarım"; 2 -> "Nelerin Mac'e ulaşacağını sen seç"; else -> "Bağlantı, güvenlik ve izinler" }, color = MaterialTheme.colorScheme.onSurfaceVariant)

            when (tab) {
                0 -> {
                    Card(shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = ComposeColor(0xFF182231))) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(ComposeColor(0xFF7447FF), ComposeColor(0xFF2FD3C5), ComposeColor(0xFFFFAE45), ComposeColor(0xFFF5F7FF)).forEachIndexed { index, color ->
                                    Box(Modifier.weight(1f).fillMaxSize().background(color, if (index % 2 == 0) RoundedCornerShape(topStart = 22.dp, bottomEnd = 22.dp) else RoundedCornerShape(topEnd = 22.dp, bottomStart = 22.dp)))
                                }
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(74.dp).background(if (connected) ComposeColor(0xFF2FD3C5) else ComposeColor(0xFF303C4D), CircleShape), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(58.dp).background(ComposeColor(0xFF182231), CircleShape), contentAlignment = Alignment.Center) { Text(if (connected) "✓" else "…", fontSize = 25.sp, fontWeight = FontWeight.Bold) }
                                }
                                Column(Modifier.padding(start = 16.dp).weight(1f)) {
                                    Text(if (connected) "Bağlantı hazır" else "Mac aranıyor", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                                    Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                DashboardStat("Güvenlik", if (pairingCode.length == 12) "Aktif" else "Eksik", ComposeColor(0xFF7447FF))
                                DashboardStat("Bildirim", "$selectedCount app", ComposeColor(0xFFFFAE45))
                                DashboardStat("Ekran", if (mirroring) "Açık" else "Kapalı", ComposeColor(0xFF2FD3C5))
                            }
                        }
                    }
                    SectionTitle("Hızlı işlemler")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onToggleMirroring, modifier = Modifier.weight(1f).height(62.dp), shape = RoundedCornerShape(20.dp)) { Text(if (mirroring) "Durdur" else "Ekranı yansıt") }
                        Button(onClick = onSendFile, modifier = Modifier.weight(1f).height(62.dp), shape = RoundedCornerShape(20.dp), colors = ButtonDefaults.buttonColors(containerColor = ComposeColor(0xFF263246))) { Text("Dosya gönder") }
                    }
                    SettingCard("Güvenli bağlantı", if (pairingCode.length == 12) "AES-256-GCM etkin" else "Eşleştirme gerekiyor", pairingCode.length == 12) { tab = 3 }
                }
                1 -> {
                    SectionTitle("Ekran")
                    SettingCard("Ekran yansıtma", if (mirroring) "Mac'e aktarılıyor" else "Kapalı", mirroring, onToggleMirroring)
                    SectionTitle("Ortak pano")
                    Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onSendClipboard, modifier = Modifier.fillMaxWidth()) { Text("Telefon panosunu Mac'e gönder") }
                        Button(onClick = onReceiveClipboard, modifier = Modifier.fillMaxWidth()) { Text("Mac panosunu telefona al") }
                    } }
                    SectionTitle("Dosyalar")
                    Button(onClick = onSendFile, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(17.dp)) { Text("Dosya seç ve gönder") }
                    if (transferProgress != null) {
                        Text("$transferStatus • %${(transferProgress * 100).toInt()}")
                        androidx.compose.material3.LinearProgressIndicator(progress = { transferProgress }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = onCancelTransfer, modifier = Modifier.align(Alignment.End)) { Text("İptal et") }
                    }
                }
                2 -> {
                    SettingCard("Bildirim erişimi", if (notificationAccess) "İzin verildi" else "İzin gerekli", notificationAccess, onNotificationAccess)
                    SettingCard("DroidHarbor bildirimleri", if (appNotificationsAllowed) "Açık" else "Kapalı", appNotificationsAllowed, onAppNotifications)
                    SettingCard("Aktarılacak uygulamalar", if (selectedCount == 0) "Uygulama seçilmedi" else "$selectedCount uygulama seçili", selectedCount > 0, onSelectApps)
                    TextButton(onClick = onTest, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Test bildirimi gönder") }
                }
                else -> {
                    SectionTitle("Eşleştirme")
                    Text("En kolay yöntem: Mac'teki QR kodunu telefonun kamerasıyla tara. QR çalışmazsa aşağıdaki anahtarı elle girebilirsin.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    OutlinedTextField(pairingCode, onPairingCodeChange, Modifier.fillMaxWidth(), label = { Text("12 karakterlik Mac anahtarı") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    Button(onClick = onSavePairing, modifier = Modifier.fillMaxWidth()) { Text("Anahtarı kaydet") }
                    SectionTitle("Manuel bağlantı")
                    Text("DroidHarbor Mac'i normalde otomatik bulur. Yalnızca otomatik bağlantı çalışmazsa Mac uygulamasında gösterilen yerel IP adresini gir.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    OutlinedTextField(
                        host,
                        onHostChange,
                        Modifier.fillMaxWidth(),
                        label = { Text("Mac'in yerel IP adresi") },
                        placeholder = { Text("Mac uygulamasında görünen adres") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp)
                    )
                    Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) { Text("Bağlantıyı kontrol et") }
                    SettingCard("Ses modu erişimi", if (soundControlAccess) "İzin verildi" else "İzin gerekli", soundControlAccess, onSoundPermission)
                    SettingCard("Kilitliyken içeriği gizle", if (privacyEnabled) "Gizlilik modu açık" else "Bildirim içeriği gösterilir", privacyEnabled, onTogglePrivacy)
                    SectionTitle("Güvenilir Wi-Fi")
                    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (trustedSsid.isBlank()) "Ağ kısıtlaması kapalı" else "İzin verilen ağ: $trustedSsid", fontWeight = FontWeight.SemiBold)
                            Text(if (currentSsid.isBlank()) "Şu anki Wi-Fi adı okunamıyor" else "Şu anki ağ: $currentSsid", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            if (trustedSsid.isNotBlank()) {
                                val allowed = trustedSsid == currentSsid
                                Text(if (allowed) "Bildirim aktarımı aktif ✓" else "Bildirim aktarımı durduruldu — güvenilmeyen ağ", color = if (allowed) ComposeColor(0xFF23A75B) else MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
                                TextButton(onClick = onClearTrustedNetwork, modifier = Modifier.align(Alignment.End)) { Text("Ağ profilini kaldır") }
                            } else {
                                Text("Mac menüsünden ‘Bu ağda DroidHarbor’a izin ver’ seçebilirsin.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            }
                        }
                    }
                    TextButton(onClick = onClearPairing, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Bu Mac'in eşleşmesini kaldır", color = MaterialTheme.colorScheme.error) }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun DashboardStat(label: String, value: String, color: ComposeColor) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
        Text(value, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
}

@Composable
private fun SettingCard(title: String, subtitle: String, complete: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).background(
                    if (complete) ComposeColor(0xFF43D17A).copy(alpha = .18f) else MaterialTheme.colorScheme.surfaceVariant,
                    CircleShape
                ), contentAlignment = Alignment.Center
            ) { Text(if (complete) "✓" else "›", color = if (complete) ComposeColor(0xFF23A75B) else MaterialTheme.colorScheme.onSurface) }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
    }
}
