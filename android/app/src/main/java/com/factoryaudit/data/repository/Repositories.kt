package com.factoryaudit.data.repository

import androidx.paging.PagingData
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity
import com.factoryaudit.domain.model.AuditLogFilter
import com.factoryaudit.domain.model.ClientSort
import com.factoryaudit.domain.model.ClientSummary
import com.factoryaudit.domain.model.LotUpdateResult
import kotlinx.coroutines.flow.Flow

interface ClientRepository {
    fun observeClients(query: String, sort: ClientSort): Flow<List<ClientEntity>>
    fun observeClientSummary(): Flow<ClientSummary>
    fun observeClientById(id: String): Flow<ClientEntity?>
    fun observeQualityLotsForClient(clientId: String): Flow<List<ClientQualityLotEntity>>
    fun observeAllQualityLots(): Flow<List<ClientQualityLotEntity>>
    fun observeLedgerEntriesForClient(clientId: String): Flow<List<LedgerEntryEntity>>
    suspend fun getClientById(id: String): ClientEntity?
    suspend fun getQualityLotsForClientOnce(clientId: String): List<ClientQualityLotEntity>
    suspend fun getAllQualityLotsOnce(): List<ClientQualityLotEntity>
    suspend fun getLedgerEntriesForClientOnce(clientId: String): List<LedgerEntryEntity>
    suspend fun getAllActiveClientsOnce(): List<ClientEntity>
    suspend fun existsActiveDuplicate(
        firmName: String,
        personName: String,
        excludeId: String? = null,
    ): Boolean

    suspend fun createClient(
        client: ClientEntity,
        qualityLots: List<ClientQualityLotEntity>,
        ledgerEntries: List<LedgerEntryEntity> = emptyList(),
        note: String? = null,
    )
    suspend fun updateClientWithAudit(
        updatedClient: ClientEntity,
        action: AuditAction,
        oldValue: String? = null,
        newValue: String? = null,
        note: String? = null,
    )
    suspend fun setLotsProcessed(
        clientId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun adjustLotsProcessed(
        clientId: String,
        delta: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun setLotsSent(
        clientId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun setQualityLotsProcessed(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun adjustQualityLotsProcessed(
        clientId: String,
        qualityLotId: String,
        delta: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun setQualityLotsSent(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun addQualityLot(
        clientId: String,
        qualityName: String,
        lotsSent: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun recordInwardEntry(
        clientId: String,
        entryDate: Long,
        lrNumber: String,
        marka: String,
        than: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun recordOutwardEntry(
        clientId: String,
        entryDate: Long,
        challanNumber: String,
        marka: String,
        than: Int,
        note: String? = null,
    ): LotUpdateResult
    suspend fun softDeleteClient(client: ClientEntity, note: String? = null)
}

interface AuditRepository {
    fun observeAllLogs(): Flow<List<AuditLogEntity>>
    fun observeLogsForClient(clientId: String): Flow<List<AuditLogEntity>>
    suspend fun getLogsForClientOnce(clientId: String): List<AuditLogEntity>
    fun observeRecentLogsForClient(clientId: String, limit: Int = 10): Flow<List<AuditLogEntity>>
    fun observeLogsByAction(action: AuditAction): Flow<List<AuditLogEntity>>
    fun observePagedLogs(filter: AuditLogFilter, pageSize: Int = 30): Flow<PagingData<AuditLogEntity>>
    suspend fun getFilteredLogs(filter: AuditLogFilter): List<AuditLogEntity>
    fun observeAuditClientNames(): Flow<List<String>>
}
