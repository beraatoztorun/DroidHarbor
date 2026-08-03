import SwiftUI
import Network
import UserNotifications
import Darwin
import ServiceManagement
import CryptoKit
import CoreImage.CIFilterBuiltins
import Security

private enum SecurePairingStore {
    private static let service = "com.droidharbor.macos.pairing"
    private static let account = "primary"
    private static let legacyKey = "DroidHarborPairingCode"

    static func loadOrCreate() -> String {
        if let saved = load(), saved.count == 12 { return saved }
        if let legacy = UserDefaults.standard.string(forKey: legacyKey), legacy.count == 12 {
            save(legacy)
            UserDefaults.standard.removeObject(forKey: legacyKey)
            return legacy
        }
        let code = (0..<12).map { _ in "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".randomElement()! }.map(String.init).joined()
        save(code)
        return code
    }

    static func save(_ value: String) {
        let base: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                   kSecAttrService as String: service,
                                   kSecAttrAccount as String: account]
        let attributes: [String: Any] = [kSecValueData as String: Data(value.utf8),
                                         kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        if SecItemUpdate(base as CFDictionary, attributes as CFDictionary) == errSecItemNotFound {
            var item = base
            attributes.forEach { item[$0.key] = $0.value }
            SecItemAdd(item as CFDictionary, nil)
        }
        UserDefaults.standard.removeObject(forKey: legacyKey)
    }

    private static func load() -> String? {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                    kSecAttrService as String: service,
                                    kSecAttrAccount as String: account,
                                    kSecReturnData as String: true,
                                    kSecMatchLimit as String: kSecMatchLimitOne]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }
}

private enum InstallIdentity {
    static var serviceName: String {
        let key = "DroidHarborAnonymousServiceID"
        if let saved = UserDefaults.standard.string(forKey: key), saved.count == 4 { return "DroidHarbor-\(saved)" }
        let value = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").prefix(4)).uppercased()
        UserDefaults.standard.set(value, forKey: key)
        return "DroidHarbor-\(value)"
    }
}

@main
struct DroidHarborApp: App {
    @StateObject private var receiver = LocalReceiver()

    var body: some Scene {
        MenuBarExtra("DroidHarbor", systemImage: receiver.phoneConnected ? "iphone.radiowaves.left.and.right" : "iphone.slash") {
            MenuContent(receiver: receiver)
        }
        Window("DroidHarbor", id: "main") {
            VStack(spacing: 18) {
                Image(systemName: receiver.phoneConnected ? "iphone.radiowaves.left.and.right" : "iphone.slash")
                    .font(.system(size: 54))
                    .foregroundStyle(receiver.phoneConnected ? .green : .secondary)
                Text("DroidHarbor").font(.largeTitle.bold())
                Text(receiver.status).multilineTextAlignment(.center)
                VStack(spacing: 4) {
                    Text("Eşleştirme anahtarı").font(.caption).foregroundStyle(.secondary)
                    Text(receiver.pairingCode).font(.system(.title3, design: .monospaced).bold()).textSelection(.enabled)
                    PairingQRCode(code: receiver.pairingCode).frame(width: 132, height: 132).padding(.top, 8)
                    Text("Android kamera ile okut").font(.caption).foregroundStyle(.secondary)
                }
                .padding(18).background(.thinMaterial, in: RoundedRectangle(cornerRadius: 20))
                HStack {
                    Button("Yeni anahtar üret") { receiver.regeneratePairingCode() }
                    Button("Eşleşmeyi kaldır") { receiver.removePairing() }
                }
                if receiver.batteryLevel >= 0 {
                    Label("%\(receiver.batteryLevel)\(receiver.isCharging ? " • Şarj oluyor" : "")", systemImage: receiver.isCharging ? "battery.100.bolt" : "battery.75")
                }
                VStack(spacing: 5) {
                    Text(receiver.trustedSsid.isEmpty ? "Güvenilir ağ kısıtlaması kapalı" : "İzin verilen ağ: \(receiver.trustedSsid)").fontWeight(.semibold)
                    if !receiver.currentSsid.isEmpty { Text("Telefonun ağı: \(receiver.currentSsid)").foregroundStyle(.secondary) }
                    if !receiver.trustedSsid.isEmpty {
                        Label(receiver.networkAllowed ? "Bildirim aktarımı aktif" : "Aktarım durdu — güvenilmeyen ağ", systemImage: receiver.networkAllowed ? "checkmark.shield.fill" : "exclamationmark.shield.fill")
                            .foregroundStyle(receiver.networkAllowed ? .green : .orange)
                    }
                }.padding(12).background(.thinMaterial, in: RoundedRectangle(cornerRadius: 14))
                HStack {
                    Button("Sessiz") { receiver.setRingerMode("silent") }
                    Button("Titreşim") { receiver.setRingerMode("vibrate") }
                    Button("Sesli") { receiver.setRingerMode("normal") }
                }
                Text("Android telefon ve Mac aynı Wi-Fi ağında olmalı.").foregroundStyle(.secondary)
                Toggle("Mac açıldığında DroidHarbor’ı başlat", isOn: Binding(
                    get: { receiver.launchAtLoginEnabled },
                    set: { receiver.setLaunchAtLogin($0) }
                ))
                Button("Telefona dosya gönder") { receiver.chooseAndSendFile() }
                    .buttonStyle(.borderedProminent)
                if let progress = receiver.fileProgress {
                    ProgressView(value: progress)
                    HStack {
                        Text("%\(Int(progress * 100)) • \(receiver.fileTransferDetail)").font(.caption)
                        Spacer()
                        Button("İptal") { receiver.cancelFileTransfer() }
                    }
                }
            }
            .padding(32).frame(minWidth: 520, minHeight: 680)
            .background(Color(nsColor: .windowBackgroundColor))
            .onAppear { receiver.start() }
        }
        Window("Android Telefon Ekranı", id: "mirror") {
            MirrorView(receiver: receiver)
        }
        Window("Bildirim Geçmişi", id: "history") {
            NotificationHistoryView(receiver: receiver)
        }
        Window("DroidHarbor Tanılama", id: "diagnostics") {
            DiagnosticsView(receiver: receiver)
        }
    }
}

