package com.factoryaudit.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.domain.model.LotRules
import com.factoryaudit.domain.model.LotUpdateResult
import kotlinx.coroutines.flow.Flow

data class ClientSummaryRow(
    val totalClients: Int,
    val totalLotsSent: Int,
    val totalLotsProcessed: Int,
    val totalLotsPending: Int,
)

@Dao
interface ClientDao {
    @Query("SELECT * FROM clients WHERE is_deleted = 0 ORDER BY firm_name COLLATE NOCASE ASC")
    fun observeActiveClients(): Flow<List<ClientEntity>>

    @Query("SELECT * FROM clients WHERE is_deleted = 0 ORDER BY firm_name COLLATE NOCASE ASC, person_name COLLATE NOCASE ASC")
    suspend fun getAllActiveClientsOnce(): List<ClientEntity>

    @Query(
        """
        SELECT * FROM clients
        WHERE is_deleted = 0
          AND (:query = '' OR firm_name LIKE '%' || :query || '%' OR person_name LIKE '%' || :query || '%')
        ORDER BY firm_name COLLATE NOCASE ASC, person_name COLLATE NOCASE ASC
        """,
    )
    fun observeClientsSortedByName(query: String): Flow<List<ClientEntity>>

    @Query(
        """
        SELECT * FROM clients
        WHERE is_deleted = 0
          AND (:query = '' OR firm_name LIKE '%' || :query || '%' OR person_name LIKE '%' || :query || '%')
        ORDER BY created_at DESC, firm_name COLLATE NOCASE ASC
        """,
    )
    fun observeClientsSortedByNewest(query: String): Flow<List<ClientEntity>>

    @Query(
        """
        SELECT * FROM clients
        WHERE is_deleted = 0
          AND (:query = '' OR firm_name LIKE '%' || :query || '%' OR person_name LIKE '%' || :query || '%')
        ORDER BY MAX(0, lots_sent - lots_processed) DESC, firm_name COLLATE NOCASE ASC
        """,
    )
    fun observeClientsSortedByMostPending(query: String): Flow<List<ClientEntity>>

    @Query(
        """
        SELECT
            COUNT(*) AS totalClients,
            COALESCE(SUM(lots_sent), 0) AS totalLotsSent,
            COALESCE(SUM(lots_processed), 0) AS totalLotsProcessed,
            COALESCE(SUM(CASE WHEN lots_sent > lots_processed THEN lots_sent - lots_processed ELSE 0 END), 0) AS totalLotsPending
        FROM clients
        WHERE is_deleted = 0
        """,
    )
    fun observeClientSummary(): Flow<ClientSummaryRow>

    @Query("SELECT * FROM clients WHERE id = :clientId AND is_deleted = 0 LIMIT 1")
    fun observeClientById(clientId: String): Flow<ClientEntity?>

