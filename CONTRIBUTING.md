# Contributing to DroidHarbor

Thanks for helping improve DroidHarbor.

## Before opening a change

1. Search existing issues and avoid including private notification or pairing data.
2. Keep changes focused and describe how they were tested on both platforms when applicable.
3. Do not commit build directories, APK/ZIP artifacts, signing keys, local IP addresses, or credentials.
4. Preserve explicit user consent for notification access, screen capture, clipboard actions, file transfer, and phone controls.

## Development checks

Build Android:

```sh
cd android
./gradlew assembleDebug
```

Build macOS:

```sh
./macos/build.sh
codesign --verify --deep --strict macos/build/DroidHarbor.app
```

For protocol changes, update both clients together and document compatibility implications in the pull request.

## Pull requests

Explain the problem, the solution, and the tests performed. UI changes should include screenshots. Security-sensitive changes should avoid logging message content, shared secrets, or file contents.
