package com.derizhy.passwordstorage.ui

import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.crypto.BiometricKeys
import com.derizhy.passwordstorage.core.crypto.BiometricUnlockResult
import com.derizhy.passwordstorage.core.crypto.PinChangeResult
import com.derizhy.passwordstorage.core.crypto.PinUnlockResult
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import com.derizhy.passwordstorage.core.security.DatabaseGate
import com.derizhy.passwordstorage.core.security.LockStateManager
import com.derizhy.passwordstorage.core.security.LockoutPolicy
import com.derizhy.passwordstorage.core.security.LockoutRecord
import com.derizhy.passwordstorage.core.security.LockoutStore
import com.derizhy.passwordstorage.core.security.MonotonicClock
import com.derizhy.passwordstorage.core.security.SensitiveClipboard
import com.derizhy.passwordstorage.core.security.VaultKeyAccess
import com.derizhy.passwordstorage.data.repo.EntryStore
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.ImportedEntry
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.domain.ValidatedEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.derizhy.passwordstorage.data.prefs.SortModeStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestCoroutineScheduler
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher

/** Shared fakes for ViewModel tests: real LockStateManager/LockoutPolicy over fake keys, DB and clock. */
internal class FakeVaultKeys(var setUp: Boolean, var correctPin: String) : VaultKeyAccess {
    /** Every PIN array handed in, so tests can check it was wiped. */
    val pinsSeen = mutableListOf<CharArray>()
    var keystoreBroken = false
    var setupFails = false
    var biometricUnlockFails = false
    var enabledBiometric = false

    override suspend fun isSetUp() = setUp

    override suspend fun setupWithPin(pin: CharArray): SecretBytes {
        pinsSeen += pin
        if (setupFails) throw IllegalStateException("keystore unavailable")
        setUp = true
        return SecretBytes(ByteArray(32) { 1 })
    }

    override suspend fun unlockWithPin(pin: CharArray): PinUnlockResult {
        pinsSeen += pin
        if (keystoreBroken) return PinUnlockResult.KeystoreFailure(IllegalStateException("broken"))
        return if (pin.contentEquals(correctPin.toCharArray())) {
            PinUnlockResult.Success(SecretBytes(ByteArray(32) { 1 }))
        } else {
            PinUnlockResult.WrongPin(AEADBadTagException())
        }
    }

    /** DEK byte the biometric path unwraps; anything but 1 differs from the PIN path's DEK. */
    var biometricDekByte: Byte = 1

    override suspend fun unlockWithBiometricCipher(authenticatedCipher: Cipher): BiometricUnlockResult =
        if (biometricUnlockFails) {
            BiometricUnlockResult.Failed(IllegalStateException("bad cipher"))
        } else {
            BiometricUnlockResult.Success(SecretBytes(ByteArray(32) { biometricDekByte }))
        }

    override suspend fun enableBiometric(dek: SecretBytes, authenticatedCipher: Cipher) {
        enabledBiometric = true
    }

    var changeFails = false
    val changes = mutableListOf<String>()

    override suspend fun changePin(current: CharArray, new: CharArray): PinChangeResult {
        pinsSeen += current
        pinsSeen += new
        if (keystoreBroken) return PinChangeResult.KeystoreFailure(IllegalStateException("broken"))
        if (!current.contentEquals(correctPin.toCharArray())) return PinChangeResult.WrongPin(AEADBadTagException())
        if (changeFails) throw java.io.IOException("disk full")
        correctPin = String(new)
        changes += correctPin
        return PinChangeResult.Success
    }
}

internal class FakeDatabase : DatabaseGate {
    var isOpen = false
    override suspend fun open(dek: SecretBytes) { isOpen = true }
    override fun detach() = Unit
    override suspend fun close() { isOpen = false }
}

internal class FakeBiometricKeys(
    var enabled: Boolean = false,
    var unlockCipher: BiometricCipherResult = BiometricCipherResult.NotEnabled,
    var enrollmentCipher: BiometricCipherResult = BiometricCipherResult.Ready(newCipher()),
) : BiometricKeys {
    var disableCalls = 0
    var unlockCipherCalls = 0
    var enrollmentCipherCalls = 0

    override suspend fun isBiometricEnabled() = enabled
    override suspend fun biometricEnrollmentCipher(): BiometricCipherResult {
        enrollmentCipherCalls++
        return enrollmentCipher
    }
    override suspend fun biometricUnlockCipher(): BiometricCipherResult {
        unlockCipherCalls++
        return unlockCipher
    }
    override suspend fun disableBiometric() {
        disableCalls++
        enabled = false
    }
}

/** Monotonic clock driven by the coroutine test scheduler's virtual time. */
internal class VirtualClock(private val scheduler: TestCoroutineScheduler) : MonotonicClock {
    override fun elapsedRealtimeMillis() = 1_000_000 + scheduler.currentTime
    override fun bootCount() = 1
}

internal class MemoryLockoutStore : LockoutStore {
    var record = LockoutRecord()
    override suspend fun read() = record
    override suspend fun write(record: LockoutRecord) { this.record = record }
}

internal class Vault(scheduler: TestCoroutineScheduler, setUp: Boolean, correctPin: String) {
    val keys = FakeVaultKeys(setUp, correctPin)
    val db = FakeDatabase()
    val lockout = LockoutPolicy(MemoryLockoutStore(), VirtualClock(scheduler))
    val manager = LockStateManager(keys, db, lockout, CoroutineScope(Dispatchers.Unconfined))
}

