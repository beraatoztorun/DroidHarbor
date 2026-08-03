# Privacy

DroidHarbor is designed for direct communication between devices on the same local network. The project does not include a DroidHarbor cloud service, analytics SDK, advertising SDK, or telemetry endpoint.

## Data processed

Depending on the features enabled by the user, DroidHarbor may process:

- Notification app name, title, sender, and message text
- Clipboard text copied between paired devices
- Files explicitly selected for transfer
- Android screen frames while screen sharing is active
- Device name, local IP address, pairing identifiers, and connection status

This data is transmitted to the paired device to perform the requested feature. It is not intentionally uploaded to a third-party service by DroidHarbor.

DroidHarbor advertises a random installation label such as `DroidHarbor-7F2A` for local discovery. It does not publish the Mac's configured computer name. Local IP addresses remain visible to devices participating in the same network because they are required for direct device-to-device communication; DroidHarbor does not intentionally send them to a cloud service and rejects peers outside local/private address ranges.

## User control

- Notification forwarding is limited to applications selected on Android.
- Notification-listener access can be revoked in Android system settings.
- Screen sharing requires Android's system capture confirmation and runs as a visible foreground service.
- Clipboard and file transfers are initiated through the app's controls.
- Pairing information can be removed by resetting the secure connection in the app.
- Pairing secrets are stored using Android Keystore-backed encryption and macOS Keychain. Existing plaintext pairing values from older DroidHarbor versions are migrated and removed when the updated app first reads them.

The operating system, network equipment, or third-party apps may have their own data practices. Review their policies separately.
