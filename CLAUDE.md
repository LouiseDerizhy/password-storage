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

---

## Product scope (v1)

### Screens
1. **Setup PIN** (first launch only) — enter 8-digit PIN, confirm it, then offer "Enable biometric unlock?" (opt-in).
2. **Lock** — custom 8-digit PIN pad + biometric button (if enabled). Shown on every cold start and every return from background.
3. **Vault list (home)** — alphabetical list of Service names. Each row: monogram circle (first letter), Service name, one secondary line (first non-empty of username → email → phone). Extended FAB / FAB `+` to add. Overflow menu: "Lock now", "Biometric unlock" toggle.
4. **Entry detail** — shows only filled fields. Password masked by default with reveal toggle and copy button. Top bar actions: **Edit** (pencil) and **Delete** (trash).
5. **Add / Edit entry** — same form for both. Save disabled until valid.
6. **Delete confirmation** — dialog: title `Delete "<Service>"?`, body `This entry will be permanently removed. This can't be undone.`, buttons `Cancel` / `Delete`.

### Entry fields
| Field | Required | Notes |
|---|---|---|
| `service` | **Yes** | Display name, e.g. "Google". Label in UI: **Service**. |
| `username` | Conditional | At least one of username / email / phone must be filled. |
| `email` | Conditional | Validated format if filled. |
| `phone` | Conditional | Validated format if filled. |
| `password` | **Yes** | Never trimmed. Never logged. |
| `createdAt`, `updatedAt` | Auto | Epoch millis. |

### Explicitly OUT of scope for v1 (do not build unless asked)
Cloud sync, accounts, autofill service, password generator, import/export, categories/tags, notes field,
brand logos/favicons, analytics, crash reporting, ads, widgets, wear OS.

---

## Tech stack (decided — do not substitute without asking)
- Kotlin, Jetpack Compose, Material 3 (heavily customized to monochrome), Navigation Compose.
- Single `:app` module, MVVM + unidirectional data flow (`StateFlow<UiState>` per screen).
- Manual DI via an `AppContainer` (no Hilt — fewer dependencies = smaller attack surface).
- Room + **SQLCipher** (`net.zetetic:sqlcipher-android`) — the whole DB file is encrypted.
- Android Keystore (AES-256-GCM keys), `androidx.biometric` (`BiometricPrompt` with `CryptoObject`).
- Argon2id for PIN key derivation (`com.lambdapioneer.argon2kt:argon2kt`).
- DataStore (Preferences) for non-secret settings (biometric enabled flag, lockout counter, salts, wrapped keys).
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
com.nikola.passwordstorage
├── App.kt / AppContainer.kt
├── core/crypto/        KeyManager, PinKdf, DekVault, BiometricCipherProvider
├── core/security/      LockStateManager, LockoutPolicy, ClipboardGuard, SecureWindow
├── data/db/            VaultDatabase, EntryEntity, EntryDao, DbFactory (SQLCipher)
├── data/repo/          EntryRepository
├── domain/             Entry (model), EntryValidator, ValidationResult
└── ui/
    ├── theme/          Color.kt, Type.kt, Shape.kt, Theme.kt
    ├── components/     PinPad, PinDots, MonogramAvatar, FieldRow, ConfirmDialog
    ├── setup/  lock/  list/  detail/  edit/
    └── navigation/     NavGraph.kt
```
