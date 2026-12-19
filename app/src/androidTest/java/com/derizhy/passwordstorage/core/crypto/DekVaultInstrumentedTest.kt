package com.derizhy.passwordstorage.core.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.derizhy.passwordstorage.core.crypto.VaultFixture.Companion.pin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher

@RunWith(AndroidJUnit4::class)
class DekVaultInstrumentedTest {
    private val fx = VaultFixture()
    private val vault = fx.vault()

    @After fun tearDown() = fx.close()

    private suspend fun unlock(digits: String): PinUnlockResult = vault.unlockWithPin(pin(digits))

    private fun PinUnlockResult.dek(): ByteArray = when (this) {
        is PinUnlockResult.Success -> dek.bytes()
        else -> throw AssertionError("expected Success, got $this")
    }

    private fun BiometricCipherResult.cipher(): Cipher = when (this) {
        is BiometricCipherResult.Ready -> cipher
        else -> throw AssertionError("expected Ready, got $this")
    }

    /** Enables the biometric path using a non-auth stand-in key at the bio_wrap alias (see fixture). */
    private suspend fun enableBiometricWithTestKey(dek: SecretBytes) {
        val key = fx.createNonAuthBioTestKey()
        vault.enableBiometric(dek, Gcm.encryptCipher(key))
    }

    // ---- skill: PIN setup → unlock with same PIN returns identical DEK -------------------------

