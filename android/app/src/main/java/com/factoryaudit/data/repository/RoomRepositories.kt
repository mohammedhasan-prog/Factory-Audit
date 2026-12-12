package com.factoryaudit.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.factoryaudit.data.local.dao.AuditLogDao
import com.factoryaudit.data.local.dao.ClientDao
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
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomClientRepository @Inject constructor(
    private val clientDao: ClientDao,
    private val clock: () -> Long,
) : ClientRepository {

    override fun observeClients(query: String, sort: ClientSort): Flow<List<ClientEntity>> {
        val cleanQuery = query.trim()
        return when (sort) {
            ClientSort.NAME_ASC -> clientDao.observeClientsSortedByName(cleanQuery)
            ClientSort.NEWEST_FIRST -> clientDao.observeClientsSortedByNewest(cleanQuery)
            ClientSort.MOST_PENDING_FIRST -> clientDao.observeClientsSortedByMostPending(cleanQuery)
        }
    }

    override fun observeClientSummary(): Flow<ClientSummary> =
        clientDao.observeClientSummary().map { row ->
            ClientSummary(
                totalClients = row.totalClients,
                totalLotsSent = row.totalLotsSent,
                totalLotsProcessed = row.totalLotsProcessed,
                totalLotsPending = row.totalLotsPending,
            )
        }

    override fun observeClientById(id: String): Flow<ClientEntity?> =
        clientDao.observeClientById(id)

    override fun observeQualityLotsForClient(clientId: String): Flow<List<ClientQualityLotEntity>> =
        clientDao.observeQualityLotsForClient(clientId)

    override fun observeAllQualityLots(): Flow<List<ClientQualityLotEntity>> =
        clientDao.observeAllQualityLots()

    override fun observeLedgerEntriesForClient(clientId: String): Flow<List<LedgerEntryEntity>> =
        clientDao.observeLedgerEntriesForClient(clientId)

    override suspend fun getClientById(id: String): ClientEntity? =
        clientDao.getClientById(id)?.takeUnless { it.isDeleted }

    override suspend fun getQualityLotsForClientOnce(clientId: String): List<ClientQualityLotEntity> =
        clientDao.getQualityLotsForClientOnce(clientId)

    override suspend fun getAllQualityLotsOnce(): List<ClientQualityLotEntity> =
        clientDao.getAllQualityLotsOnce()

    override suspend fun getLedgerEntriesForClientOnce(clientId: String): List<LedgerEntryEntity> =
        clientDao.getLedgerEntriesForClientOnce(clientId)

    override suspend fun getAllActiveClientsOnce(): List<ClientEntity> =
        clientDao.getAllActiveClientsOnce()

    override suspend fun existsActiveDuplicate(
        firmName: String,
        personName: String,
        excludeId: String?,
    ): Boolean = clientDao.existsActiveDuplicate(
        firmName = firmName.trim(),
        personName = personName.trim(),
        excludeId = excludeId,
    )

    override suspend fun createClient(
        client: ClientEntity,
        qualityLots: List<ClientQualityLotEntity>,
        ledgerEntries: List<LedgerEntryEntity>,
        note: String?,
    ) {
        val now = clock()
        val stampedQualities = qualityLots.mapIndexed { idx, lot ->
            lot.copy(
                clientId = client.id,
                lotsProcessed = 0,
                sortOrder = idx,
                updatedAt = now,
            )
        }
        val stampedEntries = ledgerEntries.map { entry ->
            entry.copy(clientId = client.id, createdAt = now)
        }
        val totalSent = if (stampedQualities.isNotEmpty()) {
            stampedQualities.sumOf { it.lotsSent }
        } else {
            client.lotsSent
        }
        val entity = client.copy(
            lotsSent = totalSent,
            lotsProcessed = 0,
            updatedAt = now,
            isDeleted = false,
        )
        val breakdown = stampedQualities.joinToString(", ") { "${it.qualityName}: ${it.lotsSent}" }
        val newValue = if (stampedQualities.size > 1) {
            "$totalSent ($breakdown)"
        } else if (stampedQualities.size == 1) {
            "${stampedQualities.first().qualityName}: $totalSent"
        } else {
            totalSent.toString()
        }
        val audit = AuditLogEntity(
            clientId = entity.id,
            clientName = entity.firmName,
            action = AuditAction.CLIENT_CREATED,
            oldValue = "0",
            newValue = newValue,
            note = note,
            timestamp = now,
        )
        clientDao.insertClientWithAudit(entity, stampedQualities, stampedEntries, audit)
    }

    override suspend fun updateClientWithAudit(
        updatedClient: ClientEntity,
        action: AuditAction,
        oldValue: String?,
        newValue: String?,
        note: String?,
    ) {
        val now = clock()
        val stamped = updatedClient.copy(updatedAt = now)
        val audit = AuditLogEntity(
            clientId = stamped.id,
            clientName = stamped.firmName,
            action = action,
            oldValue = oldValue,
            newValue = newValue,
            note = note,
            timestamp = now,
        )
        clientDao.updateClientWithAudit(stamped, audit)
    }

    override suspend fun setLotsProcessed(
        clientId: String,
        newValue: Int,
        note: String?,
    ): LotUpdateResult = clientDao.setLotsProcessedInTransaction(
        clientId = clientId,
        newValue = newValue,
        note = note,
        now = clock(),
    )

    override suspend fun adjustLotsProcessed(
        clientId: String,
        delta: Int,
        note: String?,
    ): LotUpdateResult = clientDao.adjustLotsProcessedInTransaction(
        clientId = clientId,
        delta = delta,
        note = note,
        now = clock(),
    )

    override suspend fun setLotsSent(
        clientId: String,
        newValue: Int,
        note: String?,
    ): LotUpdateResult = clientDao.setLotsSentInTransaction(
        clientId = clientId,
        newValue = newValue,
        note = note,
        now = clock(),
    )

    override suspend fun setQualityLotsProcessed(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String?,
    ): LotUpdateResult = clientDao.setQualityLotsProcessedInTransaction(
        clientId = clientId,
        qualityLotId = qualityLotId,
        newValue = newValue,
        note = note,
        now = clock(),
    )

    override suspend fun adjustQualityLotsProcessed(
        clientId: String,
        qualityLotId: String,
        delta: Int,
        note: String?,
    ): LotUpdateResult = clientDao.adjustQualityLotsProcessedInTransaction(
        clientId = clientId,
        qualityLotId = qualityLotId,
        delta = delta,
        note = note,
        now = clock(),
    )

    override suspend fun setQualityLotsSent(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String?,
    ): LotUpdateResult = clientDao.setQualityLotsSentInTransaction(
        clientId = clientId,
        qualityLotId = qualityLotId,
        newValue = newValue,
        note = note,
        now = clock(),
    )

    override suspend fun addQualityLot(
        clientId: String,
        qualityName: String,
        lotsSent: Int,
        note: String?,
    ): LotUpdateResult = clientDao.addQualityLotInTransaction(
        clientId = clientId,
        qualityName = qualityName,
        lotsSent = lotsSent,
        note = note,
        now = clock(),
    )

    override suspend fun recordInwardEntry(
        clientId: String,
        entryDate: Long,
        lrNumber: String,
        marka: String,
        than: Int,
        note: String?,
    ): LotUpdateResult = clientDao.recordInwardEntryInTransaction(
        clientId = clientId,
        entryDate = entryDate,
        lrNumber = lrNumber,
        marka = marka,
        than = than,
        note = note,
        now = clock(),
    )

    override suspend fun recordOutwardEntry(
        clientId: String,
        entryDate: Long,
        challanNumber: String,
        marka: String,
        than: Int,
        note: String?,
    ): LotUpdateResult = clientDao.recordOutwardEntryInTransaction(
        clientId = clientId,
        entryDate = entryDate,
        challanNumber = challanNumber,
        marka = marka,
        than = than,
        note = note,
        now = clock(),
    )

    override suspend fun softDeleteClient(client: ClientEntity, note: String?) {
        updateClientWithAudit(
            updatedClient = client.copy(isDeleted = true),
            action = AuditAction.CLIENT_DELETED,
            oldValue = "${client.lotsProcessed} / ${client.lotsSent} lots",
            newValue = null,
            note = note,
        )
    }
}