struct PairingQRCode: View {
    let code: String
    var body: some View {
        if let image = makeImage() { Image(nsImage: image).interpolation(.none).resizable().scaledToFit() }
        else { Image(systemName: "qrcode").resizable().scaledToFit() }
    }
    private func makeImage() -> NSImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data("droidharbor://pair?code=\(code)".utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 8, y: 8)) else { return nil }
        let rep = NSCIImageRep(ciImage: output)
        let image = NSImage(size: rep.size); image.addRepresentation(rep); return image
    }
}

struct MenuContent: View {
    @ObservedObject var receiver: LocalReceiver
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        Text(receiver.status)
        Text("Eşleştirme: \(receiver.pairingCode)")
        Divider()
        Button("Kontrol panelini aç") { openWindow(id: "main") }
        Button(receiver.isMirroring ? "Ekran yansıtmayı göster" : "Ekran penceresini aç") {
            openWindow(id: "mirror")
        }
        Button("Telefona dosya gönder") { receiver.chooseAndSendFile() }
        Button("Bildirim geçmişi") { openWindow(id: "history") }
        Button("Tanılama") { openWindow(id: "diagnostics") }
        Menu("Telefon ses modu") {
            Button("Sessiz") { receiver.setRingerMode("silent") }
            Button("Titreşim") { receiver.setRingerMode("vibrate") }
            Button("Sesli") { receiver.setRingerMode("normal") }
        }
        Menu("Bildirim aktarımı") {
            Button("30 dakika duraklat") { receiver.sendPhoneCommand(type: "notification_pause", extras: ["duration": 1_800_000]) }
            Button("1 saat duraklat") { receiver.sendPhoneCommand(type: "notification_pause", extras: ["duration": 3_600_000]) }
            Button("Süresiz duraklat") { receiver.sendPhoneCommand(type: "notification_pause", extras: ["duration": -1]) }
            Button("Devam ettir") { receiver.sendPhoneCommand(type: "notification_resume") }
        }
        Button("Bu ağda DroidHarbor’a izin ver") { receiver.sendPhoneCommand(type: "trust_network") }
        if !receiver.trustedSsid.isEmpty {
            Button("Güvenilir ağ profilini kaldır") { receiver.sendPhoneCommand(type: "clear_trusted_network") }
        }
        Button("Bildirim izni iste") { receiver.requestNotifications() }
        Button(receiver.launchAtLoginEnabled ? "✓ Mac açıldığında otomatik başlat" : "Mac açıldığında otomatik başlat") {
            receiver.setLaunchAtLogin(!receiver.launchAtLoginEnabled)
        }
        Button("Çıkış") { NSApplication.shared.terminate(nil) }
    }
}

struct PhoneNotification: Identifiable {
    let id = UUID()
    let appName: String
    let title: String
    let body: String
    let icon: NSImage?
    let date = Date()
}

struct NotificationHistoryView: View {
    @ObservedObject var receiver: LocalReceiver
    var body: some View {
        VStack(spacing: 0) {
        List(receiver.notificationHistory) { item in
            HStack(alignment: .top, spacing: 12) {
                if let icon = item.icon { Image(nsImage: icon).resizable().frame(width: 42, height: 42).clipShape(RoundedRectangle(cornerRadius: 10)) }
                VStack(alignment: .leading, spacing: 4) {
                    Text(item.appName).font(.caption).foregroundStyle(.secondary)
                    Text(item.title).fontWeight(.semibold)
                    Text(item.body).foregroundStyle(.secondary)
                }
            }.padding(.vertical, 5)
        }
        .overlay { if receiver.notificationHistory.isEmpty { ContentUnavailableView("Bildirim yok", systemImage: "bell.slash") } }
        HStack { Spacer(); Button("Geçmişi temizle") { receiver.clearNotificationHistory() }.padding() }
        }
        .frame(minWidth: 480, minHeight: 520)
    }
}

struct DiagnosticsView: View {
    @ObservedObject var receiver: LocalReceiver
    var body: some View {
        Form {
            LabeledContent("Servis", value: receiver.isListening ? "Çalışıyor" : "Kapalı")
            LabeledContent("Telefon", value: receiver.phoneConnected ? "Bağlı" : "Bağlı değil")
            LabeledContent("Şifreleme", value: "AES-256-GCM + HMAC-SHA256")
            LabeledContent("Eşleştirme", value: receiver.pairingCode)
            LabeledContent("Pil", value: receiver.batteryLevel >= 0 ? "%\(receiver.batteryLevel)" : "Bilinmiyor")
            LabeledContent("Bildirim sayısı", value: "\(receiver.notificationHistory.count)")
            LabeledContent("İzin verilen ağ", value: receiver.trustedSsid.isEmpty ? "Kısıtlama yok" : receiver.trustedSsid)
            LabeledContent("Telefonun ağı", value: receiver.currentSsid.isEmpty ? "Bilinmiyor" : receiver.currentSsid)
            LabeledContent("Ağ durumu", value: receiver.networkAllowed ? "İzinli" : "Engelli")
            LabeledContent("Portlar", value: "47831–47835")
            Text(receiver.status).foregroundStyle(.secondary)
        }.padding(24).frame(minWidth: 460, minHeight: 320)
    }
}

