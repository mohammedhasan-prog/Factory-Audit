package com.factoryaudit.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.auth.ChangePinResult
import com.factoryaudit.data.auth.PinHasher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.ceil

enum class ChangePinStep {
    ENTER_CURRENT,
    ENTER_NEW,
    CONFIRM_NEW,
}

data class ChangePinUiState(
    val step: ChangePinStep = ChangePinStep.ENTER_CURRENT,
    val currentInput: String = "",
    val errorMessage: String? = null,
    val lockoutRemainingSeconds: Int = 0,
    val unauthorized: Boolean = false,
    val isSuccess: Boolean = false,
) {
    val isLockedOut: Boolean get() = lockoutRemainingSeconds > 0
    val canSubmit: Boolean
        get() = !unauthorized && !isLockedOut && PinHasher.isValidPinFormat(currentInput)
}

@HiltViewModel
class ChangePinViewModel @Inject constructor(
    private val adminAuthRepository: AdminAuthRepository,
) : ViewModel() {

    private var capturedCurrentPin: String = ""
    private var capturedNewPin: String = ""
    private var lockoutTickerJob: Job? = null

    private val _uiState = MutableStateFlow(
        ChangePinUiState(
            unauthorized = !adminAuthRepository.isAdmin.value,
            lockoutRemainingSeconds = millisToSeconds(adminAuthRepository.getLockoutRemainingMillis()),
        ),
    )
    val uiState: StateFlow<ChangePinUiState> = _uiState.asStateFlow()

    init {
        val remaining = adminAuthRepository.getLockoutRemainingMillis()
        if (remaining > 0L) {
            startLockoutCountdown(remaining)
        }
    }

    fun onDigitPressed(digit: Char) {
        if (!digit.isDigit()) return
        val state = _uiState.value
        if (state.unauthorized || state.isLockedOut || state.currentInput.length >= PinHasher.MAX_PIN_LENGTH) {
            return
        }
        _uiState.update {
            it.copy(
                currentInput = it.currentInput + digit,
                errorMessage = null,
            )
        }
    }

    fun onBackspace() {
        val state = _uiState.value
        if (state.unauthorized || state.isLockedOut || state.currentInput.isEmpty()) return
        _uiState.update {
            it.copy(
                currentInput = it.currentInput.dropLast(1),
                errorMessage = null,
            )
        }
    }

    fun onClear() {
        val state = _uiState.value
        if (state.unauthorized || state.isLockedOut) return
        _uiState.update { it.copy(currentInput = "", errorMessage = null) }
    }

    fun onSubmit() {
        val state = _uiState.value
        if (state.unauthorized || state.isLockedOut) return

        val input = state.currentInput
        if (!PinHasher.isValidPinFormat(input)) {
            _uiState.update {
                it.copy(errorMessage = "PIN must be ${PinHasher.MIN_PIN_LENGTH}–${PinHasher.MAX_PIN_LENGTH} digits.")
            }
            return
        }

        when (state.step) {
            ChangePinStep.ENTER_CURRENT -> {
                capturedCurrentPin = input
                _uiState.update {
                    it.copy(
                        step = ChangePinStep.ENTER_NEW,
                        currentInput = "",
                        errorMessage = null,
                    )
                }
            }
            ChangePinStep.ENTER_NEW -> {
                if (input == capturedCurrentPin) {
                    _uiState.update {
                        it.copy(
                            currentInput = "",
                            errorMessage = "New PIN must be different from your current PIN.",
                        )
                    }
                    return
                }
                capturedNewPin = input
                _uiState.update {
                    it.copy(
                        step = ChangePinStep.CONFIRM_NEW,
                        currentInput = "",
                        errorMessage = null,
                    )
                }
            }
            ChangePinStep.CONFIRM_NEW -> {
                when (
                    val result = adminAuthRepository.changePin(
                        currentPin = capturedCurrentPin,
                        newPin = capturedNewPin,
                        confirmNewPin = input,
                    )
                ) {
                    ChangePinResult.Success -> {
                        capturedCurrentPin = ""
                        capturedNewPin = ""
                        _uiState.update {
                            it.copy(
                                currentInput = "",
                                errorMessage = null,
                                isSuccess = true,
                            )
                        }
                    }
                    ChangePinResult.Unauthorized -> {
                        _uiState.update {
                            it.copy(
                                unauthorized = true,
                                currentInput = "",
                                errorMessage = "Admin login is required to change PIN.",
                            )
                        }
                    }
                    ChangePinResult.PinNotConfigured -> {
                        _uiState.update {
                            it.copy(
                                step = ChangePinStep.ENTER_CURRENT,
                                currentInput = "",
                                errorMessage = "No admin PIN is currently configured.",
                            )
                        }
                    }
                    is ChangePinResult.InvalidCurrentPin -> {
                        capturedCurrentPin = ""
                        capturedNewPin = ""
                        _uiState.update {
                            it.copy(
                                step = ChangePinStep.ENTER_CURRENT,
                                currentInput = "",
                                errorMessage = "Current PIN is incorrect. ${result.attemptsRemaining} attempt(s) left.",
                            )
                        }
                    }
                    is ChangePinResult.LockedOut -> {
                        capturedCurrentPin = ""
                        capturedNewPin = ""
                        _uiState.update {
                            it.copy(
                                step = ChangePinStep.ENTER_CURRENT,
                                currentInput = "",
                                errorMessage = "Too many wrong PIN attempts. Locked out.",
                                lockoutRemainingSeconds = millisToSeconds(result.remainingMillis),
                            )
                        }
                        startLockoutCountdown(result.remainingMillis)
                    }
                    ChangePinResult.InvalidNewPinFormat -> {
                        capturedNewPin = ""
                        _uiState.update {
                            it.copy(
                                step = ChangePinStep.ENTER_NEW,
                                currentInput = "",
                                errorMessage = "New PIN must be 4–6 digits.",
                            )
                        }
                    }
                    ChangePinResult.Mismatch -> {
                        capturedNewPin = ""
                        _uiState.update {
                            it.copy(
                                step = ChangePinStep.ENTER_NEW,
                                currentInput = "",
                                errorMessage = "New PIN confirmation did not match. Enter new PIN again.",
                            )
                        }
                    }
                }
            }
        }
    }

    private fun startLockoutCountdown(initialMillis: Long) {
        lockoutTickerJob?.cancel()
        lockoutTickerJob = viewModelScope.launch {
            var remaining = initialMillis
            while (remaining > 0L) {
                _uiState.update { it.copy(lockoutRemainingSeconds = millisToSeconds(remaining)) }
                delay(1_000L)
                remaining = adminAuthRepository.getLockoutRemainingMillis()
            }
            _uiState.update { it.copy(lockoutRemainingSeconds = 0, errorMessage = null) }
        }
    }

    override fun onCleared() {
        lockoutTickerJob?.cancel()
        super.onCleared()
    }

    private fun millisToSeconds(millis: Long): Int =
        if (millis <= 0L) 0 else ceil(millis / 1000.0).toInt()
}
