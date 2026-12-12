package com.factoryaudit.data.auth

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

sealed interface SetPinResult {
    data object Success : SetPinResult
    data object InvalidFormat : SetPinResult
    data object Mismatch : SetPinResult
}

sealed interface VerifyPinResult {
    data object Success : VerifyPinResult
    data object PinNotConfigured : VerifyPinResult
    data class InvalidPin(val attemptsRemaining: Int) : VerifyPinResult
    data class LockedOut(val remainingMillis: Long) : VerifyPinResult
}

sealed interface ChangePinResult {
    data object Success : ChangePinResult
    data object Unauthorized : ChangePinResult
    data object PinNotConfigured : ChangePinResult
    data class InvalidCurrentPin(val attemptsRemaining: Int) : ChangePinResult
    data class LockedOut(val remainingMillis: Long) : ChangePinResult
    data object InvalidNewPinFormat : ChangePinResult
    data object Mismatch : ChangePinResult
}

interface AdminAuthRepository {
    /** In-memory session state; always starts false on app restart. */
    val isAdmin: StateFlow<Boolean>

    fun isPinSet(): Boolean
    fun getLockoutRemainingMillis(): Long
    fun setPin(pin: String, confirmPin: String): SetPinResult
    fun verifyPin(pin: String): VerifyPinResult
    fun changePin(currentPin: String, newPin: String, confirmNewPin: String): ChangePinResult
    fun logout()
}

@Singleton
class EncryptedAdminAuthRepository @Inject constructor(
    @Named("encrypted_admin_prefs")
    private val encryptedPrefs: SharedPreferences,
    private val clock: () -> Long,
) : AdminAuthRepository {

    // Strictly in-memory session state: resets to false on app process restart.
    private val _isAdmin = MutableStateFlow(false)
    override val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

    override fun isPinSet(): Boolean {
        val salt = encryptedPrefs.getString(KEY_PIN_SALT, null)
        val hash = encryptedPrefs.getString(KEY_PIN_HASH, null)
        return !salt.isNullOrBlank() && !hash.isNullOrBlank()
    }

    override fun getLockoutRemainingMillis(): Long {
        val lockedUntil = encryptedPrefs.getLong(KEY_LOCKED_UNTIL, 0L)
        val remaining = lockedUntil - clock()
        return if (remaining > 0L) remaining else 0L
    }

    override fun setPin(pin: String, confirmPin: String): SetPinResult {
        if (!PinHasher.isValidPinFormat(pin)) {
            return SetPinResult.InvalidFormat
        }
        if (pin != confirmPin) {
            return SetPinResult.Mismatch
        }

        val salted = PinHasher.hashPin(pin)
        encryptedPrefs.edit()
            .putString(KEY_PIN_SALT, salted.saltBase64)
            .putString(KEY_PIN_HASH, salted.hashBase64)
            .putInt(KEY_PIN_ITERATIONS, salted.iterations)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKED_UNTIL, 0L)
            .apply()

        _isAdmin.value = true
        return SetPinResult.Success
    }

    override fun verifyPin(pin: String): VerifyPinResult {
        val salt = encryptedPrefs.getString(KEY_PIN_SALT, null)
        val hash = encryptedPrefs.getString(KEY_PIN_HASH, null)
        if (salt.isNullOrBlank() || hash.isNullOrBlank()) {
            return VerifyPinResult.PinNotConfigured
        }

        val now = clock()
        val lockedUntil = encryptedPrefs.getLong(KEY_LOCKED_UNTIL, 0L)
        if (lockedUntil > now) {
            return VerifyPinResult.LockedOut(remainingMillis = lockedUntil - now)
        }

        // If a previous lockout has expired, reset the attempt counter before evaluating.
        val previousAttempts = if (lockedUntil in 1L..now) {
            0
        } else {
            encryptedPrefs.getInt(KEY_FAILED_ATTEMPTS, 0)
        }

        val iterations = encryptedPrefs.getInt(
            KEY_PIN_ITERATIONS,
            SaltedPinHash.DEFAULT_ITERATIONS,
        )
        val stored = SaltedPinHash(
            saltBase64 = salt,
            hashBase64 = hash,
            iterations = iterations,
        )

        return if (PinHasher.verifyPin(pin, stored)) {
            encryptedPrefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKED_UNTIL, 0L)
                .apply()
            _isAdmin.value = true
            VerifyPinResult.Success
        } else {
            val nextAttempts = previousAttempts + 1
            if (nextAttempts >= MAX_FAILED_ATTEMPTS) {
                encryptedPrefs.edit()
                    .putInt(KEY_FAILED_ATTEMPTS, nextAttempts)
                    .putLong(KEY_LOCKED_UNTIL, now + LOCKOUT_DURATION_MS)
                    .apply()
                VerifyPinResult.LockedOut(remainingMillis = LOCKOUT_DURATION_MS)
            } else {
                encryptedPrefs.edit()
                    .putInt(KEY_FAILED_ATTEMPTS, nextAttempts)
                    .putLong(KEY_LOCKED_UNTIL, 0L)
                    .apply()
                VerifyPinResult.InvalidPin(attemptsRemaining = MAX_FAILED_ATTEMPTS - nextAttempts)
            }
        }
    }

    override fun changePin(
        currentPin: String,
        newPin: String,
        confirmNewPin: String,
    ): ChangePinResult {
        if (!_isAdmin.value) {
            return ChangePinResult.Unauthorized
        }
        if (!PinHasher.isValidPinFormat(newPin)) {
            return ChangePinResult.InvalidNewPinFormat
        }
        if (newPin != confirmNewPin) {
            return ChangePinResult.Mismatch
        }

        return when (val verified = verifyPin(currentPin)) {
            VerifyPinResult.PinNotConfigured -> ChangePinResult.PinNotConfigured
            is VerifyPinResult.InvalidPin -> ChangePinResult.InvalidCurrentPin(verified.attemptsRemaining)
            is VerifyPinResult.LockedOut -> ChangePinResult.LockedOut(verified.remainingMillis)
            VerifyPinResult.Success -> {
                val salted = PinHasher.hashPin(newPin)
                encryptedPrefs.edit()
                    .putString(KEY_PIN_SALT, salted.saltBase64)
                    .putString(KEY_PIN_HASH, salted.hashBase64)
                    .putInt(KEY_PIN_ITERATIONS, salted.iterations)
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCKED_UNTIL, 0L)
                    .apply()
                ChangePinResult.Success
            }
        }
    }

    override fun logout() {
        _isAdmin.value = false
    }

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 30_000L

        private const val KEY_PIN_SALT = "admin_pin_salt"
        private const val KEY_PIN_HASH = "admin_pin_hash"
        private const val KEY_PIN_ITERATIONS = "admin_pin_iterations"
        private const val KEY_FAILED_ATTEMPTS = "admin_failed_attempts"
        private const val KEY_LOCKED_UNTIL = "admin_locked_until"
    }
}