    @Test fun setupThenUnlockWithSamePinReturnsIdenticalDek() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024")).copyBytes()
        assertEquals(32, dek.size)
        assertTrue(vault.isSetUp())
        assertArrayEquals(dek, unlock("20481024").dek())
        assertArrayEquals(dek, unlock("20481024").dek()) // repeatable
    }

    @Test fun eachSetupGeneratesADifferentRandomDek() = runBlocking {
        val first = vault.setupWithPin(pin("11112222")).copyBytes()
        VaultFixture().use { other ->
            val second = other.vault().setupWithPin(pin("11112222")).copyBytes()
            assertFalse(first.contentEquals(second))
        }
    }

    // ---- skill: Wrong PIN → AEADBadTagException (lockout counter: core/security step) ----------

    @Test fun wrongPinFailsWithTagError() = runBlocking {
        vault.setupWithPin(pin("20481024"))
        val r = unlock("20481025")
        assertTrue("got $r", r is PinUnlockResult.WrongPin)
        assertTrue(AEADBadTagException::class.java.isInstance((r as PinUnlockResult.WrongPin).cause))
    }

    @Test fun wrongPinDoesNotAffectLaterCorrectUnlock() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024")).copyBytes()
        repeat(3) { assertTrue(unlock("00000000") is PinUnlockResult.WrongPin) }
        assertArrayEquals(dek, unlock("20481024").dek())
    }

    @Test fun unlockBeforeSetupIsNotSetUp() = runBlocking {
        assertFalse(vault.isSetUp())
        assertEquals(PinUnlockResult.NotSetUp, unlock("12345678"))
    }

    // ---- outer vs inner failures ----------------------------------------------------------------

    @Test fun missingDeviceKeyIsKeystoreFailureNotWrongPin() = runBlocking {
        vault.setupWithPin(pin("20481024"))
        fx.keyStore().deleteEntry(fx.keys.deviceAlias)
        val r = unlock("20481024")
        assertTrue("got $r", r is PinUnlockResult.KeystoreFailure)
        // And getDeviceWrapKey() must not have silently created a new key.
        assertNull(fx.keys.getDeviceWrapKey())
    }

    @Test fun tamperedOuterCiphertextIsKeystoreFailureNotWrongPin() = runBlocking {
        vault.setupWithPin(pin("20481024"))
        val stored = fx.store.readPinWrap()!!
        val ct = stored.outer.ct.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        fx.store.writePinWrap(StoredPinWrap(stored.salt, stored.params, Gcm.Box(stored.outer.iv, ct)))
        assertTrue(unlock("20481024") is PinUnlockResult.KeystoreFailure)
    }

    @Test fun setupTwiceIsRefusedAndOriginalVaultSurvives() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024")).copyBytes()
        try {
            vault.setupWithPin(pin("99999999"))
            fail("second setup must be refused")
        } catch (expected: IllegalStateException) {
        }
        assertArrayEquals(dek, unlock("20481024").dek())
        assertTrue(unlock("99999999") is PinUnlockResult.WrongPin)
    }

    // ---- PIN handling ---------------------------------------------------------------------------

    @Test fun pinArraysAreWipedAfterSetupAndUnlock() = runBlocking {
        val setupPin = pin("20481024")
        vault.setupWithPin(setupPin)
        assertTrue(setupPin.all { it == '\u0000' })

        val goodPin = pin("20481024")
        vault.unlockWithPin(goodPin)
        assertTrue(goodPin.all { it == '\u0000' })

        val badPin = pin("11111111")
        vault.unlockWithPin(badPin)
        assertTrue(badPin.all { it == '\u0000' })
    }

    @Test fun invalidPinIsRejectedAndStillWiped() = runBlocking {
        val shortPin = pin("1234")
        try {
            vault.setupWithPin(shortPin)
            fail("short PIN accepted")
        } catch (expected: IllegalArgumentException) {
        }
        assertTrue(shortPin.all { it == '\u0000' })
        assertFalse(vault.isSetUp())
    }

    @Test fun storedMaterialNeverContainsTheDekOrPin() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024")).copyBytes()
        val s = fx.store.readPinWrap()!!
        val pinBytes = "20481024".toByteArray()
        listOf(s.salt, s.outer.iv, s.outer.ct).forEach { blob ->
            assertFalse(blob.containsSlice(dek))
            assertFalse(blob.containsSlice(pinBytes))
        }
    }

    // ---- lock: DEK zeroed (LockStateManager / VaultLockedException: later steps) -------------

    @Test fun wipingUnlockedDekZeroesIt() = runBlocking {
        vault.setupWithPin(pin("20481024")).wipe()
        val secret = (unlock("20481024") as PinUnlockResult.Success).dek
        val view = secret.bytes()
        secret.wipe()
        assertTrue(secret.isWiped)
        assertTrue(view.all { it == 0.toByte() })
    }

    // ---- biometric path ---------------------------------------------------------------------------

    @Test fun biometricWrapUnwrapRoundTrip() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024"))
        val expected = dek.copyBytes()
        enableBiometricWithTestKey(dek)
        assertTrue(vault.isBiometricEnabled())

        val cipher = vault.biometricUnlockCipher().cipher()
        val r = vault.unlockWithBiometricCipher(cipher)
        assertTrue("got $r", r is BiometricUnlockResult.Success)
        assertArrayEquals(expected, (r as BiometricUnlockResult.Success).dek.bytes())
    }

    @Test fun biometricNotEnabledByDefault() = runBlocking {
        vault.setupWithPin(pin("20481024"))
        assertFalse(vault.isBiometricEnabled())
        assertEquals(BiometricCipherResult.NotEnabled, vault.biometricUnlockCipher())
    }

    // skill: Delete bio_wrap alias → biometric path reports invalidated, PIN path still unlocks.
    @Test fun deletedBioKeyReportsInvalidatedAndPinPathStillUnlocks() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024"))
        val expected = dek.copyBytes()
        enableBiometricWithTestKey(dek)

        fx.keyStore().deleteEntry(fx.keys.bioAlias)

        assertEquals(BiometricCipherResult.Invalidated, vault.biometricUnlockCipher())
        assertFalse("biometric must be disabled after invalidation", vault.isBiometricEnabled())
        assertNull(fx.store.readBioWrap())
        assertArrayEquals(expected, unlock("20481024").dek())
    }

    @Test fun biometricCanBeReEnabledAfterInvalidation() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024"))
        val expected = dek.copyBytes()
        enableBiometricWithTestKey(dek)
        fx.keyStore().deleteEntry(fx.keys.bioAlias)
        vault.biometricUnlockCipher()

        val again = (unlock("20481024") as PinUnlockResult.Success).dek
        enableBiometricWithTestKey(again)
        val r = vault.unlockWithBiometricCipher(vault.biometricUnlockCipher().cipher())
        assertArrayEquals(expected, (r as BiometricUnlockResult.Success).dek.bytes())
    }

    @Test fun disableBiometricRemovesKeyAndWrapButKeepsPin() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024"))
        val expected = dek.copyBytes()
        enableBiometricWithTestKey(dek)
        vault.disableBiometric()
        assertFalse(vault.isBiometricEnabled())
        assertNull(fx.keys.getBioWrapKey())
        assertEquals(BiometricCipherResult.NotEnabled, vault.biometricUnlockCipher())
        assertArrayEquals(expected, unlock("20481024").dek())
    }

    @Test fun biometricUnlockWithWrongCipherFails() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024"))
        enableBiometricWithTestKey(dek)
        val wrongIv = Gcm.decryptCipher(fx.keys.getBioWrapKey()!!, ByteArray(Gcm.IV_BYTES))
        assertTrue(vault.unlockWithBiometricCipher(wrongIv) is BiometricUnlockResult.Failed)
    }

    @Test fun enableBiometricBeforeSetupIsRefused() = runBlocking {
        try {
            enableBiometricWithTestKey(SecretBytes(ByteArray(32)))
            fail("enabled biometric without a vault")
        } catch (expected: IllegalStateException) {
        }
        assertFalse(vault.isBiometricEnabled())
    }

    // ---- real calibration end-to-end --------------------------------------------------------------

    @Test fun setupWithRealCalibrationStoresParamsAndUnlocks() = runBlocking {
        val calibrated = fx.vault(calibrate = fx.kdf::calibrate)
        val dek = calibrated.setupWithPin(pin("31415926")).copyBytes()
        val params = fx.store.readPinWrap()!!.params
        assertTrue("$params", params.memoryKiB >= Argon2Calibrator.MIN_MEMORY_KIB)
        assertArrayEquals(dek, (calibrated.unlockWithPin(pin("31415926")) as PinUnlockResult.Success).dek.bytes())
    }

    // ---- v2 §1: change PIN ------------------------------------------------------------------------

    private suspend fun change(current: String, new: String, on: DekVault = vault): PinChangeResult =
        on.changePin(pin(current), pin(new))

    @Test fun changePinOldFailsNewUnlocksDekIdentical() = runBlocking {
        val before = vault.setupWithPin(pin("20481024")).copyBytes()
        assertEquals(PinChangeResult.Success, change("20481024", "73915820"))
        assertTrue(unlock("20481024") is PinUnlockResult.WrongPin)
        assertArrayEquals(before, unlock("73915820").dek())
    }

    @Test fun changePinWritesAFreshSaltAndKeepsTheStoredParams() = runBlocking {
        vault.setupWithPin(pin("20481024"))
        val old = fx.store.readPinWrap()!!
        change("20481024", "73915820")
        val new = fx.store.readPinWrap()!!
        assertFalse(old.salt.contentEquals(new.salt))
        assertFalse(old.outer.iv.contentEquals(new.outer.iv))
        assertEquals(old.params, new.params)
    }

    @Test fun biometricUnlockStillWorksAfterPinChange() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024"))
        val expected = dek.copyBytes()
        enableBiometricWithTestKey(dek)
        val bioBefore = fx.store.readBioWrap()!!.box.ct

        assertEquals(PinChangeResult.Success, change("20481024", "73915820"))

        assertTrue(vault.isBiometricEnabled())
        assertArrayEquals("wrapped_bio untouched", bioBefore, fx.store.readBioWrap()!!.box.ct)
        val r = vault.unlockWithBiometricCipher(vault.biometricUnlockCipher().cipher())
        assertArrayEquals(expected, (r as BiometricUnlockResult.Success).dek.bytes())
    }

    @Test fun failureBeforeCommitKeepsTheOldPin() = runBlocking {
        val failing = FailingWriteStore(fx.store)
        val v = DekVault(keys = fx.keys, kdf = fx.kdf, store = failing, calibrate = { VaultFixture.FAST_PARAMS })
        val dek = v.setupWithPin(pin("20481024")).copyBytes()
        failing.failPinWrites = true
        val current = pin("20481024")
        val new = pin("73915820")
        try {
            v.changePin(current, new)
            fail("the simulated write failure must propagate")
        } catch (expected: java.io.IOException) {
        }
        assertTrue("PINs wiped on failure", current.all { it == '\u0000' } && new.all { it == '\u0000' })
        assertArrayEquals(dek, (v.unlockWithPin(pin("20481024")) as PinUnlockResult.Success).dek.bytes())
        assertTrue(v.unlockWithPin(pin("73915820")) is PinUnlockResult.WrongPin)
    }

    @Test fun wrongCurrentPinChangesNothing() = runBlocking {
        val dek = vault.setupWithPin(pin("20481024")).copyBytes()
        val before = fx.store.readPinWrap()!!.outer.ct
        val r = change("00000000", "73915820")
        assertTrue("got $r", r is PinChangeResult.WrongPin)
        assertArrayEquals(before, fx.store.readPinWrap()!!.outer.ct)
        assertArrayEquals(dek, unlock("20481024").dek())
    }

    @Test fun changePinBeforeSetupIsNotSetUp() = runBlocking {
        assertEquals(PinChangeResult.NotSetUp, change("20481024", "73915820"))
        assertFalse(vault.isSetUp())
    }

    @Test fun changePinWithMissingDeviceKeyIsKeystoreFailure() = runBlocking {
        vault.setupWithPin(pin("20481024"))
        fx.keyStore().deleteEntry(fx.keys.deviceAlias)
        assertTrue(change("20481024", "73915820") is PinChangeResult.KeystoreFailure)
    }

    @Test fun changePinWipesBothPinArraysOnEveryPath() = runBlocking {
        vault.setupWithPin(pin("20481024"))
        listOf("00000000" to "73915820", "20481024" to "73915820").forEach { (c, n) ->
            val current = pin(c)
            val new = pin(n)
            vault.changePin(current, new)
            assertTrue(current.all { it == '\u0000' })
            assertTrue(new.all { it == '\u0000' })
        }
        val badNew = pin("1234")
        val current = pin("73915820")
        try {
            vault.changePin(current, badNew)
            fail("invalid new PIN accepted")
        } catch (expected: IllegalArgumentException) {
        }
        assertTrue(current.all { it == '\u0000' } && badNew.all { it == '\u0000' })
    }

    /** Delegating store whose PIN-wrap write can be made to fail before anything is committed. */
    private class FailingWriteStore(private val delegate: VaultKeyStore) : VaultKeyStore by delegate {
        var failPinWrites = false
        override suspend fun writePinWrap(wrap: StoredPinWrap) {
            if (failPinWrites) throw java.io.IOException("simulated disk failure")
            delegate.writePinWrap(wrap)
        }
    }

    private fun ByteArray.containsSlice(needle: ByteArray): Boolean =
        (0..size - needle.size).any { i -> needle.indices.all { j -> this[i + j] == needle[j] } }
}