internal fun newCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding")

internal fun String.digits(): List<Int> = map { it - '0' }

/** In-memory [EntryStore] with the repository's ordering and locked behaviour. */
internal class FakeEntryStore(initial: List<Entry> = emptyList()) : EntryStore {
    private val entries = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1
    private var now = 1_000L

    var locked = false
    var failWrites = false
    val inserted = mutableListOf<ValidatedEntry>()
    val updated = mutableListOf<Pair<Long, ValidatedEntry>>()

    val all: List<Entry> get() = entries.value

    private fun checkOpen() {
        if (locked) throw VaultLockedException()
    }

    private fun checkWritable() {
        checkOpen()
        if (failWrites) throw IllegalStateException("disk full")
    }

    val reorders = mutableListOf<List<Long>>()

    /** Bumped by [lockNow] so active observations re-emit and fail, like the real repository. */
    private val lockTick = MutableStateFlow(0)

    /** Locks while observed: every active [observeEntries] flow throws [VaultLockedException]. */
    fun lockNow() {
        locked = true
        lockTick.value++
    }

    override fun observeEntries(mode: SortMode): Flow<List<Entry>> {
        checkOpen()
        return combine(entries, lockTick) { list, _ -> list }.map { list ->
            checkOpen()
            when (mode) {
                SortMode.ALPHA_ASC -> list.sortedWith(
                    compareBy<Entry, String>(String.CASE_INSENSITIVE_ORDER) { it.service }
                        .thenByDescending { it.updatedAt }.thenBy { it.id },
                )
                SortMode.ALPHA_DESC -> list.sortedWith(
                    compareByDescending<Entry, String>(String.CASE_INSENSITIVE_ORDER) { it.service }
                        .thenByDescending { it.updatedAt }.thenBy { it.id },
                )
                SortMode.CUSTOM -> list.sortedWith(compareBy<Entry> { it.sortOrder }.thenBy { it.id })
            }
        }
    }

    override suspend fun snapshot(): List<Entry> {
        checkOpen()
        return entries.value.sortedWith(compareBy<Entry> { it.sortOrder }.thenBy { it.id })
    }

    override suspend fun importEntries(rows: List<ImportedEntry>, replaceAll: Boolean) {
        checkWritable()
        val base = if (replaceAll) 0 else (entries.value.maxOfOrNull { it.sortOrder + 1 } ?: 0)
        val added = rows.mapIndexed { i, r ->
            Entry(nextId++, r.entry.service, r.entry.username, r.entry.email, r.entry.phone, r.entry.password, r.createdAt, r.updatedAt, base + i, r.entry.pin)
        }
        entries.value = (if (replaceAll) emptyList() else entries.value) + added
    }

    override suspend fun reorder(idsInOrder: List<Long>) {
        checkWritable()
        reorders += idsInOrder
        val position = idsInOrder.withIndex().associate { (i, id) -> id to i }
        entries.value = entries.value.map { e -> position[e.id]?.let { e.copy(sortOrder = it) } ?: e }
    }

    override suspend fun getById(id: Long): Entry? {
        checkOpen()
        return entries.value.firstOrNull { it.id == id }
    }

    override suspend fun insert(entry: ValidatedEntry): Long {
        checkWritable()
        inserted += entry
        val id = nextId++
        now++
        val last = entries.value.maxOfOrNull { it.sortOrder + 1 } ?: 0
        entries.value += Entry(id, entry.service, entry.username, entry.email, entry.phone, entry.password, now, now, last, entry.pin)
        return id
    }

    override suspend fun update(id: Long, entry: ValidatedEntry): Boolean {
        checkWritable()
        updated += id to entry
        val old = entries.value.firstOrNull { it.id == id } ?: return false
        now++
        entries.value = entries.value.map {
            if (it.id != id) it else old.copy(
                service = entry.service, username = entry.username, email = entry.email,
                phone = entry.phone, password = entry.password, pin = entry.pin, updatedAt = now,
            )
        }
        return true
    }

    override suspend fun delete(id: Long): Boolean {
        checkWritable()
        val before = entries.value.size
        entries.value = entries.value.filterNot { it.id == id }
        return entries.value.size < before
    }

    /** Simulates another screen deleting [id]. */
    fun remove(id: Long) {
        entries.value = entries.value.filterNot { it.id == id }
    }
}

internal class FakeClipboard : SensitiveClipboard {
    val copies = mutableListOf<String>()
    override fun copySensitive(label: String, text: CharSequence) {
        copies += text.toString()
    }
}

internal fun entry(
    id: Long,
    service: String,
    username: String? = null,
    email: String? = null,
    phone: String? = null,
    password: String? = "pw-$id",
    updatedAt: Long = 0,
    pin: String? = null,
) = Entry(id, service, username, email, phone, password, createdAt = 0, updatedAt = updatedAt, pin = pin)

/** In-memory Preferences DataStore (the file-backed one is flaky on Windows JVMs). */
internal class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val mutex = Mutex()
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        mutex.withLock { transform(state.value).also { state.value = it } }
}

internal fun memorySortModeStore(): SortModeStore = SortModeStore(MemoryDataStore())
