# Security Rules (highest priority — override everything else)

## 0. Non-negotiables
- **NEVER use SHA-256 (or any hash) to "store" passwords.** Hashes are one-way; the app must show passwords back. Data is protected with **AES-256-GCM** encryption.
- **NEVER implement custom crypto primitives.** Use Android Keystore, `javax.crypto` (AES/GCM/NoPadding), SQLCipher, Argon2kt. Compose them; don't invent them.
- **NEVER add the `INTERNET` permission.** Also add `<uses-permission android:name="android.permission.INTERNET" tools:node="remove"/>` so no dependency can merge it in. Same for `ACCESS_NETWORK_STATE`.
- **NEVER log** PINs, passwords, keys, DEK bytes, decrypted entries, or SQL with values. No `println`, no `Log.*` of secrets, including in debug builds.
- **NEVER store the PIN** in any form (plain, hashed, or encrypted). The PIN only exists transiently to derive a key.

## 1. Key hierarchy
```
DEK  = 32 random bytes (SecureRandom), generated once at PIN setup. Used as the SQLCipher passphrase.

PIN path:
  KEK_pin   = Argon2id(PIN, salt_pin[16 bytes]) → 32 bytes
              params: tune so derivation takes ~500–1000 ms on a mid-range device
              (start: memory 64 MiB, iterations 3, parallelism 1; record chosen params in DataStore)
  inner     = AES-GCM(KEK_pin, DEK)
  wrapped_pin = AES-GCM(K_device, inner)
              K_device = Keystore AES-256 key, alias "device_wrap", no user-auth required,
              StrongBox if available (setIsStrongBoxBacked, fall back on StrongBoxUnavailableException)
  → The outer Keystore layer means an attacker who copies the app data off the device
    cannot brute-force the 10^8 PIN space offline.

Biometric path (only if user opted in):
  K_bio      = Keystore AES-256 key, alias "bio_wrap",
               setUserAuthenticationRequired(true),
               API 30+: setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)
               API <30: setUserAuthenticationValidityDurationSeconds(-1)
               setInvalidatedByBiometricEnrollment(true)
  wrapped_bio = AES-GCM(K_bio, DEK), unwrapped ONLY through BiometricPrompt + CryptoObject(cipher)
```
- Store `salt_pin`, Argon2 params, `wrapped_pin`, `wrapped_bio`, and their IVs in DataStore (they are not secret on their own).
- GCM: fresh 12-byte random IV per encryption; 128-bit tag. Never reuse an IV with the same key.
- Wrong PIN detection = GCM tag verification failure (`AEADBadTagException`). No separate PIN hash.
- `KeyPermanentlyInvalidatedException` on K_bio → delete `bio_wrap` + `wrapped_bio`, set biometric disabled, require PIN, offer to re-enable.
- Changing biometric enrollment must NOT lose data (PIN path still works).

## 2. Unlock & lock lifecycle
- On successful unlock: DEK lives in memory only (a `ByteArray` held by `LockStateManager`), DB opened with it.
- Lock triggers: app goes to background (`ProcessLifecycleOwner` ON_STOP), "Lock now", screen off. On lock: close DB, `DEK.fill(0)`, null the reference, navigate to Lock screen, clear back stack. "Lock now" additionally closes the app (`finishAndRemoveTask`) — always AFTER the lock, so the app never closes unlocked.
- Lock screen is the start destination whenever state is locked; no screen may be reachable while locked (guard in NavGraph).
- Use `CharArray`/`ByteArray` for PIN and key material; zero them after use. Do not route the PIN through `String` or `TextField` (custom PinPad holds a `CharArray`).

## 3. Brute-force protection
- Failed PIN attempts counter persisted in DataStore.
- Attempts 1–4: no delay. From 5th failure: lockout 30 s, doubling each further failure, capped at 1 h. Show countdown on Lock screen, disable keypad during lockout.
- Reset counter on successful unlock.
- No auto-wipe in v1 (data-loss risk for a single-device offline vault). Do not add it without asking.

## 4. Platform hardening
- `window.setFlags(FLAG_SECURE)` on the activity: blocks screenshots, screen recording, and recents thumbnail.
- `android:allowBackup="false"`, `android:fullBackupContent="false"`, and `dataExtractionRules` excluding everything (cloud backup AND device transfer).
- Clipboard: copying a password sets `ClipDescription.EXTRA_IS_SENSITIVE` (API 33+) and auto-clears after 30 s if clip is still ours.
- Release build: `isMinifyEnabled = true`, R8 on, `isDebuggable = false`.
- Password fields in edit form: `KeyboardType.Password`, `autoCorrect = false`, `imeAction` sensible, and `ImeOptions` with no personalized learning (`IME_FLAG_NO_PERSONALIZED_LEARNING` via platformImeOptions where available).
- No WebView. No exported components except the launcher activity.

## 5. Things you must tell the user instead of silently deciding
- Forgetting the PIN = all data is unrecoverable (by design). The setup screen must state this plainly.
- Losing/resetting the phone = all data gone, unless the user made an export file (§6) and still knows its passphrase. There is no automatic backup. Surface this as a known limitation, don't hide it.
- If any requested change weakens this file's rules, STOP and ask before implementing.

## 6. Export file
Details and file format: `v2-features.md` §3–§5. The rules here are binding.
- **The export key is a dedicated export passphrase, never the PIN and never biometrics.**
  - Biometrics cannot protect a portable file: `bio_wrap` is a non-exportable Keystore key, so nothing encrypted with it can be opened on another device. Biometrics may only **authorize** an export.
  - The PIN is too weak for a file that leaves the device: in the app it is protected by the `device_wrap` layer and the lockout (§3); a file has neither, and 10^8 PINs can be brute-forced offline.
  - The passphrase: minimum 12 characters, or the generated one (5 × 4 Crockford Base32 characters, 100 bits, `SecureRandom`).
- Export key = `Argon2id(passphrase, salt[16 bytes])` → 32 bytes, params heavier than unlock (128 MiB / 4 iterations; fallback 64 MiB / 6), the params actually used are written in the file header. Payload = AES-256-GCM with a fresh 12-byte IV; AAD = the canonical header bytes, so any header change makes decryption fail.
- **Re-authenticate before every export** (biometric if enabled, else PIN), even though the vault is unlocked — prevents a grab-the-unlocked-phone export.
- The file is written only to the location the user picks (Storage Access Framework). No temp or cache files, no storage permissions.
- System backup stays disabled (§4): the export file, made on purpose by the user, is the only way data leaves the device.
- Import treats the file as hostile input: size cap, strict parsing, KDF params checked against bounds before deriving.
- Never log the passphrase, file contents or decrypted payload. Zero plaintext, key bytes and passphrase arrays after use (the passphrase passing through a `TextField` `String` is an accepted limitation).
