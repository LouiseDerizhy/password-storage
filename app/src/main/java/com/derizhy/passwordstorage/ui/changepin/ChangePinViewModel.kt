package com.derizhy.passwordstorage.ui.changepin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.core.security.LockStateManager
import com.derizhy.passwordstorage.core.security.LockoutPolicy
import com.derizhy.passwordstorage.core.security.LockoutStatus
import com.derizhy.passwordstorage.core.security.PinCheckResult
import com.derizhy.passwordstorage.domain.WeakPinValidator
import com.derizhy.passwordstorage.ui.components.PinBuffer
import com.derizhy.passwordstorage.ui.lock.LockViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

public enum class ChangePinStep { Current, New, Confirm, Saving }

public data class ChangePinUiState(
    val step: ChangePinStep = ChangePinStep.Current,
    val filled: Int = 0,
    val inputEnabled: Boolean = true,
    /** True while the current PIN is being checked (Argon2, about a second). */
    val busy: Boolean = false,
    val shakeKey: Int = 0,
    val message: ChangePinMessage? = null,
)

public sealed interface ChangePinMessage {
    public data class WrongPin(val attemptsLeft: Int) : ChangePinMessage
    public data class LockedOut(val remainingSeconds: Int) : ChangePinMessage
    public data object TooEasy : ChangePinMessage
    public data object SameAsCurrent : ChangePinMessage
    public data object Mismatch : ChangePinMessage
    public data object Failed : ChangePinMessage
    public data object KeystoreFailure : ChangePinMessage
}

public sealed interface ChangePinEvent {
    public data class Digit(val digit: Int) : ChangePinEvent
    public data object Backspace : ChangePinEvent
    public data object Back : ChangePinEvent
}

/**
 * v2-features.md §1: current PIN → new PIN → confirm. The current PIN is checked as soon as it is
 * entered (counted toward the lock-screen lockout), and held as a CharArray until the change is
 * saved. Every PIN copy is wiped on every path, including [onCleared].
 */
