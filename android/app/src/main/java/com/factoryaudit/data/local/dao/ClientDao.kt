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
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity
import com.factoryaudit.data.local.entity.LedgerEntryType
import com.factoryaudit.domain.model.LotRules
import com.factoryaudit.domain.model.LotUpdateResult
import com.factoryaudit.domain.model.LotRuleViolation
import kotlinx.coroutines.flow.Flow
import java.util.UUID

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
          AND (:query = '' OR firm_name LIKE '%' || :query || '%' OR person_name LIKE '%' || :query || '%' OR lr_number LIKE '%' || :query || '%')
        ORDER BY firm_name COLLATE NOCASE ASC, person_name COLLATE NOCASE ASC
        """,
    )
    fun observeClientsSortedByName(query: String): Flow<List<ClientEntity>>

    @Query(
        """
        SELECT * FROM clients
        WHERE is_deleted = 0
          AND (:query = '' OR firm_name LIKE '%' || :query || '%' OR person_name LIKE '%' || :query || '%' OR lr_number LIKE '%' || :query || '%')
        ORDER BY created_at DESC, firm_name COLLATE NOCASE ASC
        """,
    )
    fun observeClientsSortedByNewest(query: String): Flow<List<ClientEntity>>

    @Query(
        """
        SELECT * FROM clients
        WHERE is_deleted = 0
          AND (:query = '' OR firm_name LIKE '%' || :query || '%' OR person_name LIKE '%' || :query || '%' OR lr_number LIKE '%' || :query || '%')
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

    @Query("SELECT * FROM client_quality_lots WHERE client_id = :clientId ORDER BY sort_order ASC, quality_name COLLATE NOCASE ASC")
    fun observeQualityLotsForClient(clientId: String): Flow<List<ClientQualityLotEntity>>

    @Query("SELECT * FROM client_quality_lots ORDER BY sort_order ASC, quality_name COLLATE NOCASE ASC")
    fun observeAllQualityLots(): Flow<List<ClientQualityLotEntity>>

    @Query("SELECT * FROM client_quality_lots WHERE client_id = :clientId ORDER BY sort_order ASC, quality_name COLLATE NOCASE ASC")
    suspend fun getQualityLotsForClientOnce(clientId: String): List<ClientQualityLotEntity>

    @Query("SELECT * FROM client_quality_lots ORDER BY sort_order ASC, quality_name COLLATE NOCASE ASC")
    suspend fun getAllQualityLotsOnce(): List<ClientQualityLotEntity>

    @Query("SELECT * FROM client_quality_lots WHERE id = :qualityLotId LIMIT 1")
    suspend fun getQualityLotById(qualityLotId: String): ClientQualityLotEntity?

    @Query(
        """
        SELECT * FROM client_quality_lots
        WHERE client_id = :clientId
          AND LOWER(TRIM(quality_name)) = LOWER(:qualityName)
        LIMIT 1
        """,
    )
    suspend fun getQualityLotByNameForClient(clientId: String, qualityName: String): ClientQualityLotEntity?

    @Query("SELECT * FROM client_ledger_entries WHERE client_id = :clientId ORDER BY entry_date ASC, created_at ASC")
    fun observeLedgerEntriesForClient(clientId: String): Flow<List<LedgerEntryEntity>>

    @Query("SELECT * FROM client_ledger_entries WHERE client_id = :clientId ORDER BY entry_date ASC, created_at ASC")
    suspend fun getLedgerEntriesForClientOnce(clientId: String): List<LedgerEntryEntity>

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM client_quality_lots
            WHERE client_id = :clientId
              AND LOWER(TRIM(quality_name)) = LOWER(:qualityName)
        )
        """,
    )
    suspend fun existsQualityNameForClient(clientId: String, qualityName: String): Boolean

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

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertQualityLots(qualityLots: List<ClientQualityLotEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertQualityLot(qualityLot: ClientQualityLotEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLedgerEntry(entry: LedgerEntryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLedgerEntries(entries: List<LedgerEntryEntity>)

    @Update
    suspend fun updateClient(client: ClientEntity): Int

    @Update
    suspend fun updateQualityLot(qualityLot: ClientQualityLotEntity): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAuditLog(auditLog: AuditLogEntity): Long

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

    @Transaction
    suspend fun insertClientWithAudit(
        client: ClientEntity,
        qualityLots: List<ClientQualityLotEntity>,
        ledgerEntries: List<LedgerEntryEntity>,
        auditLog: AuditLogEntity,
    ) {
        insertClient(client)
        if (qualityLots.isNotEmpty()) {
            insertQualityLots(qualityLots)
        }
        if (ledgerEntries.isNotEmpty()) {
            insertLedgerEntries(ledgerEntries)
        }
        insertAuditLog(auditLog)
    }

    /**
     * Records a new Inward (LR / Opening stock) entry into the party register,
     * increments or creates the Marka stock row, updates client totals, and writes
     * a LOTS_SENT_CHANGED audit entry in one atomic Room @Transaction.
     */
    @Transaction
    suspend fun recordInwardEntryInTransaction(
        clientId: String,
        entryDate: Long,
        lrNumber: String,
        marka: String,
        than: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()

        val cleanLr = lrNumber.trim().ifEmpty { "Opening stock" }
        val cleanMarka = marka.trim()
        if (cleanMarka.isEmpty()) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_SENT,
                "Marka / Quality is required.",
            )
        }
        if (than <= 0) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_SENT,
                "Than count must be greater than 0.",
            )
        }

        val existingQuality = getQualityLotByNameForClient(clientId, cleanMarka)
        val canonicalMarka: String
        val oldMarkaSent: Int
        val newMarkaSent: Int

        if (existingQuality != null) {
            canonicalMarka = existingQuality.qualityName
            oldMarkaSent = existingQuality.lotsSent
            newMarkaSent = existingQuality.lotsSent + than
            updateQualityLot(existingQuality.copy(lotsSent = newMarkaSent, updatedAt = now))
        } else {
            val allExisting = getQualityLotsForClientOnce(clientId)
            val nextOrder = (allExisting.maxOfOrNull { it.sortOrder } ?: -1) + 1
            canonicalMarka = cleanMarka
            oldMarkaSent = 0
            newMarkaSent = than
            insertQualityLot(
                ClientQualityLotEntity(
                    id = UUID.randomUUID().toString(),
                    clientId = clientId,
                    qualityName = canonicalMarka,
                    lotsSent = than,
                    lotsProcessed = 0,
                    sortOrder = nextOrder,
                    updatedAt = now,
                ),
            )
        }

        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        insertLedgerEntry(
            LedgerEntryEntity(
                id = UUID.randomUUID().toString(),
                clientId = clientId,
                entryType = LedgerEntryType.INWARD,
                entryDate = entryDate,
                refNumber = cleanLr,
                marka = canonicalMarka,
                than = than,
                note = cleanNote,
                createdAt = now,
            ),
        )

        val allQualities = getQualityLotsForClientOnce(clientId)
        val updatedClient = client.copy(
            lotsSent = allQualities.sumOf { it.lotsSent },
            lotsProcessed = allQualities.sumOf { it.lotsProcessed },
            lrNumber = if (client.lrNumber.isBlank() && !cleanLr.equals("Opening stock", ignoreCase = true)) {
                cleanLr
            } else {
                client.lrNumber
            },
            updatedAt = now,
        )
        updateClient(updatedClient)

        val auditNote = listOfNotNull("LR: $cleanLr (+$than Than)", cleanNote).joinToString(" · ")
        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_SENT_CHANGED,
                oldValue = "$canonicalMarka: $oldMarkaSent",
                newValue = "$canonicalMarka: $newMarkaSent",
                note = auditNote,
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    /**
     * Records a new Outward (Challan) dispatch into the party register, validates that
     * dispatched Than does not exceed available Marka balance, updates client totals,
     * and writes a LOTS_PROCESSED_CHANGED audit entry in one atomic Room @Transaction.
     */
    @Transaction
    suspend fun recordOutwardEntryInTransaction(
        clientId: String,
        entryDate: Long,
        challanNumber: String,
        marka: String,
        than: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()

        val cleanChallan = challanNumber.trim()
        if (cleanChallan.isEmpty()) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_PROCESSED,
                "Challan number (CH. NO.) is required.",
            )
        }
        val cleanMarka = marka.trim()
        if (cleanMarka.isEmpty()) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_PROCESSED,
                "Select a Marka / Quality.",
            )
        }
        if (than <= 0) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_PROCESSED,
                "Than count must be greater than 0.",
            )
        }

        val quality = getQualityLotByNameForClient(clientId, cleanMarka)
            ?: return LotUpdateResult.RuleViolation(
                LotRuleViolation.EXCEEDS_LOTS_SENT,
                "No inward stock found for Marka \"$cleanMarka\".",
            )

        val availableBalance = quality.lotsSent - quality.lotsProcessed
        if (than > availableBalance) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.EXCEEDS_LOTS_SENT,
                "Only $availableBalance Than balance left for ${quality.qualityName}.",
            )
        }

        val oldProcessed = quality.lotsProcessed
        val newProcessed = quality.lotsProcessed + than
        updateQualityLot(quality.copy(lotsProcessed = newProcessed, updatedAt = now))

        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        insertLedgerEntry(
            LedgerEntryEntity(
                id = UUID.randomUUID().toString(),
                clientId = clientId,
                entryType = LedgerEntryType.OUTWARD,
                entryDate = entryDate,
                refNumber = cleanChallan,
                marka = quality.qualityName,
                than = than,
                note = cleanNote,
                createdAt = now,
            ),
        )

        val allQualities = getQualityLotsForClientOnce(clientId)
        val updatedClient = client.copy(
            lotsSent = allQualities.sumOf { it.lotsSent },
            lotsProcessed = allQualities.sumOf { it.lotsProcessed },
            updatedAt = now,
        )
        updateClient(updatedClient)

        val auditNote = listOfNotNull("Ch. No: $cleanChallan ($than Than)", cleanNote).joinToString(" · ")
        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_PROCESSED_CHANGED,
                oldValue = "${quality.qualityName}: $oldProcessed",
                newValue = "${quality.qualityName}: $newProcessed",
                note = auditNote,
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    /**
     * Atomically updates a specific quality lot's lotsProcessed, recomputes client totals,
     * and writes a LOTS_PROCESSED_CHANGED audit entry.
     */
    @Transaction
    suspend fun setQualityLotsProcessedInTransaction(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()
        val quality = getQualityLotById(qualityLotId)?.takeIf { it.clientId == clientId }
            ?: return LotUpdateResult.NotFound("Quality lot record not found.")

        LotRules.validateLotsProcessed(newValue = newValue, currentLotsSent = quality.lotsSent)
            ?.let { error ->
                return LotUpdateResult.RuleViolation(error.violation, error.message)
            }

        if (newValue == quality.lotsProcessed) {
            return LotUpdateResult.Success(client = client, changed = false)
        }

        updateQualityLot(quality.copy(lotsProcessed = newValue, updatedAt = now))
        val allQualities = getQualityLotsForClientOnce(clientId)
        val totalSent = allQualities.sumOf { it.lotsSent }
        val totalProcessed = allQualities.sumOf { it.lotsProcessed }
        val updatedClient = client.copy(
            lotsSent = totalSent,
            lotsProcessed = totalProcessed,
            updatedAt = now,
        )
        updateClient(updatedClient)

        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_PROCESSED_CHANGED,
                oldValue = "${quality.qualityName}: ${quality.lotsProcessed}",
                newValue = "${quality.qualityName}: $newValue",
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    /**
     * Concurrency-safe delta adjustment on a specific quality lot inside a Room @Transaction.
     */
    @Transaction
    suspend fun adjustQualityLotsProcessedInTransaction(
        clientId: String,
        qualityLotId: String,
        delta: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()
        val quality = getQualityLotById(qualityLotId)?.takeIf { it.clientId == clientId }
            ?: return LotUpdateResult.NotFound("Quality lot record not found.")

        if (delta == 0) {
            return LotUpdateResult.Success(client = client, changed = false)
        }

        val targetValue = quality.lotsProcessed + delta
        LotRules.validateLotsProcessed(newValue = targetValue, currentLotsSent = quality.lotsSent)
            ?.let { error ->
                return LotUpdateResult.RuleViolation(error.violation, error.message)
            }

        updateQualityLot(quality.copy(lotsProcessed = targetValue, updatedAt = now))
        val allQualities = getQualityLotsForClientOnce(clientId)
        val totalSent = allQualities.sumOf { it.lotsSent }
        val totalProcessed = allQualities.sumOf { it.lotsProcessed }
        val updatedClient = client.copy(
            lotsSent = totalSent,
            lotsProcessed = totalProcessed,
            updatedAt = now,
        )
        updateClient(updatedClient)

        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_PROCESSED_CHANGED,
                oldValue = "${quality.qualityName}: ${quality.lotsProcessed}",
                newValue = "${quality.qualityName}: $targetValue",
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    /**
     * Atomically updates a specific quality lot's lotsSent (>= its lotsProcessed), recomputes
     * client totals, and writes a LOTS_SENT_CHANGED audit entry.
     */
    @Transaction
    suspend fun setQualityLotsSentInTransaction(
        clientId: String,
        qualityLotId: String,
        newValue: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()
        val quality = getQualityLotById(qualityLotId)?.takeIf { it.clientId == clientId }
            ?: return LotUpdateResult.NotFound("Quality lot record not found.")

        LotRules.validateLotsSent(newValue = newValue, currentLotsProcessed = quality.lotsProcessed)
            ?.let { error ->
                return LotUpdateResult.RuleViolation(error.violation, error.message)
            }

        if (newValue == quality.lotsSent) {
            return LotUpdateResult.Success(client = client, changed = false)
        }

        updateQualityLot(quality.copy(lotsSent = newValue, updatedAt = now))
        val allQualities = getQualityLotsForClientOnce(clientId)
        val totalSent = allQualities.sumOf { it.lotsSent }
        val totalProcessed = allQualities.sumOf { it.lotsProcessed }
        val updatedClient = client.copy(
            lotsSent = totalSent,
            lotsProcessed = totalProcessed,
            updatedAt = now,
        )
        updateClient(updatedClient)

        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_SENT_CHANGED,
                oldValue = "${quality.qualityName}: ${quality.lotsSent}",
                newValue = "${quality.qualityName}: $newValue",
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    /**
     * Adds a new quality lot batch to an existing active client, updates client totals,
     * and records a LOTS_SENT_CHANGED audit row in a single Room @Transaction.
     */
    @Transaction
    suspend fun addQualityLotInTransaction(
        clientId: String,
        qualityName: String,
        lotsSent: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()

        val cleanQuality = qualityName.trim()
        if (cleanQuality.isEmpty()) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_SENT,
                "Quality name is required.",
            )
        }
        if (lotsSent < 0) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_SENT,
                "Lots sent cannot be negative.",
            )
        }
        if (existsQualityNameForClient(clientId, cleanQuality)) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.NEGATIVE_SENT,
                "Quality \"$cleanQuality\" already exists for this client.",
            )
        }

        val existingQualities = getQualityLotsForClientOnce(clientId)
        val nextOrder = (existingQualities.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val newLot = ClientQualityLotEntity(
            id = UUID.randomUUID().toString(),
            clientId = clientId,
            qualityName = cleanQuality,
            lotsSent = lotsSent,
            lotsProcessed = 0,
            sortOrder = nextOrder,
            updatedAt = now,
        )
        insertQualityLot(newLot)

        val allQualities = existingQualities + newLot
        val updatedClient = client.copy(
            lotsSent = allQualities.sumOf { it.lotsSent },
            lotsProcessed = allQualities.sumOf { it.lotsProcessed },
            updatedAt = now,
        )
        updateClient(updatedClient)

        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_SENT_CHANGED,
                oldValue = "$cleanQuality: 0",
                newValue = "$cleanQuality: $lotsSent",
                note = note?.trim()?.takeIf { it.isNotEmpty() } ?: "Added quality batch",
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    @Transaction
    suspend fun setLotsProcessedInTransaction(
        clientId: String,
        newValue: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val qualities = getQualityLotsForClientOnce(clientId)
        if (qualities.size == 1) {
            return setQualityLotsProcessedInTransaction(
                clientId = clientId,
                qualityLotId = qualities.first().id,
                newValue = newValue,
                note = note,
                now = now,
            )
        }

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

    @Transaction
    suspend fun adjustLotsProcessedInTransaction(
        clientId: String,
        delta: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val qualities = getQualityLotsForClientOnce(clientId)
        if (qualities.size == 1) {
            return adjustQualityLotsProcessedInTransaction(
                clientId = clientId,
                qualityLotId = qualities.first().id,
                delta = delta,
                note = note,
                now = now,
            )
        }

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

    @Transaction
    suspend fun setLotsSentInTransaction(
        clientId: String,
        newValue: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val qualities = getQualityLotsForClientOnce(clientId)
        if (qualities.size == 1) {
            return setQualityLotsSentInTransaction(
                clientId = clientId,
                qualityLotId = qualities.first().id,
                newValue = newValue,
                note = note,
                now = now,
            )
        }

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
