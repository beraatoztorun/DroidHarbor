# DroidHarbor

DroidHarbor connects an Android phone and a Mac directly over the same local Wi-Fi network or phone hotspot. It mirrors selected Android notifications to macOS and provides local device-integration tools without requiring a cloud server.

> DroidHarbor is an independent open-source project. It is not affiliated with any device manufacturer, operating-system vendor, or third-party app vendor.

<p align="center">
  <img src="assets/droidharbor-logo.png" alt="DroidHarbor logo" width="280">
</p>

## Features

- Forward notifications only from Android apps selected by the user
- Show forwarded messages as native macOS notifications
- Mirror the Android screen over the local network using a JPEG frame stream
- Transfer one or multiple files in either direction
- Share the clipboard between Android and macOS with user permission
- Change the phone's ring mode from the Mac
- Discover the Mac automatically with Bonjour/mDNS, with manual IP fallback
- Pair devices using a shared secret protected by Android Keystore and macOS Keychain
- Detect disconnects, reconnect automatically, and avoid duplicate notifications
- Start the Mac app automatically at login

## Requirements

- Android 8.0 (API 26) or later
- macOS 15.0 or later on Apple silicon
- Android Studio with JDK 17
- Xcode command-line tools
- Both devices on the same Wi-Fi network or phone hotspot

## Build from source

### Android

Open the `android` directory in Android Studio and select **Build > Build APK(s)**, or run:

```sh
cd android
./gradlew assembleDebug
```

The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`.

### macOS

```sh
./macos/build.sh
open macos/build/DroidHarbor.app
```

The local build is ad-hoc signed. Public distribution outside the Mac App Store should use a Developer ID certificate and Apple notarization.

### Opening the downloaded Mac app for the first time

The community build is intentionally not connected to a personal Apple Developer ID. Because of this, macOS may block it the first time it is opened.

1. Download and extract `DroidHarbor-macOS-<version>.zip`.
2. Move `DroidHarbor.app` to the **Applications** folder.
3. Control-click or right-click `DroidHarbor.app`, select **Open**, then select **Open** again.
4. If **Open** is not offered, go to **System Settings > Privacy & Security**, find the DroidHarbor warning, and select **Open Anyway**.
5. Confirm the local-network and notification permissions requested by DroidHarbor.

This approval is normally required only once. Do not disable Gatekeeper globally and do not run commands that remove security protections for every application. Download release packages only from this project's official GitHub Releases page and compare their SHA-256 values with the checksum file attached to the same release.

#### Türkçe ilk açılış

Mac sürümü kişisel bir Apple Developer ID ile imzalanmadığı için macOS ilk açılışta uygulamayı engelleyebilir:

1. ZIP'i çıkar ve `DroidHarbor.app` dosyasını **Uygulamalar** klasörüne taşı.
2. Uygulamaya sağ tıklayıp **Aç**, ardından tekrar **Aç** seçeneğini kullan.
3. Bu seçenek görünmezse **Sistem Ayarları > Gizlilik ve Güvenlik** bölümünden DroidHarbor için **Yine de Aç** seçeneğine bas.

Gatekeeper'ı tamamen kapatma. Paketi yalnızca resmî DroidHarbor GitHub Releases sayfasından indir ve aynı sürümün checksum dosyasındaki SHA-256 değeriyle karşılaştır.

## First connection

1. Open DroidHarbor on the Mac and Android phone.
2. Keep both devices on the same local network.
3. Allow local-network access on macOS and nearby-device access on Android when requested.
4. Pair the devices from the **Secure connection** screen.
5. On Android, grant notification access and select only the apps whose notifications may be forwarded.

Some guest Wi-Fi networks and hotspot implementations block device-to-device discovery. In that case, enter the local IP address displayed by the Mac app. No domain name or internet server is required.

## Security and privacy

DroidHarbor processes notification text, files, clipboard content, and optional screen frames only to provide features the user enables. Data is sent directly across the local network. The transport uses AES-256-GCM encryption after pairing and HMAC-SHA256 authentication. Pairing secrets are protected by Android Keystore and macOS Keychain, and Bonjour uses a random installation label rather than the Mac's personal computer name. Connections from non-local IP ranges are rejected, repeated unauthenticated attempts are rate-limited, and authenticated request IDs are accepted only once to prevent replay. This project has not undergone an independent security audit.

Notification access is especially sensitive: Android may expose notification titles, message text, and sender names. Review [PRIVACY.md](PRIVACY.md) before enabling it. Security issues should be reported according to [SECURITY.md](SECURITY.md), not through a public issue.

## Android permissions

- `INTERNET` and `ACCESS_NETWORK_STATE`: local network communication and connection state
- `NEARBY_WIFI_DEVICES`: local device discovery on recent Android versions
- `POST_NOTIFICATIONS`: DroidHarbor service/status notifications
- Notification listener access: read notifications from apps selected by the user
- `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_MEDIA_PROJECTION`: screen sharing while visibly active
- `ACCESS_NOTIFICATION_POLICY`: change ring/silent/vibrate mode when explicitly requested
- `QUERY_ALL_PACKAGES`: display installed apps in the notification-selection screen

## Contributing

Bug reports and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before submitting changes.

## Automated builds and releases

GitHub Actions builds both platforms for every push and pull request. Pushing a version tag such as `v1.14.1` creates a GitHub Release containing a signed Android APK, an ad-hoc-signed macOS ZIP, a source ZIP, and `SHA256SUMS.txt`.

Android release signing uses repository secrets and never commits the keystore or its passwords. Before creating the first public version tag, follow [docs/RELEASING.md](docs/RELEASING.md). The macOS community build remains independent of a personal Apple Developer ID and therefore requires the one-time opening procedure documented above.

## License

DroidHarbor is available under the [MIT License](LICENSE).

---

## Türkçe kısa açıklama

DroidHarbor, Android telefon ile Mac'i aynı Wi-Fi ağı veya telefon erişim noktası üzerinden doğrudan bağlar. Bulut sunucu gerektirmez. Bildirim erişimi yalnızca kullanıcının seçtiği uygulamalar için kullanılmalı; ekran paylaşımı ve dosya/pano aktarımı kullanıcı tarafından başlatılır.