struct PhoneBannerView: View {
    let item: PhoneNotification
    var body: some View {
        HStack(spacing: 12) {
            if let icon = item.icon { Image(nsImage: icon).resizable().frame(width: 48, height: 48).clipShape(RoundedRectangle(cornerRadius: 11)) }
            VStack(alignment: .leading, spacing: 3) {
                Text(item.appName).font(.caption).foregroundStyle(.white.opacity(0.72))
                Text(item.title).fontWeight(.semibold).foregroundStyle(.white).lineLimit(1)
                Text(item.body).font(.subheadline).foregroundStyle(.white.opacity(0.88)).lineLimit(2)
            }
            Spacer()
        }
        .padding(16)
        .frame(width: 390, height: 105, alignment: .leading)
        .background(Color(red: 0.10, green: 0.11, blue: 0.13).opacity(0.98), in: RoundedRectangle(cornerRadius: 18))
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(.white.opacity(0.14), lineWidth: 1))
    }
}

final class PhoneBannerController {
    private var panel: NSPanel?
    func show(_ item: PhoneNotification) {
        panel?.close()
        let panel = NSPanel(contentRect: NSRect(x: 0, y: 0, width: 390, height: 105), styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
        panel.isFloatingPanel = true; panel.level = .floating; panel.backgroundColor = .clear; panel.isOpaque = false; panel.hasShadow = true
        panel.contentViewController = NSHostingController(rootView: PhoneBannerView(item: item))
        if let screen = NSScreen.main?.visibleFrame { panel.setFrameOrigin(NSPoint(x: screen.maxX - 410, y: screen.maxY - 125)) }
        panel.orderFrontRegardless(); self.panel = panel
        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { [weak self, weak panel] in panel?.close(); if self?.panel === panel { self?.panel = nil } }
    }
}

struct MirrorView: View {
    @ObservedObject var receiver: LocalReceiver

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let frame = receiver.latestFrame {
                Image(nsImage: frame)
                    .resizable()
                    .interpolation(.medium)
                    .scaledToFit()
            } else {
                VStack(spacing: 14) {
                    Image(systemName: "iphone.gen3")
                        .font(.system(size: 52))
                    Text("Android telefonda Ekranı yansıt'a dokun")
                        .font(.headline)
                    Text("İki cihaz aynı yerel ağda olmalı.")
                        .foregroundStyle(.secondary)
                }
                .foregroundStyle(.white)
            }
        }
        .frame(minWidth: 390, minHeight: 690)
    }
}

final class LocalReceiver: NSObject, ObservableObject, UNUserNotificationCenterDelegate {
    @Published var pairingCode: String = SecurePairingStore.loadOrCreate()
    private let port: NWEndpoint.Port = 47_831
    private let screenPort: NWEndpoint.Port = 47_832
    private let filePort: NWEndpoint.Port = 47_833
    private let phoneFilePort: NWEndpoint.Port = 47_834
    private let commandPort: NWEndpoint.Port = 47_835
    @Published var status = "Yerel servis baslatiliyor…"
    @Published var isListening = false
    @Published var phoneConnected = false
    @Published var receivedCount = 0
    @Published var latestFrame: NSImage?
    @Published var isMirroring = false
    @Published var batteryLevel = -1
    @Published var isCharging = false
    @Published var ringerMode = "normal"
    @Published var trustedSsid = ""
    @Published var currentSsid = ""
    @Published var networkAllowed = true
    @Published var notificationHistory: [PhoneNotification] = []
    @Published var fileProgress: Double?
    @Published var fileTransferDetail = ""
    @Published var launchAtLoginEnabled = false
    private var listener: NWListener?
    private var screenListener: NWListener?
    private var fileListener: NWListener?
    private var phoneHost: NWEndpoint.Host?
    private let bannerController = PhoneBannerController()
    private var activeFileConnection: NWConnection?
    private var fileTransferCancelled = false
    private var pendingFileURLs: [URL] = []
    private var queuedFileTotal = 0
    private var queuedFileCompleted = 0
    private var queuedFileFailed = 0
    private var lastPhoneSeen: Date?
    private var monitorTimer: Timer?
    private var disconnectPendingSince: Date?
    private var disconnectNotificationSent = false
    private var recentNotificationFingerprints: [String: Date] = [:]
    private let authFailureLock = NSLock()
    private var authFailures: [String: [Date]] = [:]
    private let replayLock = NSLock()
    private var acceptedRequestIDs: [String: Date] = [:]

    override init() {
        super.init()
        UNUserNotificationCenter.current().delegate = self
        requestNotifications()
        enableLaunchAtLogin()
        start()
        startConnectionMonitor()
    }

