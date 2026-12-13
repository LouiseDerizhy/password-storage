---
name: vault-crypto
description: Use when implementing or changing anything in core/crypto or core/security — PIN setup/unlock, Argon2id key derivation, Android Keystore keys, DEK wrapping, BiometricPrompt CryptoObject, SQLCipher passphrase, lockout, or auto-lock.
---

# Vault Crypto Implementation Guide

Source of truth for the design: `docs/rules/security.md`. This skill is the HOW.

## Before writing code
1. Re-read `docs/rules/security.md` sections 1–3.
2. State which part of the key hierarchy you are touching and what invariant must hold afterwards.

## Building blocks (use exactly these)

### AES-GCM helper
```kotlin
object Gcm {
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    data class Box(val iv: ByteArray, val ct: ByteArray)

    fun seal(key: SecretKey, plain: ByteArray): Box {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key)            // let provider generate IV (required for Keystore keys)
        return Box(c.iv, c.doFinal(plain))
    }
    fun open(key: SecretKey, box: Box): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, box.iv))
        return c.doFinal(box.ct)                    // throws AEADBadTagException on wrong key
    }
}
```
For non-Keystore keys (KEK_pin as `SecretKeySpec`), provider-generated IV is also fine.

### Keystore keys
```kotlin
fun deviceWrapKey(): SecretKey = getOrCreate("device_wrap") {
    setBlockModes(KeyProperties.BLOCK_MODE_GCM)
    setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
    setKeySize(256)
    setRandomizedEncryptionRequired(true)
}
fun bioWrapKey(): SecretKey = getOrCreate("bio_wrap") {
    /* same as above, plus: */
    setUserAuthenticationRequired(true)
    if (Build.VERSION.SDK_INT >= 30)
        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
    else @Suppress("DEPRECATION") setUserAuthenticationValidityDurationSeconds(-1)
    setInvalidatedByBiometricEnrollment(true)
}
```
Try `setIsStrongBoxBacked(true)` first (API 28+); on `StrongBoxUnavailableException` regenerate without it.

### Biometric unlock flow
1. `cipher = Cipher.getInstance(...).apply { init(DECRYPT_MODE, bioWrapKey(), GCMParameterSpec(128, ivBio)) }`
   — catch `KeyPermanentlyInvalidatedException` here → disable biometric path, fall back to PIN.
2. `BiometricPrompt(...).authenticate(promptInfo, BiometricPrompt.CryptoObject(cipher))`
   with `setAllowedAuthenticators(BIOMETRIC_STRONG)` and negative button "Use PIN".
3. In `onAuthenticationSucceeded`: `dek = result.cryptoObject!!.cipher!!.doFinal(ctBio)` (handle null without `!!` in real code).

### PIN derivation
- Argon2id via argon2kt; run on `Dispatchers.Default`; wipe PIN `CharArray` and intermediate `ByteArray`s in `finally`.
- Benchmark once at setup on the device; store chosen params with the salt so future unlocks use identical params.

### SQLCipher
- `System.loadLibrary("sqlcipher")` once in `App`.
- `Room.databaseBuilder(...).openHelperFactory(SupportOpenHelperFactory(dek.copyOf()))` — pass a copy; factory may clear it.
- Never keep the DB open while locked.

## Required tests (instrumented, `androidTest/`)
- PIN setup → unlock with same PIN returns identical DEK.
- Wrong PIN → `AEADBadTagException`, lockout counter increments.
- Two encryptions of same plaintext produce different IVs and ciphertexts.
- Delete `bio_wrap` alias → biometric path reports invalidated, PIN path still unlocks.
- Lock → DEK reference null / zeroed, repository throws `VaultLockedException`.

## Red flags — stop and ask if you catch yourself
- Writing `MessageDigest.getInstance("SHA-256")` for storage.
- Persisting anything derived from the PIN other than the wrapped DEK.
- Using a fixed or zero IV. Using ECB or CBC without MAC.
- Catching crypto exceptions and continuing silently.
