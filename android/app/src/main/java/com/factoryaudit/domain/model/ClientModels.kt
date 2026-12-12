package com.factoryaudit.domain.model

import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity

enum class ClientSort {
    NAME_ASC,
    NEWEST_FIRST,
    MOST_PENDING_FIRST,
}

enum class ClientStatus {
    NOT_STARTED,
    IN_PROGRESS,
    COMPLETED,
}

data class ClientSummary(
    val totalClients: Int = 0,
    val totalLotsSent: Int = 0,
    val totalLotsProcessed: Int = 0,
    val totalLotsPending: Int = 0,
)

data class QualityLotDraft(
    val qualityName: String,
    val lotsSentInput: String,
    val lrNumber: String = "",
)

data class QualityLotRowError(
    val qualityNameError: String? = null,
    val lotsSentError: String? = null,
) {
    val hasError: Boolean get() = qualityNameError != null || lotsSentError != null
}

data class ClientValidationErrors(
    val firmNameError: String? = null,
    val personNameError: String? = null,
    val lotsSentError: String? = null,
    val duplicateError: String? = null,
    val qualitiesGeneralError: String? = null,
    val qualityRowErrors: Map<Int, QualityLotRowError> = emptyMap(),
) {
    val hasErrors: Boolean
        get() = firmNameError != null ||
            personNameError != null ||
            lotsSentError != null ||
            duplicateError != null ||
            qualitiesGeneralError != null ||
            qualityRowErrors.values.any { it.hasError }
}

sealed interface ClientMutationResult<out T> {
    data class Success<T>(val value: T) : ClientMutationResult<T>
    data class Unauthorized(val message: String = "Admin login is required for this action.") :
        ClientMutationResult<Nothing>
    data class NotFound(val message: String = "Client record not found.") :
        ClientMutationResult<Nothing>
    data class ValidationFailed(val errors: ClientValidationErrors) :
        ClientMutationResult<Nothing>
}

val ClientEntity.pendingLots: Int
    get() = LotRules.computePending(lotsSent = lotsSent, lotsProcessed = lotsProcessed)

val ClientEntity.progressFraction: Float
    get() = LotRules.computeProgress(lotsSent = lotsSent, lotsProcessed = lotsProcessed)

val ClientEntity.derivedStatus: ClientStatus
    get() = LotRules.computeStatus(lotsSent = lotsSent, lotsProcessed = lotsProcessed)

val ClientQualityLotEntity.pendingLots: Int
    get() = LotRules.computePending(lotsSent = lotsSent, lotsProcessed = lotsProcessed)

val ClientQualityLotEntity.progressFraction: Float
    get() = LotRules.computeProgress(lotsSent = lotsSent, lotsProcessed = lotsProcessed)

val ClientQualityLotEntity.derivedStatus: ClientStatus
    get() = LotRules.computeStatus(lotsSent = lotsSent, lotsProcessed = lotsProcessed)
