# v2 Feature Spec — Change PIN, Sorting, Export, Import

This file is a binding spec, same priority as `security.md`. If anything here conflicts with an existing rule, STOP and ask.

---

## 0. Navigation changes
- Add a **Settings** screen (reached from the list's overflow menu). Items, in order:
  `Change PIN` · `Biometric unlock` (toggle, moved here) · `Export passwords` · `Import passwords` · `Lock now`.
  (Later: these items form the **Security** section, after a new **Appearance** section and before **Privacy** and **About**; see CLAUDE.md screen 7. Lock now also closes the app.)
- The list top bar gets a **sort** icon button (Material Symbols Outlined `sort`) that opens a menu: `A → Z`, `Z → A`, `Custom order` (checkmark on the active one).
- All new screens follow `ui-design.md` and are unreachable while locked.

---

## 1. Change PIN

### Flow
1. Enter **current** PIN (PinPad). Wrong PIN counts toward the existing lockout policy (same counter, same schedule).
2. Enter **new** PIN.
3. Confirm new PIN. Mismatch → shake, back to step 2.
4. Success → Snackbar "PIN changed", return to Settings.

### Rules
- Must be unlocked. Verify current PIN by actually unwrapping the DEK with it (GCM tag check) — never compare against stored state.
- New PIN must differ from current PIN.
- Reject weak PINs (apply here; also retrofit to Setup PIN): all digits identical (`11111111`), strictly ascending or descending sequences (`12345678`, `87654321`), and repeated 2- or 4-digit patterns (`12121212`, `12341234`). Error: "This PIN is too easy to guess".
- Crypto: **the DEK does not change** → DB is not re-encrypted, biometric wrap stays valid. Only re-wrap:
  `new salt_pin (fresh 16 bytes)` → `KEK_pin' = Argon2id(newPIN, salt')` → `inner' = GCM(KEK_pin', DEK)` → `wrapped_pin' = GCM(K_device, inner')`.
- Persist `salt'`, params, `wrapped_pin'`, IVs in **one** DataStore `edit {}` transaction (atomic). If anything throws before commit, old PIN must still work.
- Zero all PIN `CharArray`s and intermediate keys in `finally`.

### Tests
- Change PIN → old PIN fails, new PIN unlocks, DEK bytes identical before/after.
- Biometric unlock still works after PIN change.
- Simulated failure mid-change (throw before commit) → old PIN still unlocks.
- Weak-PIN validator: unit tests for every pattern + a few valid PINs.

---

## 2. Sorting (A→Z, Z→A, Custom drag-and-drop)

### Data
- Room schema **v1 → v2**: add `sortOrder INTEGER NOT NULL DEFAULT 0` to `entries`.
- Write `MIGRATION_1_2` explicitly: add column, then set `sortOrder` = alphabetical rank (`service COLLATE NOCASE ASC, updatedAt DESC`, 0-based) so Custom order starts identical to A→Z. Never destructive migration.
- Migration test with `MigrationTestHelper` (configure it with the SQLCipher open-helper factory).
- New entries: `sortOrder = (MAX(sortOrder) + 1)` → appear at the bottom in Custom mode.
- Deleting leaves gaps; that's fine (order is relative).

### Sort mode
- `enum class SortMode { ALPHA_ASC, ALPHA_DESC, CUSTOM }`, persisted in DataStore, default `ALPHA_ASC`.
- Queries: ASC = `service COLLATE NOCASE ASC, updatedAt DESC`; DESC = `service COLLATE NOCASE DESC, updatedAt DESC`; CUSTOM = `sortOrder ASC, id ASC`.
- Repository exposes `observeEntries(mode: SortMode): Flow<List<Entry>>`; ViewModel `flatMapLatest` on mode.

### Drag-and-drop (Custom mode only)
- Only in CUSTOM mode: each row shows a drag handle icon (`drag_indicator`) at the end, replacing the chevron. In A→Z / Z→A no handle, no dragging.
- Dragging in A→Z/Z→A is impossible; if the user wants to reorder, they switch to Custom. (Optional hint: first time Custom is selected, Snackbar "Long-press the handle to reorder".)
- Use `sh.calvin.reorderable:reorderable` (Compose LazyColumn reorder library) — approved dependency. If it can't be used, implement manually and explain why.
- During drag: reorder only the in-memory list (no DB writes per frame). Dragged row: `surfaceHigh` background + 1dp `outline` border, slight scale 1.02, haptic `GESTURE_START` / `GESTURE_END`.
- **On drop:** persist new order in a single DB transaction (`@Transaction` DAO method updating `sortOrder` = index for all rows in the list). Debounce not needed since it's once per drop.
- Tapping a row still opens detail; drag starts only from the handle (long-press or press-drag on handle).
- Accessibility: each row has custom accessibility actions "Move up" / "Move down" (only in Custom mode) that do the same reorder + persist.

### Tests
- Migration 1→2 preserves all data and assigns alphabetical sortOrder.
- Repository: each mode returns correct order; reorder persists and survives reopen; new entry lands last in Custom.
- ViewModel: mode switch, reorder event → repository call once per drop.

---

## 3. Export (encrypted JSON file)

> **Superseded in part by v3:** export now writes format `version: 2` (nullable `password`, added `pin`); import accepts versions 1 and 2. See `v3-features.md` §3. The format below is version 1.

### Key decision: export key is a dedicated **export passphrase**, NOT the PIN and NOT biometrics
- **Biometrics cannot encrypt a portable file.** The biometric key lives in this phone's Keystore and is non-exportable; a new phone cannot decrypt anything encrypted with it. Biometric is used only to **authorize** the export action.
- **The PIN is too weak for a file that leaves the device.** Inside the app, the PIN is protected by the Keystore layer + lockout. An exported file has neither: 10^8 PINs can be brute-forced offline. So the file is protected by a passphrase with real entropy.

### Flow
1. Settings → Export → **re-authenticate** (biometric if enabled, else PIN) even though the vault is unlocked. Prevents a grab-the-unlocked-phone export.
2. Warning screen (plain text): "The export file contains all your passwords, protected only by the export passphrase. Store it somewhere safe and delete it after importing on your new device. If you forget the passphrase, the file is useless."
3. Passphrase screen: two fields (passphrase + confirm), min **12 characters**, plus a **Generate** button that fills a random passphrase of 5 groups × 4 chars from the Crockford Base32 alphabet (`XXXX-XXXX-XXXX-XXXX-XXXX`, 100 bits, `SecureRandom`) and shows it with a copy button and "Write this down" note. Password visual transformation with reveal toggle.
4. Pick destination with **Storage Access Framework** `ActivityResultContracts.CreateDocument("application/json")`, default name `password-storage-export-YYYYMMDD-HHmm.json`. No storage permissions. Write directly to the returned `Uri` — **no temp/cache files**.
5. Success → Snackbar "Exported N passwords".

### File format (v1)
```json
{
  "format": "password-storage-export",
  "version": 1,
  "createdAt": 1765650000000,
  "kdf": { "alg": "argon2id", "memoryKiB": 131072, "iterations": 4, "parallelism": 1, "salt": "<base64 16 bytes>" },
  "cipher": { "alg": "AES-256-GCM", "iv": "<base64 12 bytes>" },
  "ciphertext": "<base64>"
}
```
- `key = Argon2id(passphrase UTF-8 bytes, salt)`, 32 bytes. Export params are deliberately heavier than unlock params (one-time operation). If the device can't allocate 128 MiB, fall back to 64 MiB and iterations 6, and write the actual params used into the header.
- **AAD** = UTF-8 bytes of the header (everything except `ciphertext`) serialized canonically (fixed key order, no whitespace). Tampering with any header field must make decryption fail.
- Plaintext (before encryption) is UTF-8 JSON:
```json
{
  "sortMode": "CUSTOM",
  "entries": [
    { "service": "Google", "username": null, "email": "a@b.com", "phone": null,
      "password": "...", "createdAt": 0, "updatedAt": 0, "sortOrder": 0 }
  ]
}
```
- No DB ids in the file. No device identifiers. No app version beyond `version`.
- Serialization: `kotlinx.serialization` (approved dependency — pure Kotlin, JVM-testable; Android's `org.json` is not usable in JVM unit tests).
- Zero the plaintext `ByteArray`, key bytes and passphrase `CharArray`/bytes after use. (The passphrase passes through a `TextField` `String`; accepted limitation — don't keep extra copies.)
- All work off the main thread. Show a progress indicator during KDF.

---

## 4. Import

### Flow
1. Settings → Import (vault must be unlocked; on a new phone the user first sets up a new PIN, then imports).
2. Pick file with SAF `OpenDocument(arrayOf("application/json", "application/octet-stream", "*/*"))`.
3. Read with a hard size cap of **10 MB**; larger → "File is too large".
4. Parse header; reject if `format` mismatches or `version` > supported: "This file isn't a Password Storage export" / "This file was made by a newer version of the app".
   Validate KDF params against sane bounds (memoryKiB 8 192–262 144, iterations 1–10, parallelism 1–4, salt 16 bytes, iv 12 bytes) — reject out-of-range (prevents a malicious file from hanging/OOM-ing the device).
5. Passphrase field → derive → decrypt. Tag failure → "Wrong passphrase or the file is damaged" (one message for both; no lockout needed for a file).
6. Validate every entry with `EntryValidator`. Invalid entries are skipped and counted.
7. **Preview screen:** "N passwords found · X duplicates · Y invalid (will be skipped)" and choose a mode:
   - **Merge** (default): add entries; skip exact duplicates (same service, username, email, phone, password — case-insensitive service, exact others).
   - **Replace all**: delete every current entry, then insert the file's entries. Requires a second ConfirmDialog: `Replace all passwords?` / `Your current N passwords will be deleted and replaced with M from the file. This can't be undone.` destructive button `Replace`.
8. Write everything in **one DB transaction** — all or nothing.
9. Sort order: Merge → imported entries appended after current max `sortOrder`, keeping file order. Replace → use file's `sortOrder`, and apply file's `sortMode`.
10. Success → Snackbar "Imported N passwords" and return to list.

### Security
- Never log file contents, passphrase, or decrypted payload. Zero decrypted bytes after mapping to entities.
- Treat the file as hostile input: bounded sizes, strict JSON decoding (`ignoreUnknownKeys = false` for the header, string length limits per field via the validator).

---

## 5. Export/Import tests (required)
- Round-trip: export → import (Replace) on a fresh in-memory DB → identical entries and order.
- Wrong passphrase → failure, DB untouched.
- Flip one byte in ciphertext → failure. Change any header field (e.g. iterations) → failure (AAD).
- `version: 2` → "newer version" error. Out-of-range KDF params → rejected before derivation.
- Merge with duplicates → duplicates skipped, counts correct.
- Simulated exception mid-import → DB unchanged (transaction rollback).
- Generated passphrase: correct format, alphabet, and 100-bit length.

---

## 6. Doc updates
- CLAUDE.md: remove "import/export" from Out of scope; add Settings and Change PIN screens; mention sorting.
- security.md: add a section "Export file" summarizing section 3's key decision and the re-auth requirement.
- data-and-validation.md: add `sortOrder` to the entity and the schema version note.