package com.factoryaudit.domain.model

import com.factoryaudit.data.local.entity.ClientEntity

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

data class ClientValidationErrors(
    val firmNameError: String? = null,
    val personNameError: String? = null,
    val lotsSentError: String? = null,
    val duplicateError: String? = null,
) {
    val hasErrors: Boolean
        get() = firmNameError != null ||
            personNameError != null ||
            lotsSentError != null ||
            duplicateError != null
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
