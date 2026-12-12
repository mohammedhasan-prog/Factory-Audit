package com.factoryaudit.domain.usecase

import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity
import com.factoryaudit.data.repository.AuditRepository
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.LotUpdateResult
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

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

class SetQualityLotsProcessed @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to update processed lots.")
        }
        return clientRepository.setQualityLotsProcessed(
            clientId = clientId,
            qualityLotId = qualityLotId,
            newValue = newValue,
            note = note,
        )
    }
}

class AdjustQualityLotsProcessed @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        qualityLotId: String,
        delta: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to adjust processed lots.")
        }
        return clientRepository.adjustQualityLotsProcessed(
            clientId = clientId,
            qualityLotId = qualityLotId,
            delta = delta,
            note = note,
        )
    }
}

class SetQualityLotsSent @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to update lots sent.")
        }
        return clientRepository.setQualityLotsSent(
            clientId = clientId,
            qualityLotId = qualityLotId,
            newValue = newValue,
            note = note,
        )
    }
}

class AddQualityLot @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        qualityName: String,
        lotsSent: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to add a quality lot.")
        }
        return clientRepository.addQualityLot(
            clientId = clientId,
            qualityName = qualityName,
            lotsSent = lotsSent,
            note = note,
        )
    }
}

class RecordInwardEntry @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        entryDate: Long,
        lrNumber: String,
        marka: String,
        than: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to record inward entries.")
        }
        return clientRepository.recordInwardEntry(
            clientId = clientId,
            entryDate = entryDate,
            lrNumber = lrNumber,
            marka = marka,
            than = than,
            note = note,
        )
    }
}

class RecordOutwardEntry @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        entryDate: Long,
        challanNumber: String,
        marka: String,
        than: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to record outward challans.")
        }
        return clientRepository.recordOutwardEntry(
            clientId = clientId,
            entryDate = entryDate,
            challanNumber = challanNumber,
            marka = marka,
            than = than,
            note = note,
        )
    }
}

class ObserveClientQualityLots @Inject constructor(
    private val clientRepository: ClientRepository,
) {
    operator fun invoke(clientId: String): Flow<List<ClientQualityLotEntity>> =
        clientRepository.observeQualityLotsForClient(clientId)
}

class ObserveClientLedgerEntries @Inject constructor(
    private val clientRepository: ClientRepository,
) {
    operator fun invoke(clientId: String): Flow<List<LedgerEntryEntity>> =
        clientRepository.observeLedgerEntriesForClient(clientId)
}

class ObserveRecentClientLogs @Inject constructor(
    private val auditRepository: AuditRepository,
) {
    operator fun invoke(clientId: String, limit: Int = 10): Flow<List<AuditLogEntity>> =
        auditRepository.observeRecentLogsForClient(clientId = clientId, limit = limit)
}
