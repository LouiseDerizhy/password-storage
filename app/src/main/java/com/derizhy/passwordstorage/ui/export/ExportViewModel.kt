package com.derizhy.passwordstorage.ui.export

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.core.backup.BackupCrypto
import com.derizhy.passwordstorage.core.backup.ExportHandoff
import com.derizhy.passwordstorage.core.backup.ExportOutcome
import com.derizhy.passwordstorage.core.backup.ExportPayloads
import com.derizhy.passwordstorage.core.backup.KdfMemoryException
import com.derizhy.passwordstorage.core.backup.PassphraseGenerator
import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.crypto.BiometricKeys
import com.derizhy.passwordstorage.core.security.LockStateManager
import com.derizhy.passwordstorage.core.security.LockoutPolicy
import com.derizhy.passwordstorage.core.security.LockoutStatus
import com.derizhy.passwordstorage.core.security.PinCheckResult
import com.derizhy.passwordstorage.core.security.SensitiveClipboard
import com.derizhy.passwordstorage.data.prefs.SortModeStore
import com.derizhy.passwordstorage.data.repo.EntryStore
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.components.PinBuffer
import com.derizhy.passwordstorage.ui.lock.LockViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher

/** ReAuth → Warning → Passphrase → Encrypting (KDF + AES-GCM) → Saving (system picker open). */
public enum class ExportStep { ReAuth, Warning, Passphrase, Encrypting, Saving }

public data class ExportUiState(
    val step: ExportStep = ExportStep.ReAuth,
    // Re-authentication (PIN pad)
    val filled: Int = 0,
    val inputEnabled: Boolean = true,
    /** True while the PIN is being checked (Argon2, about a second). */
    val busy: Boolean = false,
    val shakeKey: Int = 0,
    val biometricAvailable: Boolean = false,
    val authMessage: ExportAuthMessage? = null,
    // Passphrase. Held as String because it comes from a TextField (security.md §6: accepted limitation).
    val passphrase: String = "",
    val confirm: String = "",
    /** The fields hold a passphrase from Generate (show it, the copy button and "Write this down"). */
    val generated: Boolean = false,
    val message: ExportMessage? = null,
) {
    val tooShort: Boolean get() = passphrase.length < BackupCrypto.MIN_PASSPHRASE_LENGTH
    val mismatch: Boolean get() = confirm.isNotEmpty() && confirm != passphrase
    val canExport: Boolean get() = step == ExportStep.Passphrase && !tooShort && confirm == passphrase

    override fun toString(): String = "ExportUiState(step=$step, filled=$filled, generated=$generated, message=$message)"
}

public sealed interface ExportAuthMessage {
    public data class WrongPin(val attemptsLeft: Int) : ExportAuthMessage
    public data class LockedOut(val remainingSeconds: Int) : ExportAuthMessage
    public data object KeystoreFailure : ExportAuthMessage
    public data object BiometricFailed : ExportAuthMessage
    public data object BiometricInvalidated : ExportAuthMessage
    public data class BiometricError(val text: String) : ExportAuthMessage
}

public sealed interface ExportMessage {
    public data object NotEnoughMemory : ExportMessage
    public data object Failed : ExportMessage
}

public sealed interface ExportEvent {
    public data class Digit(val digit: Int) : ExportEvent
    public data object Backspace : ExportEvent
    public data object BiometricClicked : ExportEvent
    public data object ContinueFromWarning : ExportEvent
    public data class PassphraseChanged(val value: String) : ExportEvent
    public data class ConfirmChanged(val value: String) : ExportEvent
    public data object Generate : ExportEvent
    public data object CopyGenerated : ExportEvent
    public data object Export : ExportEvent
}

/**
 * v2-features.md §3 export flow. Re-authentication is required even though the vault is unlocked
 * (security.md §6): the PIN is checked by unwrapping the DEK (counted toward the shared lockout),
 * biometrics by unwrapping wrapped_bio and comparing with the held DEK.
 *
 * The file is encrypted BEFORE the save picker opens (the picker backgrounds the app, which locks
 * it): the finished file is parked in [ExportHandoff] and written by the activity when the picker
 * returns. Passphrase fields are cleared as soon as encryption starts.
 */
