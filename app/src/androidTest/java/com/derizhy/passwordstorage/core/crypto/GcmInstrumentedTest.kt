package com.derizhy.passwordstorage.core.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
class GcmInstrumentedTest {
    private val fx = VaultFixture()
    private val aad = "aad".toByteArray()
    private val plain = ByteArray(32) { it.toByte() }

    @After fun tearDown() = fx.close()

    private fun softwareKey(): SecretKey = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES")

    private fun assertFreshIvs(key: SecretKey, n: Int) {
        val boxes = List(n) { Gcm.seal(key, plain, aad) }
        boxes.forEach { assertEquals(Gcm.IV_BYTES, it.iv.size) }
        assertEquals("IVs must be unique", n, boxes.map { ByteBuffer.wrap(it.iv) }.toSet().size)
        assertEquals("ciphertexts must differ", n, boxes.map { ByteBuffer.wrap(it.ct) }.toSet().size)
        boxes.forEach { assertArrayEquals(plain, Gcm.open(key, it, aad)) }
    }

    @Test fun twoEncryptionsOfSamePlaintextDiffer_keystoreKey() {
        val key = fx.keys.getOrCreateDeviceWrapKey()
        val a = Gcm.seal(key, plain, aad)
        val b = Gcm.seal(key, plain, aad)
        assertFalse(a.iv.contentEquals(b.iv))
        assertFalse(a.ct.contentEquals(b.ct))
    }

    @Test fun twoEncryptionsOfSamePlaintextDiffer_softwareKey() {
        val key = softwareKey()
        val a = Gcm.seal(key, plain, aad)
        val b = Gcm.seal(key, plain, aad)
        assertFalse(a.iv.contentEquals(b.iv))
        assertFalse(a.ct.contentEquals(b.ct))
    }

    @Test fun ivUniquenessOverManyEncryptions_keystoreKey() = assertFreshIvs(fx.keys.getOrCreateDeviceWrapKey(), 50)

    @Test fun ivUniquenessOverManyEncryptions_softwareKey() = assertFreshIvs(softwareKey(), 500)

    @Test fun ciphertextIncludes128BitTag() {
        assertEquals(plain.size + 16, Gcm.seal(softwareKey(), plain, aad).ct.size)
    }

    @Test(expected = AEADBadTagException::class)
    fun wrongKeyFailsWithTagError() {
        Gcm.open(softwareKey(), Gcm.seal(softwareKey(), plain, aad), aad)
    }

    @Test(expected = AEADBadTagException::class)
    fun wrongAadFailsWithTagError() {
        val key = softwareKey()
        Gcm.open(key, Gcm.seal(key, plain, aad), "other".toByteArray())
    }

    @Test(expected = AEADBadTagException::class)
    fun tamperedCiphertextFailsWithTagError() {
        val key = fx.keys.getOrCreateDeviceWrapKey()
        val box = Gcm.seal(key, plain, aad)
        box.ct[0] = (box.ct[0].toInt() xor 1).toByte()
        Gcm.open(key, box, aad)
    }

    @Test fun boxSerializationRoundTrips() {
        val box = Gcm.seal(softwareKey(), plain, aad)
        val back = Gcm.Box.fromBytes(box.toBytes())
        assertArrayEquals(box.iv, back.iv)
        assertArrayEquals(box.ct, back.ct)
    }
}