public class ChangePinViewModel internal constructor(
    private val lockState: LockStateManager,
    private val lockout: LockoutPolicy,
) : ViewModel() {

    private val buffer = PinBuffer()
    private var currentPin: CharArray? = null
    private var newPin: CharArray? = null
    private var countdown: Job? = null
    private var vaultUnreadable = false

    private val _state = MutableStateFlow(ChangePinUiState())
    public val state: StateFlow<ChangePinUiState> = _state.asStateFlow()

    private val _done = Channel<Unit>(Channel.CONFLATED)

    /** Emits once after the PIN was changed; the route returns to Settings and shows "PIN changed". */
    public val done: Flow<Unit> = _done.receiveAsFlow()

    init {
        viewModelScope.launch {
            if (lockout.status() is LockoutStatus.LockedOut) startCountdown()
        }
    }

    public fun onEvent(event: ChangePinEvent) {
        when (event) {
            is ChangePinEvent.Digit -> onDigit(event.digit)
            ChangePinEvent.Backspace -> {
                if (!_state.value.inputEnabled) return
                buffer.backspace()
                _state.update { it.copy(filled = buffer.count) }
            }
            ChangePinEvent.Back -> if (_state.value.step == ChangePinStep.Confirm) backToNew(message = null, shake = false)
        }
    }

    private fun onDigit(digit: Int) {
        val s = _state.value
        if (!s.inputEnabled || s.busy || s.step == ChangePinStep.Saving) return
        val full = buffer.append(digit)
        _state.update { it.copy(filled = buffer.count) }
        if (!full) return
        val pin = buffer.take()
        when (s.step) {
            ChangePinStep.Current -> checkCurrent(pin)
            ChangePinStep.New -> acceptNew(pin)
            ChangePinStep.Confirm -> confirm(pin)
            ChangePinStep.Saving -> pin.fill('\u0000')
        }
    }

    private fun checkCurrent(pin: CharArray) {
        _state.update { it.copy(filled = PinBuffer.PIN_LENGTH, busy = true, inputEnabled = false, message = null) }
        viewModelScope.launch {
            val result = try {
                lockState.verifyPin(pin.copyOf()) // the copy is wiped by verifyPin
            } catch (e: CancellationException) {
                pin.fill('\u0000')
                throw e
            }
            _state.update { it.copy(busy = false, filled = 0) }
            if (result == PinCheckResult.Success) {
                currentPin = pin
                _state.update { it.copy(step = ChangePinStep.New, inputEnabled = true) }
            } else {
                pin.fill('\u0000')
                handleFailure(result)
            }
        }
    }

    private fun acceptNew(pin: CharArray) {
        val current = checkNotNull(currentPin)
        val problem = when {
            WeakPinValidator.isWeak(pin) -> ChangePinMessage.TooEasy
            pin.contentEquals(current) -> ChangePinMessage.SameAsCurrent
            else -> null
        }
        if (problem != null) {
            pin.fill('\u0000')
            _state.update { it.copy(filled = 0, shakeKey = it.shakeKey + 1, message = problem) }
            return
        }
        newPin = pin
        _state.update { it.copy(step = ChangePinStep.Confirm, filled = 0, message = null) }
    }

    private fun confirm(pin: CharArray) {
        val first = checkNotNull(newPin)
        val match = first.contentEquals(pin)
        pin.fill('\u0000')
        if (!match) {
            backToNew(ChangePinMessage.Mismatch, shake = true)
            return
        }
        val current = checkNotNull(currentPin)
        currentPin = null
        newPin = null
        _state.update { it.copy(step = ChangePinStep.Saving, filled = 0, inputEnabled = false, message = null) }
        viewModelScope.launch {
            val result = try {
                lockState.changePin(current, first) // wipes both
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keystore/DataStore failure before commit: the old PIN still works.
                restart(ChangePinMessage.Failed)
                return@launch
            }
            if (result == PinCheckResult.Success) {
                _done.trySend(Unit)
            } else {
                restart(message = null)
                handleFailure(result)
            }
        }
    }

    private fun handleFailure(result: PinCheckResult) {
        when (result) {
            is PinCheckResult.WrongPin -> {
                _state.update {
                    it.copy(
                        inputEnabled = true,
                        shakeKey = it.shakeKey + 1,
                        message = ChangePinMessage.WrongPin(LockViewModel.attemptsLeft(result.failedAttempts)),
                    )
                }
                if (result.lockoutMillis > 0) startCountdown()
            }
            is PinCheckResult.LockedOut -> startCountdown()
            is PinCheckResult.KeystoreFailure -> {
                vaultUnreadable = true
                _state.update { it.copy(inputEnabled = false, message = ChangePinMessage.KeystoreFailure) }
            }
            PinCheckResult.VaultLocked -> Unit // The nav guard is leaving this screen.
            is PinCheckResult.BiometricFailed -> Unit // Change PIN never uses biometrics.
            PinCheckResult.Success -> Unit
        }
    }

    private fun backToNew(message: ChangePinMessage?, shake: Boolean) {
        newPin?.fill('\u0000')
        newPin = null
        buffer.clear()
        _state.update {
            it.copy(
                step = ChangePinStep.New,
                filled = 0,
                message = message,
                shakeKey = if (shake) it.shakeKey + 1 else it.shakeKey,
            )
        }
    }

    /** Back to step 1, forgetting every PIN entered so far. */
    private fun restart(message: ChangePinMessage?) {
        wipeAll()
        _state.update {
            it.copy(step = ChangePinStep.Current, filled = 0, inputEnabled = !vaultUnreadable, busy = false, message = message)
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
                                message = it.message.takeUnless { m -> m is ChangePinMessage.LockedOut },
                            )
                        }
                        return@launch
                    }
                    is LockoutStatus.LockedOut -> {
                        val seconds = ((s.remainingMillis + 999) / 1000).toInt()
                        _state.update { it.copy(inputEnabled = false, message = ChangePinMessage.LockedOut(seconds)) }
                        val toNextSecond = s.remainingMillis % 1000
                        delay(if (toNextSecond == 0L) 1000 else toNextSecond)
                    }
                }
            }
        }
    }

    private fun wipeAll() {
        buffer.clear()
        currentPin?.fill('\u0000')
        currentPin = null
        newPin?.fill('\u0000')
        newPin = null
    }

    override fun onCleared() {
        wipeAll()
    }

    public companion object {
        public fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChangePinViewModel(container.lockStateManager, container.lockoutPolicy) }
        }
    }
}