public class ExportViewModel internal constructor(
    private val lockState: LockStateManager,
    private val lockout: LockoutPolicy,
    private val biometricKeys: BiometricKeys,
    private val entries: EntryStore,
    private val sortModes: SortModeStore,
    private val crypto: BackupCrypto,
    private val generator: PassphraseGenerator,
    private val handoff: ExportHandoff,
    private val clipboard: SensitiveClipboard,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val buffer = PinBuffer()
    private var countdown: Job? = null
    private var vaultUnreadable = false

    private val _state = MutableStateFlow(ExportUiState())
    public val state: StateFlow<ExportUiState> = _state.asStateFlow()

    private val _biometricRequests = Channel<Cipher>(Channel.BUFFERED)

    /** Ciphers to show in BiometricPrompt (CryptoObject). Collected by the Route. */
    public val biometricRequests: Flow<Cipher> = _biometricRequests.receiveAsFlow()

    private val _done = Channel<Unit>(Channel.CONFLATED)

    /** Emits when the file was written (or writing failed) while this screen is still open. */
    public val done: Flow<Unit> = _done.receiveAsFlow()

    init {
        viewModelScope.launch {
            val enabled = biometricKeys.isBiometricEnabled()
            _state.update { it.copy(biometricAvailable = enabled) }
            val lockedOut = lockout.status() is LockoutStatus.LockedOut
            if (lockedOut) startCountdown()
            if (enabled && !lockedOut) requestBiometric()
        }
        viewModelScope.launch {
            handoff.outcome.collect { outcome ->
                if (outcome == null || _state.value.step != ExportStep.Saving) return@collect
                when (outcome) {
                    ExportOutcome.Cancelled -> {
                        handoff.consumeOutcome()
                        _state.update { it.copy(step = ExportStep.Passphrase) }
                    }
                    // Left in the handoff: Settings shows it after this screen closes.
                    is ExportOutcome.Exported, ExportOutcome.Failed -> _done.trySend(Unit)
                }
            }
        }
    }

    public fun onEvent(event: ExportEvent) {
        when (event) {
            is ExportEvent.Digit -> onDigit(event.digit)
            ExportEvent.Backspace -> {
                if (!_state.value.inputEnabled) return
                buffer.backspace()
                _state.update { it.copy(filled = buffer.count) }
            }
            ExportEvent.BiometricClicked -> if (_state.value.step == ExportStep.ReAuth) {
                viewModelScope.launch { requestBiometric() }
            }
            ExportEvent.ContinueFromWarning -> if (_state.value.step == ExportStep.Warning) {
                _state.update { it.copy(step = ExportStep.Passphrase) }
            }
            is ExportEvent.PassphraseChanged -> onPassphraseStep {
                it.copy(passphrase = event.value, generated = false, message = null)
            }
            is ExportEvent.ConfirmChanged -> onPassphraseStep {
                it.copy(confirm = event.value, generated = false, message = null)
            }
            ExportEvent.Generate -> generate()
            ExportEvent.CopyGenerated -> {
                val s = _state.value
                if (s.step == ExportStep.Passphrase && s.generated) clipboard.copySensitive(CLIP_LABEL, s.passphrase)
            }
            ExportEvent.Export -> export()
        }
    }

    public fun onBiometricOutcome(outcome: BiometricOutcome) {
        if (_state.value.step != ExportStep.ReAuth) return
        when (outcome) {
            is BiometricOutcome.Success -> viewModelScope.launch {
                when (lockState.verifyBiometric(outcome.cipher)) {
                    PinCheckResult.Success -> passReAuth()
                    is PinCheckResult.BiometricFailed ->
                        _state.update { it.copy(authMessage = ExportAuthMessage.BiometricFailed) }
                    else -> Unit // VaultLocked: the nav guard is leaving this screen.
                }
            }
            BiometricOutcome.Cancelled -> Unit
            is BiometricOutcome.Error ->
                _state.update { it.copy(authMessage = ExportAuthMessage.BiometricError(outcome.message)) }
        }
    }

    // ---- Re-authentication ---------------------------------------------------------------------------

    private fun onDigit(digit: Int) {
        val s = _state.value
        if (s.step != ExportStep.ReAuth || !s.inputEnabled || s.busy) return
        val full = buffer.append(digit)
        _state.update { it.copy(filled = buffer.count) }
        if (!full) return
        val pin = buffer.take()
        _state.update { it.copy(filled = PinBuffer.PIN_LENGTH, busy = true, inputEnabled = false, authMessage = null) }
        viewModelScope.launch {
            val result = lockState.verifyPin(pin) // wipes pin
            _state.update { it.copy(busy = false, filled = 0) }
            when (result) {
                PinCheckResult.Success -> passReAuth()
                is PinCheckResult.WrongPin -> {
                    _state.update {
                        it.copy(
                            inputEnabled = true,
                            shakeKey = it.shakeKey + 1,
                            authMessage = ExportAuthMessage.WrongPin(LockViewModel.attemptsLeft(result.failedAttempts)),
                        )
                    }
                    if (result.lockoutMillis > 0) startCountdown()
                }
                is PinCheckResult.LockedOut -> startCountdown()
                is PinCheckResult.KeystoreFailure -> {
                    vaultUnreadable = true
                    _state.update { it.copy(inputEnabled = false, authMessage = ExportAuthMessage.KeystoreFailure) }
                }
                PinCheckResult.VaultLocked, is PinCheckResult.BiometricFailed -> _state.update { it.copy(inputEnabled = true) }
            }
        }
    }

    private fun passReAuth() {
        countdown?.cancel()
        buffer.clear()
        _state.update { it.copy(step = ExportStep.Warning, filled = 0, authMessage = null, busy = false) }
    }

    private suspend fun requestBiometric() {
        when (val r = biometricKeys.biometricUnlockCipher()) {
            is BiometricCipherResult.Ready -> _biometricRequests.send(r.cipher)
            BiometricCipherResult.Invalidated ->
                _state.update { it.copy(biometricAvailable = false, authMessage = ExportAuthMessage.BiometricInvalidated) }
            BiometricCipherResult.NotEnabled, is BiometricCipherResult.Unavailable ->
                _state.update { it.copy(biometricAvailable = false) }
        }
    }

    private fun startCountdown() {
        countdown?.cancel()
        countdown = viewModelScope.launch {
            while (true) {
                when (val s = lockout.status()) {
                    LockoutStatus.Open -> {
                        _state.update {
                            it.copy(
                                inputEnabled = !vaultUnreadable,
                                authMessage = it.authMessage.takeUnless { m -> m is ExportAuthMessage.LockedOut },
                            )
                        }
                        return@launch
                    }
                    is LockoutStatus.LockedOut -> {
                        val seconds = ((s.remainingMillis + 999) / 1000).toInt()
                        _state.update { it.copy(inputEnabled = false, authMessage = ExportAuthMessage.LockedOut(seconds)) }
                        val toNextSecond = s.remainingMillis % 1000
                        delay(if (toNextSecond == 0L) 1000 else toNextSecond)
                    }
                }
            }
        }
    }

    // ---- Passphrase and export -------------------------------------------------------------------------

    private inline fun onPassphraseStep(change: (ExportUiState) -> ExportUiState) {
        if (_state.value.step == ExportStep.Passphrase) _state.update(change)
    }

    private fun generate() {
        if (_state.value.step != ExportStep.Passphrase) return
        val chars = generator.generate()
        val text = try {
            String(chars)
        } finally {
            chars.fill('\u0000')
        }
        _state.update { it.copy(passphrase = text, confirm = text, generated = true, message = null) }
    }

    private fun export() {
        val s = _state.value
        if (!s.canExport) return
        val passphrase = s.passphrase.toCharArray()
        // Clear the fields now: the String copies are dropped as early as possible.
        _state.update { it.copy(step = ExportStep.Encrypting, passphrase = "", confirm = "", generated = false, message = null) }
        viewModelScope.launch {
            val result: Encrypted = try {
                withContext(workDispatcher) {
                    val payload = ExportPayloads.build(entries.snapshot(), sortModes.mode.first())
                    val out = ByteArrayOutputStream()
                    crypto.export(payload, passphrase, out) // wipes passphrase
                    Encrypted.File(out.toByteArray(), payload.entries.size)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: KdfMemoryException) {
                Encrypted.Error(ExportMessage.NotEnoughMemory)
            } catch (e: Exception) {
                Encrypted.Error(ExportMessage.Failed)
            } finally {
                passphrase.fill('\u0000')
            }
            when (result) {
                is Encrypted.Error -> _state.update { it.copy(step = ExportStep.Passphrase, message = result.message) }
                is Encrypted.File -> {
                    _state.update { it.copy(step = ExportStep.Saving) }
                    handoff.prepare(result.bytes, result.count, fileName())
                }
            }
        }
    }

    private sealed interface Encrypted {
        class File(val bytes: ByteArray, val count: Int) : Encrypted
        class Error(val message: ExportMessage) : Encrypted
    }

    /** `password-storage-export-YYYYMMDD-HHmm.json` (v2-features.md §3). */
    private fun fileName(): String =
        "password-storage-export-" + FILE_STAMP.withZone(zone).format(Instant.ofEpochMilli(clock())) + ".json"

    override fun onCleared() {
        buffer.clear()
    }

    public companion object {
        private const val CLIP_LABEL = "passphrase"
        private val FILE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

        public fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ExportViewModel(
                    lockState = container.lockStateManager,
                    lockout = container.lockoutPolicy,
                    biometricKeys = container.dekVault,
                    entries = container.entryRepository,
                    sortModes = container.sortModeStore,
                    crypto = container.backupCrypto,
                    generator = container.passphraseGenerator,
                    handoff = container.exportHandoff,
                    clipboard = container.clipboardGuard,
                )
            }
        }
    }
}
