package com.factoryaudit.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.auth.SetPinResult
import com.factoryaudit.data.auth.VerifyPinResult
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

enum class AdminLoginMode {
    SET_PIN,
    CONFIRM_PIN,
    ENTER_PIN,
}

data class AdminLoginUiState(
    val mode: AdminLoginMode = AdminLoginMode.ENTER_PIN,
    val enteredPin: String = "",
    val firstPinForConfirmation: String = "",
    val errorMessage: String? = null,
    val lockoutSecondsRemaining: Int = 0,
    val authenticated: Boolean = false,
) {
    val isLockedOut: Boolean get() = lockoutSecondsRemaining > 0 && mode == AdminLoginMode.ENTER_PIN
    val canSubmit: Boolean get() = enteredPin.length in 4..6 && !isLockedOut
}

@HiltViewModel
class AdminLoginViewModel @Inject constructor(
    private val authRepository: AdminAuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<AdminLoginUiState> = _uiState.asStateFlow()

    private var lockoutTickerJob: Job? = null

    init {
        val remainingMs = authRepository.getLockoutRemainingMillis()
        if (remainingMs > 0L) {
            startLockoutCountdown()
        }
    }

    private fun initialState(): AdminLoginUiState {
        val mode = if (authRepository.isPinSet()) {
            AdminLoginMode.ENTER_PIN
        } else {
            AdminLoginMode.SET_PIN
        }
        val remainingSecs = ceil(authRepository.getLockoutRemainingMillis() / 1000.0).toInt()
        return AdminLoginUiState(
            mode = mode,
            lockoutSecondsRemaining = remainingSecs,
        )
    }

    fun onDigitPressed(digit: Char) {
        if (!digit.isDigit()) return
        _uiState.update { state ->
            if (state.isLockedOut || state.enteredPin.length >= 6) return@update state
            state.copy(enteredPin = state.enteredPin + digit, errorMessage = null)
        }
    }

    fun onBackspacePressed() {
        _uiState.update { state ->
            if (state.isLockedOut || state.enteredPin.isEmpty()) return@update state
            state.copy(enteredPin = state.enteredPin.dropLast(1), errorMessage = null)
        }
    }

    fun onClearPressed() {
        _uiState.update { state ->
            if (state.isLockedOut) return@update state
            state.copy(enteredPin = "", errorMessage = null)
        }
    }

    fun onResetSetupStep() {
        _uiState.update {
            it.copy(
                mode = AdminLoginMode.SET_PIN,
                enteredPin = "",
                firstPinForConfirmation = "",
                errorMessage = null,
            )
        }
    }

    fun onSubmit() {
        val state = _uiState.value
        if (!state.canSubmit) return

        when (state.mode) {
            AdminLoginMode.SET_PIN -> {
                _uiState.update {
                    it.copy(
                        mode = AdminLoginMode.CONFIRM_PIN,
                        firstPinForConfirmation = state.enteredPin,
                        enteredPin = "",
                        errorMessage = null,
                    )
                }
            }

            AdminLoginMode.CONFIRM_PIN -> {
                when (authRepository.setPin(state.firstPinForConfirmation, state.enteredPin)) {
                    SetPinResult.Success -> {
                        _uiState.update {
                            it.copy(
                                enteredPin = "",
                                firstPinForConfirmation = "",
                                errorMessage = null,
                                authenticated = true,
                            )
                        }
                    }

                    SetPinResult.Mismatch -> {
                        _uiState.update {
                            it.copy(
                                mode = AdminLoginMode.SET_PIN,
                                enteredPin = "",
                                firstPinForConfirmation = "",
                                errorMessage = "PINs do not match. Please try again.",
                            )
                        }
                    }

                    SetPinResult.InvalidFormat -> {
                        _uiState.update {
                            it.copy(
                                mode = AdminLoginMode.SET_PIN,
                                enteredPin = "",
                                firstPinForConfirmation = "",
                                errorMessage = "PIN must be 4 to 6 numeric digits.",
                            )
                        }
                    }
                }
            }

            AdminLoginMode.ENTER_PIN -> {
                when (val result = authRepository.verifyPin(state.enteredPin)) {
                    VerifyPinResult.Success -> {
                        _uiState.update {
                            it.copy(
                                enteredPin = "",
                                errorMessage = null,
                                lockoutSecondsRemaining = 0,
                                authenticated = true,
                            )
                        }
                    }

                    is VerifyPinResult.InvalidPin -> {
                        val suffix = if (result.attemptsRemaining == 1) "attempt" else "attempts"
                        _uiState.update {
                            it.copy(
                                enteredPin = "",
                                errorMessage = "Incorrect PIN. ${result.attemptsRemaining} $suffix remaining.",
                            )
                        }
                    }

                    is VerifyPinResult.LockedOut -> {
                        val secs = ceil(result.remainingMillis / 1000.0).toInt()
                        _uiState.update {
                            it.copy(
                                enteredPin = "",
                                lockoutSecondsRemaining = secs,
                                errorMessage = "Too many failed attempts. Locked for $secs seconds.",
                            )
                        }
                        startLockoutCountdown()
                    }

                    VerifyPinResult.PinNotConfigured -> {
                        _uiState.update {
                            it.copy(
                                mode = AdminLoginMode.SET_PIN,
                                enteredPin = "",
                                errorMessage = null,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun startLockoutCountdown() {
        lockoutTickerJob?.cancel()
        lockoutTickerJob = viewModelScope.launch {
            while (true) {
                val remainingMs = authRepository.getLockoutRemainingMillis()
                val remainingSecs = ceil(remainingMs / 1000.0).toInt()
                _uiState.update { it.copy(lockoutSecondsRemaining = remainingSecs) }
                if (remainingSecs <= 0) {
                    _uiState.update { it.copy(errorMessage = null) }
                    break
                }
                delay(250L)
            }
        }
    }
}