    @Query("SELECT * FROM clients WHERE id = :clientId LIMIT 1")
    suspend fun getClientById(clientId: String): ClientEntity?

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM clients
            WHERE is_deleted = 0
              AND LOWER(TRIM(firm_name)) = LOWER(:firmName)
              AND LOWER(TRIM(person_name)) = LOWER(:personName)
              AND (:excludeId IS NULL OR id != :excludeId)
        )
        """,
    )
    suspend fun existsActiveDuplicate(
        firmName: String,
        personName: String,
        excludeId: String?,
    ): Boolean

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertClient(client: ClientEntity)

    @Update
    suspend fun updateClient(client: ClientEntity): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAuditLog(auditLog: AuditLogEntity): Long

    /**
     * Atomically updates a client row and appends its corresponding audit log row
     * in a single Room @Transaction.
     */
    @Transaction
    suspend fun updateClientWithAudit(
        updatedClient: ClientEntity,
        auditLog: AuditLogEntity,
    ) {
        val rowsUpdated = updateClient(updatedClient)
        check(rowsUpdated == 1) {
            "Expected to update 1 client row for id=${updatedClient.id}, updated=$rowsUpdated"
        }
        insertAuditLog(auditLog)
    }

    /**
     * Atomically inserts a new client row and appends its CLIENT_CREATED audit log row.
     */
    @Transaction
    suspend fun insertClientWithAudit(
        client: ClientEntity,
        auditLog: AuditLogEntity,
    ) {
        insertClient(client)
        insertAuditLog(auditLog)
    }

    /**
     * Atomically validates and sets lotsProcessed against the live DB row, then writes
     * a LOTS_PROCESSED_CHANGED audit entry in the same Room transaction.
     */
    @Transaction
    suspend fun setLotsProcessedInTransaction(
        clientId: String,
        newValue: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val current = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()

        LotRules.validateLotsProcessed(newValue = newValue, currentLotsSent = current.lotsSent)
            ?.let { error ->
                return LotUpdateResult.RuleViolation(error.violation, error.message)
            }

        if (newValue == current.lotsProcessed) {
            return LotUpdateResult.Success(client = current, changed = false)
        }

        val updated = current.copy(lotsProcessed = newValue, updatedAt = now)
        val rowsUpdated = updateClient(updated)
        check(rowsUpdated == 1) {
            "Expected to update 1 client row for id=$clientId, updated=$rowsUpdated"
        }
        insertAuditLog(
            AuditLogEntity(
                clientId = updated.id,
                clientName = updated.firmName,
                action = AuditAction.LOTS_PROCESSED_CHANGED,
                oldValue = current.lotsProcessed.toString(),
                newValue = newValue.toString(),
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updated, changed = true)
    }

    /**
     * Concurrency-safe delta adjustment: reads the latest DB lotsProcessed inside the
     * Room transaction rather than relying on a potentially stale UI value.
     */
    @Transaction
    suspend fun adjustLotsProcessedInTransaction(
        clientId: String,
        delta: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val current = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()

        if (delta == 0) {
            return LotUpdateResult.Success(client = current, changed = false)
        }

        val targetValue = current.lotsProcessed + delta
        LotRules.validateLotsProcessed(newValue = targetValue, currentLotsSent = current.lotsSent)
            ?.let { error ->
                return LotUpdateResult.RuleViolation(error.violation, error.message)
            }

        val updated = current.copy(lotsProcessed = targetValue, updatedAt = now)
        val rowsUpdated = updateClient(updated)
        check(rowsUpdated == 1) {
            "Expected to update 1 client row for id=$clientId, updated=$rowsUpdated"
        }
        insertAuditLog(
            AuditLogEntity(
                clientId = updated.id,
                clientName = updated.firmName,
                action = AuditAction.LOTS_PROCESSED_CHANGED,
                oldValue = current.lotsProcessed.toString(),
                newValue = targetValue.toString(),
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updated, changed = true)
    }

    /**
     * Atomically validates and sets lotsSent (>= lotsProcessed) against the live DB row,
     * then writes a LOTS_SENT_CHANGED audit entry in the same Room transaction.
     */
    @Transaction
    suspend fun setLotsSentInTransaction(
        clientId: String,
        newValue: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val current = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()

        LotRules.validateLotsSent(newValue = newValue, currentLotsProcessed = current.lotsProcessed)
            ?.let { error ->
                return LotUpdateResult.RuleViolation(error.violation, error.message)
            }

        if (newValue == current.lotsSent) {
            return LotUpdateResult.Success(client = current, changed = false)
        }

        val updated = current.copy(lotsSent = newValue, updatedAt = now)
        val rowsUpdated = updateClient(updated)
        check(rowsUpdated == 1) {
            "Expected to update 1 client row for id=$clientId, updated=$rowsUpdated"
        }
        insertAuditLog(
            AuditLogEntity(
                clientId = updated.id,
                clientName = updated.firmName,
                action = AuditAction.LOTS_SENT_CHANGED,
                oldValue = current.lotsSent.toString(),
                newValue = newValue.toString(),
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updated, changed = true)
    }
}
