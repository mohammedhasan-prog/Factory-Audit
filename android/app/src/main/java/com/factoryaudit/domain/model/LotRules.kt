package com.factoryaudit.domain.model

import com.factoryaudit.data.local.entity.ClientEntity
import kotlin.math.max

enum class LotRuleViolation {
    NEGATIVE_PROCESSED,
    EXCEEDS_LOTS_SENT,
    NEGATIVE_SENT,
    BELOW_LOTS_PROCESSED,
}

data class LotRuleError(
    val violation: LotRuleViolation,
    val message: String,
)

sealed interface LotUpdateResult {
    data class Success(
        val client: ClientEntity,
        val changed: Boolean = true,
    ) : LotUpdateResult

    data class Unauthorized(
        val message: String = "Admin login is required to update lots.",
    ) : LotUpdateResult

    data class NotFound(
        val message: String = "Client record could not be found.",
    ) : LotUpdateResult

    data class RuleViolation(
        val violation: LotRuleViolation,
        val message: String,
    ) : LotUpdateResult
}

/**
 * Pure domain rules governing factory lot counts, pending calculation, progress,
 * and client status derivation.
 *
 * Invariants:
 * - 0 <= lotsProcessed <= lotsSent always
 * - lotsSent >= lotsProcessed (and lotsSent >= 0)
 * - Status:
 *   - NOT_STARTED when lotsProcessed == 0
 *   - COMPLETED when lotsSent > 0 && lotsProcessed == lotsSent
 *   - IN_PROGRESS otherwise
 */
object LotRules {

    fun validateLotsProcessed(newValue: Int, currentLotsSent: Int): LotRuleError? = when {
        newValue < 0 -> LotRuleError(
            violation = LotRuleViolation.NEGATIVE_PROCESSED,
            message = "Processed lots cannot be negative.",
        )
        newValue > currentLotsSent -> LotRuleError(
            violation = LotRuleViolation.EXCEEDS_LOTS_SENT,
            message = "Processed lots cannot exceed lots sent ($currentLotsSent).",
        )
        else -> null
    }

    fun validateLotsSent(newValue: Int, currentLotsProcessed: Int): LotRuleError? = when {
        newValue < 0 -> LotRuleError(
            violation = LotRuleViolation.NEGATIVE_SENT,
            message = "Lots sent cannot be negative.",
        )
        newValue < currentLotsProcessed -> LotRuleError(
            violation = LotRuleViolation.BELOW_LOTS_PROCESSED,
            message = "Lots sent cannot be less than processed lots ($currentLotsProcessed).",
        )
        else -> null
    }

    fun computeStatus(lotsSent: Int, lotsProcessed: Int): ClientStatus = when {
        lotsProcessed <= 0 -> ClientStatus.NOT_STARTED
        lotsSent > 0 && lotsProcessed >= lotsSent -> ClientStatus.COMPLETED
        else -> ClientStatus.IN_PROGRESS
    }

    fun computePending(lotsSent: Int, lotsProcessed: Int): Int =
        max(0, lotsSent - lotsProcessed)

    fun computeProgress(lotsSent: Int, lotsProcessed: Int): Float =
        if (lotsSent <= 0) {
            0f
        } else {
            (lotsProcessed.toFloat() / lotsSent.toFloat()).coerceIn(0f, 1f)
        }
}