    private func startConnectionMonitor() {
        monitorTimer = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in
            guard let self, let seen = self.lastPhoneSeen else { return }
            let now = Date()
            let silence = now.timeIntervalSince(seen)
            if self.phoneConnected && silence > 60 {
                self.phoneConnected = false
                self.phoneHost = nil
                self.status = "Telefon bağlantısı kesildi"
                self.disconnectPendingSince = now
                self.disconnectNotificationSent = false
            }
            // Short Wi-Fi/Doze interruptions usually recover by themselves. Notify
            // only when the phone has genuinely stayed unreachable for three minutes.
            if !self.phoneConnected, let pending = self.disconnectPendingSince,
               !self.disconnectNotificationSent, now.timeIntervalSince(pending) > 180,
               self.lastPhoneSeen == seen {
                self.disconnectNotificationSent = true
                self.notify(title: "DroidHarbor bağlantısı kesildi", body: "Eşleştirilmiş telefon artık erişilemiyor.")
            }
        }
    }

    func sendPhoneCommand(type: String, extras: [String: Any] = [:]) {
        guard phoneConnected, let seen = lastPhoneSeen, Date().timeIntervalSince(seen) < 90 else {
            phoneConnected = false
            phoneHost = nil
            status = "Telefon bağlı değil — komut gönderilmedi"
            return
        }
        guard let phoneHost else { status = "Önce telefonun bağlanmasını bekle"; return }
        let timestamp = Int64(Date().timeIntervalSince1970 * 1000)
        let requestID = UUID().uuidString
        var object = extras
        object["type"] = type; object["timestamp"] = timestamp; object["requestId"] = requestID
        object["auth"] = authSignature(timestamp: timestamp, type: type, requestID: requestID)
        guard let plain = try? JSONSerialization.data(withJSONObject: object), let payload = encrypt(plain)?.base64EncodedData() else { return }
        let connection = NWConnection(host: phoneHost, port: commandPort, using: .tcp)
        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready:
                connection.send(content: payload + Data([0x0A]), completion: .contentProcessed { error in
                    guard error == nil else {
                        DispatchQueue.main.async { self?.status = "Komut gönderilemedi" }; connection.cancel(); return
                    }
                    self?.receiveCommandResponse(connection, buffer: Data())
                })
            case .failed:
                DispatchQueue.main.async { self?.status = "Telefona ulaşılamadı" }; connection.cancel()
            default: break
            }
        }
        connection.start(queue: DispatchQueue(label: "com.droidharbor.generic-command"))
    }

    private func receiveCommandResponse(_ connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] data, _, complete, error in
            var accumulated = buffer
            if let data { accumulated.append(data) }
            if let newline = accumulated.firstIndex(of: 0x0A) {
                let line = accumulated[..<newline]
                if let sealed = Data(base64Encoded: Data(line)), let plain = self?.decrypt(sealed),
                   let response = try? JSONSerialization.jsonObject(with: plain) as? [String: Any] {
                    DispatchQueue.main.async {
                        self?.trustedSsid = response["trustedSsid"] as? String ?? self?.trustedSsid ?? ""
                        self?.currentSsid = response["currentSsid"] as? String ?? self?.currentSsid ?? ""
                        self?.networkAllowed = response["networkAllowed"] as? Bool ?? true
                        self?.status = response["message"] as? String ?? ((response["ok"] as? Bool) == true ? "Komut uygulandı ✓" : "Komut uygulanamadı")
                    }
                    connection.cancel(); return
                }
            }
            if complete || error != nil {
                DispatchQueue.main.async { self?.status = "Telefon komutu doğrulamadı" }; connection.cancel(); return
            }
            self?.receiveCommandResponse(connection, buffer: accumulated)
        }
    }

    private func enableLaunchAtLogin() {
        if #available(macOS 13.0, *) {
            if SMAppService.mainApp.status == .notRegistered { try? SMAppService.mainApp.register() }
            launchAtLoginEnabled = SMAppService.mainApp.status == .enabled
        }
    }

    func setLaunchAtLogin(_ enabled: Bool) {
        guard #available(macOS 13.0, *) else {
            status = "Bu macOS sürümü otomatik başlatmayı desteklemiyor"
            return
        }
        do {
            if enabled {
                if SMAppService.mainApp.status != .enabled { try SMAppService.mainApp.register() }
            } else if SMAppService.mainApp.status != .notRegistered {
                try SMAppService.mainApp.unregister()
            }
            launchAtLoginEnabled = SMAppService.mainApp.status == .enabled
            status = launchAtLoginEnabled ? "Mac açılışında otomatik başlatma açık ✓" : "Otomatik başlatma kapalı"
            if enabled && SMAppService.mainApp.status == .requiresApproval {
                status = "Otomatik başlatma için Sistem Ayarları > Giriş Öğeleri bölümünde DroidHarbor’a izin ver"
            }
        } catch {
            launchAtLoginEnabled = false
            status = "Otomatik başlatma ayarlanamadı — uygulamayı Uygulamalar klasöründen aç"
        }
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound, .list])
    }

    func requestNotifications() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    func regeneratePairingCode() {
        let code = (0..<12).map { _ in "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".randomElement()! }.map(String.init).joined()
        SecurePairingStore.save(code)
        pairingCode = code
        phoneConnected = false
        status = "Yeni anahtar üretildi — telefonda yeniden eşleştir"
    }

    func removePairing() {
        regeneratePairingCode()
        phoneHost = nil
        latestFrame = nil
        isMirroring = false
        status = "Telefon eşleşmesi kaldırıldı"
    }

    func clearNotificationHistory() {
        notificationHistory.removeAll()
        status = "Bildirim geçmişi temizlendi"
    }

    func start() {
        startEventListener()
        startScreenListener()
        startFileListener()
    }

    private func startEventListener() {
        guard listener == nil else { return }
        do {
            let listener = try NWListener(using: .tcp, on: port)
            listener.service = NWListener.Service(name: InstallIdentity.serviceName, type: "_droidharbor._tcp")
            listener.stateUpdateHandler = { [weak self] state in
                DispatchQueue.main.async {
                    switch state {
                    case .ready:
                        self?.isListening = true
                        let address = Self.localIPv4Address() ?? "Mac IP bulunamadi"
                        self?.status = "Hazır — eşleştirilmiş telefon bekleniyor\nYerel adres: \(address):47831"
                    case .failed(let error): self?.status = "Servis hatasi: \(error.localizedDescription)"
                    default: break
                    }
                }
            }
            listener.newConnectionHandler = { [weak self] in self?.receive(from: $0) }
            listener.start(queue: DispatchQueue(label: "com.droidharbor.listener"))
            self.listener = listener
        } catch { status = "Servis baslatilamadi: \(error.localizedDescription)" }
    }

    private func startScreenListener() {
        guard screenListener == nil else { return }
        do {
            let screenListener = try NWListener(using: .tcp, on: screenPort)
            screenListener.newConnectionHandler = { [weak self] connection in
                self?.receiveScreen(from: connection)
            }
            screenListener.stateUpdateHandler = { [weak self] state in
                if case .failed(let error) = state {
                    DispatchQueue.main.async { self?.status = "Ekran servisi hatası: \(error.localizedDescription)" }
                }
            }
            screenListener.start(queue: DispatchQueue(label: "com.droidharbor.screen.listener"))
            self.screenListener = screenListener
        } catch {
            status = "Ekran servisi başlatılamadı: \(error.localizedDescription)"
        }
    }

    private func startFileListener() {
        guard fileListener == nil else { return }
        do {
            let listener = try NWListener(using: .tcp, on: filePort)
            listener.newConnectionHandler = { [weak self] connection in
                guard self?.isLocalConnection(connection) == true else { connection.cancel(); return }
                guard self?.isRateLimited(connection) != true else { connection.cancel(); return }
                connection.start(queue: DispatchQueue(label: "com.droidharbor.file.receive"))
                self?.receiveFileHeader(from: connection)
            }
            listener.start(queue: DispatchQueue(label: "com.droidharbor.file.listener"))
            fileListener = listener
        } catch {
            status = "Dosya servisi başlatılamadı: \(error.localizedDescription)"
        }
    }

    private func receiveFileHeader(from connection: NWConnection) {
        receiveExactly(4, from: connection, buffer: Data()) { [weak self] sizeData in
            guard let self, let sizeData else { connection.cancel(); return }
            let headerSize = sizeData.reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
            guard headerSize > 0, headerSize <= 65_536 else { connection.cancel(); return }
            self.receiveExactly(Int(headerSize), from: connection, buffer: Data()) { [weak self] headerData in
                guard let self else { connection.cancel(); return }
                guard let headerData, let headerPlain = self.decrypt(headerData),
                      let object = try? JSONSerialization.jsonObject(with: headerPlain) as? [String: Any],
                      self.isAuthorized(object, type: "file") else {
                    self.recordAuthFailure(connection)
                    connection.cancel(); return
                }
                self.clearAuthFailures(connection)
                if case let .hostPort(host, _) = connection.endpoint {
                    DispatchQueue.main.async { self.phoneHost = host }
                }
                guard let rawName = object["name"] as? String,
                      let sizeNumber = object["size"] as? NSNumber else { connection.cancel(); return }
                let size = sizeNumber.intValue
                guard size >= 0, size <= 500_000_000 else { connection.cancel(); return }
                let name = rawName.replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "\\", with: "_")
                self.receiveExactly(size, from: connection, buffer: Data()) { [weak self] contents in
                    guard let self, let sealed = contents, let contents = self.decrypt(sealed) else { connection.cancel(); return }
                    DispatchQueue.main.async {
                        let alert = NSAlert()
                        alert.messageText = "Eşleştirilmiş telefon dosya göndermek istiyor"
                        alert.informativeText = "\(name)\n\(ByteCountFormatter.string(fromByteCount: Int64(size), countStyle: .file))"
                        alert.addButton(withTitle: "Kaydet")
                        alert.addButton(withTitle: "Reddet")
                        guard alert.runModal() == .alertFirstButtonReturn else {
                            self.status = "Dosya reddedildi — \(name)"
                            connection.cancel()
                            return
                        }
                        do {
                            let downloads = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0]
                            let folder = downloads.appendingPathComponent("DroidHarbor", isDirectory: true)
                            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
                            var destination = folder.appendingPathComponent(name)
                            if FileManager.default.fileExists(atPath: destination.path) {
                                destination = folder.appendingPathComponent("\(UUID().uuidString.prefix(6))-\(name)")
                            }
                            try contents.write(to: destination, options: .atomic)
                            self.status = "Dosya alındı ✓ — \(destination.lastPathComponent)"
                            self.notify(title: "DroidHarbor dosya alındı", body: destination.lastPathComponent)
                        } catch {
                            self.status = "Dosya kaydedilemedi: \(error.localizedDescription)"
                        }
                        connection.cancel()
                    }
                }
            }
        }
    }

    func chooseAndSendFile() {
        guard let phoneHost else { status = "Önce telefonun bağlanmasını bekle"; return }
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = true
        guard panel.runModal() == .OK, !panel.urls.isEmpty else { return }
        pendingFileURLs = panel.urls
        queuedFileTotal = panel.urls.count
        queuedFileCompleted = 0
        queuedFileFailed = 0
        fileTransferCancelled = false
        sendNextQueuedFile(to: phoneHost)
    }

    private func sendNextQueuedFile(to phoneHost: NWEndpoint.Host) {
        guard !fileTransferCancelled else {
            pendingFileURLs.removeAll(); finishFileBatch(); return
        }
        guard !pendingFileURLs.isEmpty else { finishFileBatch(); return }
        let url = pendingFileURLs.removeFirst()
        let number = queuedFileCompleted + queuedFileFailed + 1
        status = "\(number)/\(queuedFileTotal) • \(url.lastPathComponent) telefona gönderiliyor…"
        fileProgress = 0; fileTransferDetail = "Hazırlanıyor"; fileTransferCancelled = false
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            do {
                let plainContents = try Data(contentsOf: url)
                guard let contents = self?.encrypt(plainContents) else { throw NSError(domain: "DroidHarbor", code: 1) }
                let timestamp = Int64(Date().timeIntervalSince1970 * 1000)
                let requestID = UUID().uuidString
                let headerPlain = try JSONSerialization.data(withJSONObject: ["name": url.lastPathComponent, "size": contents.count, "timestamp": timestamp, "requestId": requestID, "auth": self?.authSignature(timestamp: timestamp, type: "file", requestID: requestID) ?? ""])
                guard let header = self?.encrypt(headerPlain) else { throw NSError(domain: "DroidHarbor", code: 2) }
                var bigEndianSize = UInt32(header.count).bigEndian
                var packet = Data(bytes: &bigEndianSize, count: 4)
                packet.append(header)
                let connection = NWConnection(host: phoneHost, port: self?.phoneFilePort ?? 47_834, using: .tcp)
                self?.activeFileConnection = connection
                connection.stateUpdateHandler = { state in
                    switch state {
                    case .ready:
                        connection.send(content: packet, completion: .contentProcessed { error in
                            if error == nil { self?.sendFileChunks(contents, offset: 0, connection: connection, url: url, startedAt: Date()) }
                            else { self?.finishFileTransfer(success: false, name: url.lastPathComponent) }
                        })
                    case .failed:
                        self?.finishFileTransfer(success: false, name: url.lastPathComponent)
                        connection.cancel()
                    default: break
                    }
                }
                connection.start(queue: DispatchQueue(label: "com.droidharbor.file.send"))
            } catch {
                self?.finishFileTransfer(success: false, name: url.lastPathComponent)
            }
        }
    }

    private func sendFileChunks(_ data: Data, offset: Int, connection: NWConnection, url: URL, startedAt: Date) {
        if fileTransferCancelled { finishFileTransfer(success: false, name: url.lastPathComponent); return }
        if offset >= data.count { finishFileTransfer(success: true, name: url.lastPathComponent); return }
        let end = min(offset + 64 * 1024, data.count)
        connection.send(content: data.subdata(in: offset..<end), completion: .contentProcessed { [weak self] error in
            guard let self else { return }
            if error != nil { self.finishFileTransfer(success: false, name: url.lastPathComponent); return }
            let elapsed = max(Date().timeIntervalSince(startedAt), 0.1)
            let speed = Double(end) / elapsed
            let remaining = speed > 0 ? Double(data.count - end) / speed : 0
            DispatchQueue.main.async {
                self.fileProgress = Double(end) / Double(max(data.count, 1))
                self.fileTransferDetail = "\(ByteCountFormatter.string(fromByteCount: Int64(speed), countStyle: .file))/sn • \(Int(remaining)) sn kaldı"
            }
            self.sendFileChunks(data, offset: end, connection: connection, url: url, startedAt: startedAt)
        })
    }

    private func finishFileTransfer(success: Bool, name: String) {
        activeFileConnection?.cancel(); activeFileConnection = nil
        DispatchQueue.main.async {
            if success { self.queuedFileCompleted += 1 } else if !self.fileTransferCancelled { self.queuedFileFailed += 1 }
            self.fileProgress = nil; self.fileTransferDetail = ""
            if let host = self.phoneHost, !self.pendingFileURLs.isEmpty, !self.fileTransferCancelled {
                self.sendNextQueuedFile(to: host)
            } else {
                self.finishFileBatch()
            }
        }
    }

    private func finishFileBatch() {
        pendingFileURLs.removeAll()
        fileProgress = nil; fileTransferDetail = ""
        if fileTransferCancelled { status = "Çoklu dosya aktarımı iptal edildi" }
        else if queuedFileFailed == 0 { status = "\(queuedFileCompleted) dosya telefona gönderildi ✓" }
        else { status = "\(queuedFileCompleted) dosya gönderildi, \(queuedFileFailed) dosya başarısız" }
    }

    func cancelFileTransfer() {
        fileTransferCancelled = true
        activeFileConnection?.cancel()
        pendingFileURLs.removeAll()
        fileProgress = nil
        status = "Dosya aktarımı iptal edildi"
    }

    func setRingerMode(_ mode: String) {
        guard ["silent", "vibrate", "normal"].contains(mode) else { return }
        sendPhoneCommand(type: "ringer_mode", extras: ["mode": mode])
    }

    private func receiveScreen(from connection: NWConnection) {
        guard isLocalConnection(connection) else { connection.cancel(); return }
        guard !isRateLimited(connection) else { connection.cancel(); return }
        connection.stateUpdateHandler = { [weak self, weak connection] state in
            switch state {
            case .ready:
                if let connection { self?.receiveScreenAuthentication(from: connection) }
            case .failed, .cancelled:
                self?.finishMirroring()
            default: break
            }
        }
        connection.start(queue: DispatchQueue(label: "com.droidharbor.screen.connection"))
    }

    private func receiveScreenAuthentication(from connection: NWConnection) {
        receiveExactly(4, from: connection, buffer: Data()) { [weak self] sizeData in
            guard let self, let sizeData else { connection.cancel(); return }
            let size = sizeData.reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
            guard size > 0, size <= 4_096 else { connection.cancel(); return }
            self.receiveExactly(Int(size), from: connection, buffer: Data()) { [weak self] codeData in
                guard let self, let codeData,
                      let object = try? JSONSerialization.jsonObject(with: codeData) as? [String: Any],
                      self.isAuthorized(object, type: "screen") else {
                    self?.recordAuthFailure(connection)
                    connection.cancel(); return
                }
                self.clearAuthFailures(connection)
                if case let .hostPort(host, _) = connection.endpoint {
                    DispatchQueue.main.async { self.phoneHost = host }
                }
                DispatchQueue.main.async {
                    self.isMirroring = true
                    self.phoneConnected = true
                    self.status = "Ekran yansıtılıyor ✓ — Android telefon"
                }
                self.receiveFrameHeader(from: connection)
            }
        }
    }

    private func receiveFrameHeader(from connection: NWConnection) {
        receiveExactly(4, from: connection, buffer: Data()) { [weak self] header in
            guard let self, let header else {
                self?.finishMirroring()
                connection.cancel()
                return
            }
            let length = header.reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
            if length == 0 {
                finishMirroring()
                connection.cancel()
                return
            }
            guard length <= 5_000_000 else {
                finishMirroring()
                connection.cancel()
                return
            }
            self.receiveExactly(Int(length), from: connection, buffer: Data()) { [weak self] data in
                guard let self, let data, let decrypted = self.decrypt(data), let image = NSImage(data: decrypted) else {
                    self?.finishMirroring()
                    connection.cancel()
                    return
                }
                DispatchQueue.main.async {
                    self.latestFrame = image
                    self.isMirroring = true
                }
                self.receiveFrameHeader(from: connection)
            }
        }
    }

    private func finishMirroring() {
        DispatchQueue.main.async {
            self.isMirroring = false
            self.latestFrame = nil
            self.status = "Ekran bağlantısı kesildi — Android telefon"
        }
    }

    private func receiveExactly(
        _ count: Int,
        from connection: NWConnection,
        buffer: Data,
        completion: @escaping (Data?) -> Void
    ) {
        let remaining = count - buffer.count
        guard remaining > 0 else { completion(buffer); return }
        connection.receive(minimumIncompleteLength: 1, maximumLength: remaining) { [weak self] data, _, complete, error in
            var collected = buffer
            if let data { collected.append(data) }
            if collected.count == count { completion(collected); return }
            if complete || error != nil { completion(nil); return }
            self?.receiveExactly(count, from: connection, buffer: collected, completion: completion)
        }
    }

    private static func localIPv4Address() -> String? {
        var interfaces: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&interfaces) == 0, let first = interfaces else { return nil }
        defer { freeifaddrs(interfaces) }
        for pointer in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let interface = pointer.pointee
            guard interface.ifa_addr.pointee.sa_family == UInt8(AF_INET) else { continue }
            let name = String(cString: interface.ifa_name)
            guard name != "lo0" else { continue }
            var address = interface.ifa_addr.pointee
            var buffer = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(&address, socklen_t(address.sa_len), &buffer, socklen_t(buffer.count), nil, 0, NI_NUMERICHOST) == 0 {
                return String(cString: buffer)
            }
        }
        return nil
    }

    private func receive(from connection: NWConnection) {
        guard isLocalConnection(connection) else { connection.cancel(); return }
        guard !isRateLimited(connection) else { connection.cancel(); return }
        connection.start(queue: DispatchQueue(label: "com.droidharbor.connection"))
        receiveLine(from: connection, buffer: Data())
    }

    private func receiveLine(from connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { [weak self] data, _, complete, error in
            var accumulated = buffer
            if let data { accumulated.append(data) }
            if let newline = accumulated.firstIndex(of: 0x0A) {
                let payload = accumulated.prefix(upTo: newline)
                self?.process(Data(payload), connection: connection)
                return
            }
            if complete || error != nil {
                if !accumulated.isEmpty { self?.process(accumulated, connection: connection) }
                else { connection.cancel() }
                return
            }
            self?.receiveLine(from: connection, buffer: accumulated)
        }
    }

    private func process(_ data: Data, connection: NWConnection) {
            guard let sealed = Data(base64Encoded: data), let plain = decrypt(sealed),
                  let object = try? JSONSerialization.jsonObject(with: plain) as? [String: Any] else {
                recordAuthFailure(connection)
                connection.send(content: Data("{\"ok\":false}\n".utf8), completion: .contentProcessed { _ in connection.cancel() })
                return
            }
            guard isAuthorized(object, type: object["type"] as? String ?? "") else {
                recordAuthFailure(connection)
                connection.send(content: Data("{\"ok\":false,\"error\":\"unauthorized\"}\n".utf8), completion: .contentProcessed { _ in connection.cancel() })
                return
            }
            clearAuthFailures(connection)
            if case let .hostPort(host, _) = connection.endpoint {
                DispatchQueue.main.async { self.phoneHost = host }
            }
            let device = object["deviceName"] as? String ?? "Android telefon"
            let type = object["type"] as? String ?? "unknown"
            let title = object["title"] as? String ?? "DroidHarbor"
            let body = object["body"] as? String ?? "Yeni olay"
            var response: [String: Any] = ["ok": true]
            if type == "clipboard_push" {
                let text = object["text"] as? String ?? ""
                DispatchQueue.main.sync {
                    NSPasteboard.general.clearContents()
                    NSPasteboard.general.setString(text, forType: .string)
                    self.status = "Telefon panosu Mac'e kopyalandı ✓"
                }
            } else if type == "clipboard_pull" {
                let text = DispatchQueue.main.sync {
                    NSPasteboard.general.string(forType: .string) ?? ""
                }
                response["text"] = text
            }
            DispatchQueue.main.async {
                self.lastPhoneSeen = Date()
                self.phoneConnected = true
                self.disconnectPendingSince = nil
                self.disconnectNotificationSent = false
                if type == "heartbeat" {
                    self.batteryLevel = object["battery"] as? Int ?? self.batteryLevel
                    self.isCharging = object["charging"] as? Bool ?? false
                    self.ringerMode = object["ringerMode"] as? String ?? self.ringerMode
                    self.trustedSsid = object["trustedSsid"] as? String ?? ""
                    self.currentSsid = object["currentSsid"] as? String ?? ""
                    self.networkAllowed = object["networkAllowed"] as? Bool ?? true
                    self.status = "Bagli ✓ — \(device)"
                } else if type == "presence" {
                    self.status = "Bağlı ✓ — \(device)"
                } else if type == "notification" {
                    let appName = object["appName"] as? String ?? "Android uygulaması"
                    let packageName = object["packageName"] as? String ?? appName
                    let fingerprint = object["eventId"] as? String ?? "\(packageName)|\(object["timestamp"] ?? "")|\(title)|\(body)"
                    let now = Date()
                    if let previous = self.recentNotificationFingerprints[fingerprint], now.timeIntervalSince(previous) < 60 {
                        return
                    }
                    self.recentNotificationFingerprints[fingerprint] = now
                    self.recentNotificationFingerprints = self.recentNotificationFingerprints.filter { now.timeIntervalSince($0.value) < 60 }
                    let item = PhoneNotification(appName: appName, title: title, body: body, icon: nil)
                    self.notificationHistory.insert(item, at: 0)
                    if self.notificationHistory.count > 100 { self.notificationHistory.removeLast() }
                    self.receivedCount += 1
                    self.status = "Bildirim alındı ✓ — \(appName)"
                    let cleanTitle = title.hasPrefix("\(appName) • ") ? String(title.dropFirst(appName.count + 3)) : title
                    self.notify(title: appName, subtitle: cleanTitle, body: body)
                } else if type != "clipboard_push" && type != "clipboard_pull" {
                    self.receivedCount += 1
                    self.status = "Mesaj alindi ✓ — \(device) (\(self.receivedCount))"
                }
            }
            if type != "heartbeat" && type != "presence" && type != "clipboard_push" && type != "clipboard_pull" && type != "notification" { notify(title: title, body: body) }
            let responseData = (try? JSONSerialization.data(withJSONObject: response)).flatMap(encrypt)?.base64EncodedData() ?? Data()
            connection.send(content: responseData + Data([0x0A]), completion: .contentProcessed { _ in connection.cancel() })
    }

    private func notify(title: String, subtitle: String = "", body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.subtitle = subtitle
        content.body = body
        content.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil))
    }


    private func authSignature(timestamp: Int64, type: String, requestID: String) -> String {
        let key = SymmetricKey(data: Data(pairingCode.utf8))
        let signature = HMAC<SHA256>.authenticationCode(for: Data("\(timestamp):\(type):\(requestID)".utf8), using: key)
        return signature.map { String(format: "%02x", $0) }.joined()
    }

    private func isLocalConnection(_ connection: NWConnection) -> Bool {
        guard case let .hostPort(host, _) = connection.endpoint else { return false }
        switch host {
        case .ipv4(let address):
            let bytes = [UInt8](address.rawValue)
            guard bytes.count == 4 else { return false }
            return bytes[0] == 127 || bytes[0] == 10 ||
                (bytes[0] == 169 && bytes[1] == 254) ||
                (bytes[0] == 172 && (16...31).contains(bytes[1])) ||
                (bytes[0] == 192 && bytes[1] == 168)
        case .ipv6(let address):
            let bytes = [UInt8](address.rawValue)
            guard bytes.count == 16 else { return false }
            let loopback = bytes.dropLast().allSatisfy { $0 == 0 } && bytes.last == 1
            let linkLocal = bytes[0] == 0xfe && (bytes[1] & 0xc0) == 0x80
            let uniqueLocal = (bytes[0] & 0xfe) == 0xfc
            return loopback || linkLocal || uniqueLocal
        default:
            return false
        }
    }

    private func remoteAddress(_ connection: NWConnection) -> String {
        if case let .hostPort(host, _) = connection.endpoint { return "\(host)" }
        return "unknown"
    }

    private func isRateLimited(_ connection: NWConnection) -> Bool {
        let address = remoteAddress(connection)
        let cutoff = Date().addingTimeInterval(-60)
        authFailureLock.lock(); defer { authFailureLock.unlock() }
        let recent = (authFailures[address] ?? []).filter { $0 > cutoff }
        authFailures[address] = recent
        return recent.count >= 5
    }

    private func recordAuthFailure(_ connection: NWConnection) {
        let address = remoteAddress(connection)
        let cutoff = Date().addingTimeInterval(-60)
        authFailureLock.lock(); defer { authFailureLock.unlock() }
        var recent = (authFailures[address] ?? []).filter { $0 > cutoff }
        recent.append(Date())
        authFailures[address] = recent
    }

    private func clearAuthFailures(_ connection: NWConnection) {
        let address = remoteAddress(connection)
        authFailureLock.lock(); defer { authFailureLock.unlock() }
        authFailures.removeValue(forKey: address)
    }

    private func isAuthorized(_ object: [String: Any], type: String) -> Bool {
        guard let number = object["timestamp"] as? NSNumber,
              let requestID = object["requestId"] as? String, (16...64).contains(requestID.count),
              let signature = object["auth"] as? String, signature.count == 64 else { return false }
        let timestamp = number.int64Value
        guard abs(Int64(Date().timeIntervalSince1970 * 1000) - timestamp) <= 60_000 else { return false }
        var supplied = [UInt8]()
        supplied.reserveCapacity(32)
        var index = signature.startIndex
        for _ in 0..<32 {
            let next = signature.index(index, offsetBy: 2)
            guard let byte = UInt8(signature[index..<next], radix: 16) else { return false }
            supplied.append(byte); index = next
        }
        let key = SymmetricKey(data: Data(pairingCode.utf8))
        let message = Data("\(timestamp):\(type):\(requestID)".utf8)
        guard HMAC<SHA256>.isValidAuthenticationCode(supplied, authenticating: message, using: key) else { return false }

        let cutoff = Date().addingTimeInterval(-120)
        replayLock.lock(); defer { replayLock.unlock() }
        acceptedRequestIDs = acceptedRequestIDs.filter { $0.value > cutoff }
        guard acceptedRequestIDs[requestID] == nil else { return false }
        if acceptedRequestIDs.count >= 2_048, let oldest = acceptedRequestIDs.min(by: { $0.value < $1.value })?.key {
            acceptedRequestIDs.removeValue(forKey: oldest)
        }
        acceptedRequestIDs[requestID] = Date()
        return true
    }

    private func encrypt(_ plain: Data) -> Data? {
        let key = SymmetricKey(data: SHA256.hash(data: Data(pairingCode.utf8)))
        return try? AES.GCM.seal(plain, using: key).combined
    }

    private func decrypt(_ sealed: Data) -> Data? {
        let key = SymmetricKey(data: SHA256.hash(data: Data(pairingCode.utf8)))
        guard let box = try? AES.GCM.SealedBox(combined: sealed) else { return nil }
        return try? AES.GCM.open(box, using: key)
    }
}
