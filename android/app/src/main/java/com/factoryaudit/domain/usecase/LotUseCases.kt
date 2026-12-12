package com.factoryaudit.domain.usecase

import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.repository.AuditRepository
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.LotUpdateResult
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * Sets a client's lotsProcessed to an exact value, enforcing domain rules and
 * recording a LOTS_PROCESSED_CHANGED audit row in a single Room transaction.
 */
class SetLotsProcessed @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to update processed lots.")
        }
        return clientRepository.setLotsProcessed(
            clientId = clientId,
            newValue = newValue,
            note = note,
        )
    }
}

/**
 * Adjusts a client's lotsProcessed by [delta] using the fresh DB value inside a single
 * Room transaction so concurrent updates never overwrite each other with stale UI state.
 */
class AdjustLotsProcessed @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        delta: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to adjust processed lots.")
        }
        return clientRepository.adjustLotsProcessed(
            clientId = clientId,
            delta = delta,
            note = note,
        )
    }
}

/**
 * Sets a client's lotsSent to an exact value, enforcing lotsSent >= lotsProcessed and
 * recording a LOTS_SENT_CHANGED audit row in a single Room transaction.
 */
class SetLotsSent @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to update lots sent.")
        }
        return clientRepository.setLotsSent(
            clientId = clientId,
            newValue = newValue,
            note = note,
        )
    }
}

/**
 * Observes the most recent audit log entries for a client (default: last 10).
 */
class ObserveRecentClientLogs @Inject constructor(
    private val auditRepository: AuditRepository,
) {
    operator fun invoke(clientId: String, limit: Int = 10): Flow<List<AuditLogEntity>> =
        auditRepository.observeRecentLogsForClient(clientId = clientId, limit = limit)
}
