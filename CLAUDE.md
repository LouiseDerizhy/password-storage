# Password Storage — Android App

A fully offline Android password vault. One user, one device, no network, no cloud, no sync.
The app stores credentials per **Service** (e.g. "Google", "Instagram", "Facebook"), encrypted at rest,
unlocked only by an 8-digit PIN or biometrics when the app opens.

Read and obey every imported rule file below. They are not suggestions.

@docs/rules/security.md
@docs/rules/architecture.md
@docs/rules/data-and-validation.md
@docs/rules/ui-design.md
@docs/rules/workflow.md
@docs/rules/v2-features.md
@docs/rules/v3-features.md
@docs/rules/v4-search.md

---

## Product scope (v1 + v2 + v3 + v4 + appearance)

### Screens
1. **Setup PIN** (first launch only) — enter 8-digit PIN, confirm it, then offer "Enable biometric unlock?" (opt-in). Weak PINs are rejected (v2-features.md §1).
2. **Lock** — custom 8-digit PIN pad + biometric button (if enabled). Shown on every cold start and every return from background.
3. **Vault list (home)** — list of Service names, sortable `A → Z` (default), `Z → A`, or `Custom order` (drag-and-drop) via a **sort** icon button in the top bar (v2-features.md §2). **Search by service** via a **search** icon button left of sort: in-memory, case- and accent-insensitive contains on the service name, keeps the current sort order; drag-and-drop is off while a query is active (v4-search.md). Each row: monogram circle (first letter), Service name, one secondary line (first non-empty of username → email → phone). Extended FAB / FAB `+` to add. Overflow menu: "Settings" (Lock now and the biometric toggle live in Settings).
4. **Entry detail** — shows only filled fields. Password masked by default with reveal toggle and copy button. Top bar actions: **Edit** (pencil) and **Delete** (trash).
5. **Add / Edit entry** — same form for both. Save disabled until valid.
6. **Delete confirmation** — dialog: title `Delete "<Service>"?`, body `This entry will be permanently removed. This can't be undone.`, buttons `Cancel` / `Delete`.
7. **Settings** (from the list's overflow menu) — sections in order:
   - **Appearance**: `Theme` (System / Light / Dark) · `Language` (System / English / Bahasa Indonesia), as segmented choices. System theme follows the device; System language uses the device language if it is English or Indonesian, else English.
   - **Security**: `Change PIN` · `Biometric unlock` (toggle) · `Export passwords` · `Import passwords` · `Lock now` (v2-features.md §0). **Lock now locks the vault, then closes the app** (`finishAndRemoveTask`); the next launch starts at the Lock screen.
   - **Privacy**: one paragraph — fully offline, no network requests, no usage data; passwords leave the device only in an export file the user creates.
   - **About**: app name, version (from the installed package), "Free software under the MIT license." (LICENSE at the repo root), © 2026 Louise Derizhy.
8. **Change PIN** — current PIN → new PIN → confirm new PIN, all on the PinPad (v2-features.md §1).
9. **Export / Import** — encrypted export file protected by a dedicated export passphrase; import with Merge or Replace all (v2-features.md §3–§4).

### Entry fields
| Field | Required | Notes |
|---|---|---|
| `service` | **Yes** | Display name, e.g. "Google". Label in UI: **Service**. |
| `username` | Conditional | At least one of username / email / phone must be filled. Label in UI: **Username / ID** (property, column and export key stay `username`). |
| `email` | Conditional | Validated format if filled. |
| `phone` | Conditional | Validated format if filled. |
| `password` | Conditional | At least one of password / PIN must be filled (both allowed). Max 512. Never trimmed. Never logged. |
| `pin` | Conditional | Digits only, 4–12. Never trimmed (leading zeros kept). Never logged. Masked as 6 fixed dots (v3-features.md §1). |
| `createdAt`, `updatedAt` | Auto | Epoch millis. |
| `sortOrder` | Auto | Position in `Custom order` sorting. New entries go last. Not shown in the UI. |

### Explicitly OUT of scope (do not build unless asked)
Cloud sync, accounts, autofill service, password generator, categories/tags, notes field,
brand logos/favicons, analytics, crash reporting, ads, widgets, wear OS.

---

## Tech stack (decided — do not substitute without asking)
- Kotlin, Jetpack Compose, Material 3 (heavily customized to monochrome), Navigation Compose.
- Single `:app` module, MVVM + unidirectional data flow (`StateFlow<UiState>` per screen).
- Manual DI via an `AppContainer` (no Hilt — fewer dependencies = smaller attack surface).
- Room + **SQLCipher** (`net.zetetic:sqlcipher-android`) — the whole DB file is encrypted.
- Android Keystore (AES-256-GCM keys), `androidx.biometric` (`BiometricPrompt` with `CryptoObject`).
- Argon2id for PIN key derivation (`com.lambdapioneer.argon2kt:argon2kt`).
- DataStore (Preferences) for non-secret settings (biometric enabled flag, lockout counter, salts, wrapped keys, sort mode, theme, language).
- Localization: English (`values/`) and Indonesian (`values-in/`; Android's legacy folder code). Per-app language without appcompat: platform `LocaleManager` on API 33+ (`res/xml/locales_config.xml`), `attachBaseContext` locale override on API 26–32. Every new user-facing string needs both languages (lint `MissingTranslation` fails the build otherwise).
- `kotlinx.serialization` (JSON) for the export file format; `sh.calvin.reorderable:reorderable` for drag-and-drop in Custom order (both approved in v2-features.md).
- Gradle version catalog (`gradle/libs.versions.toml`). Use latest **stable** versions at scaffold time.
- `minSdk 26`, `targetSdk`/`compileSdk` = latest stable.

## Commands
```bash
./gradlew assembleDebug                 # build
./gradlew testDebugUnitTest             # JVM unit tests
./gradlew connectedDebugAndroidTest     # instrumented tests (Keystore, DB) — needs device/emulator
./gradlew lintDebug                     # lint
./gradlew :app:processDebugMainManifest # then inspect merged manifest for INTERNET permission
```

## Package layout
```
com.derizhy.passwordstorage
├── App.kt / AppContainer.kt
├── core/crypto/        KeyManager, PinKdf, DekVault, BiometricCipherProvider
├── core/security/      LockStateManager, LockoutPolicy, ClipboardGuard, SecureWindow
├── data/db/            VaultDatabase, EntryEntity, EntryDao, DbFactory (SQLCipher)
├── data/repo/          EntryRepository
├── domain/             Entry (model), EntryValidator, ValidationResult, ThemeMode, AppLanguage
├── i18n/               AppLocales (per-app language)
└── ui/
    ├── theme/          Color.kt, Type.kt, Shape.kt, Theme.kt
    ├── components/     PinPad, PinDots, MonogramAvatar, FieldRow, ConfirmDialog
    ├── setup/  lock/  list/  detail/  edit/
    └── navigation/     NavGraph.kt
```