@Singleton
class RoomAuditRepository @Inject constructor(
    private val auditLogDao: AuditLogDao,
    private val clock: () -> Long,
) : AuditRepository {

    override fun observeAllLogs(): Flow<List<AuditLogEntity>> =
        auditLogDao.observeAllLogs()

    override fun observeLogsForClient(clientId: String): Flow<List<AuditLogEntity>> =
        auditLogDao.observeLogsForClient(clientId)

    override suspend fun getLogsForClientOnce(clientId: String): List<AuditLogEntity> =
        auditLogDao.getLogsForClientOnce(clientId)

    override fun observeRecentLogsForClient(clientId: String, limit: Int): Flow<List<AuditLogEntity>> =
        auditLogDao.observeRecentLogsForClient(clientId = clientId, limit = limit)

    override fun observeLogsByAction(action: AuditAction): Flow<List<AuditLogEntity>> =
        auditLogDao.observeLogsByAction(action)

    override fun observePagedLogs(
        filter: AuditLogFilter,
        pageSize: Int,
    ): Flow<PagingData<AuditLogEntity>> {
        val (fromTs, toTs) = filter.resolveTimeBounds(nowMillis = clock())
        return Pager(
            config = PagingConfig(
                pageSize = pageSize,
                prefetchDistance = pageSize / 2,
                enablePlaceholders = false,
            ),
            pagingSourceFactory = {
                auditLogDao.observePagedLogs(
                    clientName = filter.clientName?.trim()?.takeIf { it.isNotEmpty() },
                    action = filter.action,
                    fromTimestamp = fromTs,
                    toTimestamp = toTs,
                )
            },
        ).flow
    }

    override suspend fun getFilteredLogs(filter: AuditLogFilter): List<AuditLogEntity> {
        val (fromTs, toTs) = filter.resolveTimeBounds(nowMillis = clock())
        return auditLogDao.getFilteredLogsOnce(
            clientName = filter.clientName?.trim()?.takeIf { it.isNotEmpty() },
            action = filter.action,
            fromTimestamp = fromTs,
            toTimestamp = toTs,
        )
    }

    override fun observeAuditClientNames(): Flow<List<String>> =
        auditLogDao.observeDistinctClientNames()
}
