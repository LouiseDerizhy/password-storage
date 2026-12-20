# Password Storage

A fully offline password vault for Android. One user, one device, no network, no cloud, no sync.

Credentials are stored per **service** (Google, Instagram, …), encrypted at rest, and unlocked by an 8-digit PIN or biometrics.

## Features

- **Per-service entries** with username / ID, email, phone, password and/or PIN.
- **Unlock** with an 8-digit PIN, or biometrics if you opt in. The vault locks again whenever the app goes to the background.
- **Search** by service (case- and accent-insensitive) and **sort** A → Z, Z → A or by custom drag-and-drop order.
- **Export / import** as an encrypted file protected by its own passphrase, with Merge or Replace all.
- **Change PIN** without re-encrypting the database.
- **Appearance:** monochrome design, theme System / Light / Dark, language System / English / Bahasa Indonesia.
- Screenshots, screen recording and the recents thumbnail are blocked. Copied passwords are cleared from the clipboard after 30 seconds.

## Security

- The app has **no `INTERNET` permission**, and no analytics, ads or crash reporting. Cloud backup and device transfer are disabled.
- The whole database is encrypted with **SQLCipher**. Its key (a random 256-bit DEK) is never stored in plain form:
  - PIN path: `Argon2id(PIN)` → AES-256-GCM, wrapped again by an Android Keystore key.
  - Biometric path: an AES-256-GCM Keystore key that needs a biometric prompt.
- Wrong PINs trigger an increasing lockout (from the 5th failure, 30 s, doubling, capped at 1 h).
- Export files use a dedicated passphrase (min. 12 characters, or a generated 100-bit one) with Argon2id and AES-256-GCM. The PIN and biometrics never protect a file.

**Limitations, by design:**

- If you forget the PIN, the data **cannot be recovered**.
- If you lose or reset the phone, the data is gone unless you made an export file and still know its passphrase. There is no automatic backup.

Full rules: [docs/rules/security.md](docs/rules/security.md).

## Tech stack

Kotlin, Jetpack Compose (Material 3), Navigation Compose, MVVM with `StateFlow`, manual DI (no Hilt), Room + SQLCipher, Android Keystore, `androidx.biometric`, Argon2 (`argon2kt`), DataStore, `kotlinx.serialization`, `reorderable`.

`minSdk 26`, `targetSdk 37`.

## Build

Requires JDK 17+ and the Android SDK.

```bash
./gradlew assembleDebug                 # debug APK
./gradlew testDebugUnitTest             # JVM unit tests
./gradlew connectedDebugAndroidTest     # instrumented tests (needs a device or emulator)
./gradlew lintDebug                     # lint
./gradlew assembleRelease               # release APK
```

Release signing reads `keystore.properties` at the repo root (git-ignored) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it, the release APK is built unsigned. Keep your keystore backed up: an update signed with another key cannot be installed over the app.

## Project docs

- [CLAUDE.md](CLAUDE.md): product scope, stack and package layout.
- [docs/rules/](docs/rules/): binding specs for security, architecture, data and validation, UI design, and the v2 to v4 features.

## License

[MIT](LICENSE) © 2026 Louise Derizhy
