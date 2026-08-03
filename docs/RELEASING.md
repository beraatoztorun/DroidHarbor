# Releasing DroidHarbor

This document is for repository maintainers. Never commit a keystore, password, Apple certificate, pairing key, or `.env` file.

## Current Android package type

The public workflow currently produces a debug-signed APK and does not require repository secrets or a maintainer keystore. Android still cryptographically signs every installable APK automatically; "debug" means the workflow uses a temporary development certificate rather than a private release certificate.

Because GitHub-hosted runners may generate different debug certificates, an APK produced by a later workflow run might not install over an older build. In that case users must uninstall the old build first. This also clears Android-side app data and pairing. A stable release key can be added later if seamless upgrades become important.

Never commit a keystore, password, Apple certificate, pairing key, or `.env` file.

## Publish a version

1. Update Android `versionCode` and `versionName` in `android/app/build.gradle.kts`.
2. Update `CFBundleShortVersionString` and `CFBundleVersion` in `macos/Info.plist`.
3. Ensure both platforms use the same public version.
4. Merge the tested change to `main`.
5. Create and push an annotated tag such as `v1.14.0`.
6. Confirm the **Release** workflow succeeds.
7. Confirm the GitHub Release contains the Android APK, macOS ZIP, source ZIP, and checksum file.
8. Run `shasum -a 256 -c SHA256SUMS.txt` in a directory containing all four downloaded files.

## Security advisories

Enable **Private vulnerability reporting** in the repository's **Settings > Security** page. Security reports must use the repository's private **Security > Report a vulnerability** form rather than public issues.
