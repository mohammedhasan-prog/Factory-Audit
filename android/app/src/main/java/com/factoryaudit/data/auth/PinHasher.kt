package com.factoryaudit.data.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class SaltedPinHash(
    val saltBase64: String,
    val hashBase64: String,
    val iterations: Int = DEFAULT_ITERATIONS,
) {
    companion object {
        const val DEFAULT_ITERATIONS = 120_000
    }
}

object PinHasher {
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 6

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val SALT_BYTES = 16
    private const val HASH_BITS = 256
    private val PIN_REGEX = Regex("^\\d{$MIN_PIN_LENGTH,$MAX_PIN_LENGTH}$")
    private val secureRandom = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean = PIN_REGEX.matches(pin)

    fun hashPin(
        pin: String,
        iterations: Int = SaltedPinHash.DEFAULT_ITERATIONS,
    ): SaltedPinHash {
        require(isValidPinFormat(pin)) { "PIN must be 4 to 6 numeric digits." }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val derived = derive(pin, salt, iterations)
        return SaltedPinHash(
            saltBase64 = Base64.getEncoder().encodeToString(salt),
            hashBase64 = Base64.getEncoder().encodeToString(derived),
            iterations = iterations,
        )
    }

    fun verifyPin(pin: String, stored: SaltedPinHash): Boolean {
        if (!isValidPinFormat(pin)) return false
        return try {
            val salt = Base64.getDecoder().decode(stored.saltBase64)
            val expectedHash = Base64.getDecoder().decode(stored.hashBase64)
            val actualHash = derive(pin, salt, stored.iterations)
            MessageDigest.isEqual(actualHash, expectedHash)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }
}
