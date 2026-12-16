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

class UpdateInwardEntry @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        entryId: String,
        entryDate: Long,
        lrNumber: String,
        marka: String,
        than: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to edit inward entries.")
        }
        return clientRepository.updateInwardEntry(
            clientId = clientId,
            entryId = entryId,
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

class UpdateOutwardEntry @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        entryId: String,
        entryDate: Long,
        challanNumber: String,
        marka: String,
        than: Int,
        note: String? = null,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to edit outward challans.")
        }
        return clientRepository.updateOutwardEntry(
            clientId = clientId,
            entryId = entryId,
            entryDate = entryDate,
            challanNumber = challanNumber,
            marka = marka,
            than = than,
            note = note,
        )
    }
}

class DeleteLedgerEntry @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        entryId: String,
    ): LotUpdateResult {
        if (!adminAuthRepository.isAdmin.value) {
            return LotUpdateResult.Unauthorized("Admin login is required to delete register entries.")
        }
        return clientRepository.deleteLedgerEntry(
            clientId = clientId,
            entryId = entryId,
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
