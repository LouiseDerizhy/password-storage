package com.derizhy.passwordstorage.core.crypto

import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

@RunWith(AndroidJUnit4::class)
class KeyManagerAndKdfInstrumentedTest {
    private val fx = VaultFixture()

    @After fun tearDown() = fx.close()

    private fun info(key: SecretKey): KeyInfo =
        SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore").getKeySpec(key, KeyInfo::class.java) as KeyInfo

    // ---- KeyManager ---------------------------------------------------------------------------

    @Test fun deviceWrapKeyIsAes256GcmWithoutUserAuth() {
        val info = info(fx.keys.getOrCreateDeviceWrapKey())
        assertEquals(256, info.keySize)
        assertFalse(info.isUserAuthenticationRequired)
        assertTrue(info.blockModes.contains(KeyProperties.BLOCK_MODE_GCM))
    }

    @Test fun deviceWrapKeyUsesStrongBoxWhenAvailableElseFallsBack() {
        val key = fx.keys.getOrCreateDeviceWrapKey() // must succeed either way
        val hasStrongBox = fx.context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val level = info(key).securityLevel
            if (hasStrongBox) assertEquals(KeyProperties.SECURITY_LEVEL_STRONGBOX, level)
            else assertTrue(level != KeyProperties.SECURITY_LEVEL_STRONGBOX)
        }
    }

    @Test fun getOrCreateReusesTheSameKey() {
        val a = fx.keys.getOrCreateDeviceWrapKey()
        val box = Gcm.seal(a, byteArrayOf(1, 2, 3), byteArrayOf())
        val b = fx.keys.getOrCreateDeviceWrapKey()
        assertArrayEquals(byteArrayOf(1, 2, 3), Gcm.open(b, box, byteArrayOf()))
    }

    @Test fun getDeviceWrapKeyNeverCreates() {
        assertNull(fx.keys.getDeviceWrapKey())
        fx.keys.getOrCreateDeviceWrapKey()
        assertNotNull(fx.keys.getDeviceWrapKey())
    }

    /** Needs a secure lock screen + enrolled strong biometric; skipped otherwise (e.g. bare emulator). */
    @Test fun bioWrapKeyRequiresStrongBiometricPerUseAndIsInvalidatedByEnrollment() {
        val key = try {
            fx.keys.createBioWrapKey()
        } catch (e: IllegalStateException) {
            null
        } catch (e: GeneralSecurityException) {
            null
        }
        assumeTrue("No secure lock screen / biometric enrolled on this device", key != null)
        val info = info(key!!)
        assertTrue(info.isUserAuthenticationRequired)
        assertTrue(info.isInvalidatedByBiometricEnrollment)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertEquals(0, info.userAuthenticationValidityDurationSeconds)
            assertEquals(KeyProperties.AUTH_BIOMETRIC_STRONG, info.userAuthenticationType)
        } else {
            @Suppress("DEPRECATION")
            assertEquals(-1, info.userAuthenticationValidityDurationSeconds)
        }
        // Without BiometricPrompt the key must be unusable.
        val cipher = Gcm.encryptCipher(key)
        try {
            cipher.doFinal(byteArrayOf(1))
            throw AssertionError("bio_wrap encrypted without user authentication")
        } catch (expected: Exception) {
            // UserNotAuthenticated / IllegalBlockSize wrapping a Keystore auth error.
        }
    }

    @Test fun deleteBioWrapKeyRemovesOnlyTheBioKey() {
        fx.keys.getOrCreateDeviceWrapKey()
        fx.createNonAuthBioTestKey()
        fx.keys.deleteBioWrapKey()
        assertNull(fx.keys.getBioWrapKey())
        assertNotNull(fx.keys.getDeviceWrapKey())
    }

    // ---- PinKdf -------------------------------------------------------------------------------

    private val salt = ByteArray(16) { it.toByte() }

    @Test fun deriveIsDeterministicAnd32Bytes() {
        val a = fx.kdf.derive(VaultFixture.pin("12345678"), salt, VaultFixture.FAST_PARAMS)
        val b = fx.kdf.derive(VaultFixture.pin("12345678"), salt, VaultFixture.FAST_PARAMS)
        assertEquals(32, a.bytes().size)
        assertArrayEquals(a.bytes(), b.bytes())
    }

    @Test fun differentPinSaltOrParamsGiveDifferentKeys() {
        val base = fx.kdf.derive(VaultFixture.pin("12345678"), salt, VaultFixture.FAST_PARAMS).bytes()
        val otherPin = fx.kdf.derive(VaultFixture.pin("12345679"), salt, VaultFixture.FAST_PARAMS).bytes()
        val otherSalt = fx.kdf.derive(VaultFixture.pin("12345678"), ByteArray(16), VaultFixture.FAST_PARAMS).bytes()
        val otherParams = fx.kdf.derive(
            VaultFixture.pin("12345678"), salt, VaultFixture.FAST_PARAMS.copy(iterations = 2),
        ).bytes()
        listOf(otherPin, otherSalt, otherParams).forEach { assertFalse(base.contentEquals(it)) }
    }

    @Test fun deriveMatchesArgon2idReferenceVector() {
        // Independently computed with the Argon2 reference implementation (argon2-cffi,
        // hash_secret_raw, Type.ID, version 0x13, m=8192 KiB, t=1, p=1, len=32).
        // Guards against wrong mode (i/d vs id), version or parameter wiring.
        val kek = fx.kdf.derive(VaultFixture.pin("12345678"), salt, VaultFixture.FAST_PARAMS)
        assertEquals(REFERENCE_KEK_HEX, kek.bytes().joinToString("") { "%02x".format(it) })
    }

    @Test fun deriveDoesNotWipeCallerPin() {
        val pin = VaultFixture.pin("12345678")
        fx.kdf.derive(pin, salt, VaultFixture.FAST_PARAMS)
        assertArrayEquals("12345678".toCharArray(), pin)
    }

    @Test(expected = IllegalArgumentException::class)
    fun deriveRejectsNonDigitPin() {
        fx.kdf.derive(VaultFixture.pin("1234567x"), salt, VaultFixture.FAST_PARAMS)
    }

    @Test fun calibrationOnDeviceStaysWithinSafetyBounds() {
        val p = fx.kdf.calibrate()
        assertTrue("$p", p.memoryKiB >= Argon2Calibrator.MIN_MEMORY_KIB)
        assertTrue("$p", p.iterations in Argon2Calibrator.minIterations(p.memoryKiB)..Argon2Calibrator.MAX_ITERATIONS)
        assertEquals(1, p.parallelism)
    }

    private companion object {
        const val REFERENCE_KEK_HEX = "213b572e06a1f5ed714ba7e10b5133001ccd1dd8c8af3154acb758965e7cf278"
    }
}
