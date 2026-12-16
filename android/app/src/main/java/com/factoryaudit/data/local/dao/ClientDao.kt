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
import com.factoryaudit.domain.model.LotUpdateResult
import com.factoryaudit.domain.model.LotRuleViolation
import kotlinx.coroutines.flow.Flow
import java.util.Locale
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

    @Query("SELECT * FROM client_ledger_entries WHERE id = :entryId LIMIT 1")
    suspend fun getLedgerEntryById(entryId: String): LedgerEntryEntity?

    @Query("DELETE FROM client_ledger_entries WHERE id = :entryId")
    suspend fun deleteLedgerEntryById(entryId: String): Int

    @Query("DELETE FROM client_quality_lots WHERE client_id = :clientId")
    suspend fun deleteQualityLotsForClient(clientId: String)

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

    @Update
    suspend fun updateLedgerEntry(entry: LedgerEntryEntity): Int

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
     * Recomputes client_quality_lots and client summary totals (lotsSent, lotsProcessed, lrNumber)
     * strictly from client_ledger_entries so Khata register and Marka stock can never drift.
     */
    suspend fun rebuildClientFromLedger(
        clientId: String,
        client: ClientEntity,
        now: Long,
    ): ClientEntity {
        val entries = getLedgerEntriesForClientOnce(clientId)
        val existingLots = getQualityLotsForClientOnce(clientId)
        val existingByKey = existingLots.associateBy { it.qualityName.trim().lowercase(Locale.ROOT) }

        data class MarkaAccumulator(
            val displayName: String,
            var inward: Int = 0,
            var outward: Int = 0,
        )

        val grouped = linkedMapOf<String, MarkaAccumulator>()
        entries.forEach { entry ->
            val trimmedMarka = entry.marka.trim()
            if (trimmedMarka.isEmpty()) return@forEach
            val key = trimmedMarka.lowercase(Locale.ROOT)
            val existing = existingByKey[key]
            val acc = grouped.getOrPut(key) {
                MarkaAccumulator(displayName = existing?.qualityName ?: trimmedMarka)
            }
            when (entry.entryType) {
                LedgerEntryType.INWARD -> acc.inward += entry.than
                LedgerEntryType.OUTWARD -> acc.outward += entry.than
            }
        }

        val rebuiltQualities = grouped.entries.mapIndexed { idx, (key, acc) ->
            val prev = existingByKey[key]
            ClientQualityLotEntity(
                id = prev?.id ?: UUID.randomUUID().toString(),
                clientId = clientId,
                qualityName = acc.displayName,
                lotsSent = acc.inward,
                lotsProcessed = acc.outward,
                sortOrder = prev?.sortOrder ?: idx,
                updatedAt = now,
            )
        }

        deleteQualityLotsForClient(clientId)
        if (rebuiltQualities.isNotEmpty()) {
            insertQualityLots(rebuiltQualities)
        }

        val lrSummary = entries
            .asSequence()
            .filter { it.entryType == LedgerEntryType.INWARD }
            .map { it.refNumber.trim() }
            .filter { it.isNotEmpty() && !it.equals("Opening stock", ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .joinToString(", ")
            .let { if (it.length > 120) it.take(117) + "..." else it }

        val updatedClient = client.copy(
            lotsSent = rebuiltQualities.sumOf { it.lotsSent },
            lotsProcessed = rebuiltQualities.sumOf { it.lotsProcessed },
            lrNumber = lrSummary,
            updatedAt = now,
        )
        updateClient(updatedClient)
        return updatedClient
    }

    /**
     * Records a new Inward (LR / Opening stock) entry into the party register and
     * rebuilds Marka stock + client totals inside one atomic Room @Transaction.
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
        val canonicalMarka = existingQuality?.qualityName ?: cleanMarka
        val oldMarkaSent = existingQuality?.lotsSent ?: 0
        val newMarkaSent = oldMarkaSent + than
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

        val updatedClient = rebuildClientFromLedger(clientId, client, now)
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
     * Edits an existing Inward (LR) register entry while guaranteeing every Marka's
     * total Inward remains >= its already-dispatched Outward Than.
     */
    @Transaction
    suspend fun updateInwardEntryInTransaction(
        clientId: String,
        entryId: String,
        entryDate: Long,
        lrNumber: String,
        marka: String,
        than: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()
        val existing = getLedgerEntryById(entryId)?.takeIf {
            it.clientId == clientId && it.entryType == LedgerEntryType.INWARD
        } ?: return LotUpdateResult.NotFound("Inward register entry not found.")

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

        val allEntries = getLedgerEntriesForClientOnce(clientId)
        val targetQuality = getQualityLotByNameForClient(clientId, cleanMarka)
        val canonicalMarka = targetQuality?.qualityName ?: cleanMarka
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }

        // Simulate post-edit totals per Marka to protect Outward invariants
        val simulatedIn = mutableMapOf<String, Int>()
        val simulatedOut = mutableMapOf<String, Int>()
        val labelByKey = mutableMapOf<String, String>()

        allEntries.forEach { entry ->
            val effectiveMarka = if (entry.id == entryId) canonicalMarka else entry.marka.trim()
            val effectiveThan = if (entry.id == entryId) than else entry.than
            val key = effectiveMarka.lowercase(Locale.ROOT)
            labelByKey.putIfAbsent(key, effectiveMarka)
            if (entry.entryType == LedgerEntryType.INWARD) {
                simulatedIn[key] = (simulatedIn[key] ?: 0) + effectiveThan
            } else {
                simulatedOut[key] = (simulatedOut[key] ?: 0) + effectiveThan
            }
        }

        for ((key, outCount) in simulatedOut) {
            val inCount = simulatedIn[key] ?: 0
            if (inCount < outCount) {
                val label = labelByKey[key] ?: existing.marka
                return LotUpdateResult.RuleViolation(
                    LotRuleViolation.BELOW_LOTS_PROCESSED,
                    "Cannot reduce or move inward stock: $outCount Than already dispatched on Challan(s) for $label.",
                )
            }
        }

        val oldClientSent = client.lotsSent
        updateLedgerEntry(
            existing.copy(
                entryDate = entryDate,
                refNumber = cleanLr,
                marka = canonicalMarka,
                than = than,
                note = cleanNote,
            ),
        )

        val updatedClient = rebuildClientFromLedger(clientId, client, now)
        val auditNote = listOfNotNull(
            "Edited Inward LR: ${existing.refNumber} (${existing.marka} ${existing.than}) -> $cleanLr ($canonicalMarka $than)",
            cleanNote,
        ).joinToString(" · ")
        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_SENT_CHANGED,
                oldValue = "${existing.marka}: ${existing.than} (Total $oldClientSent)",
                newValue = "$canonicalMarka: $than (Total ${updatedClient.lotsSent})",
                note = auditNote,
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    /**
     * Records a new Outward (Challan) dispatch into the party register, validates that
     * dispatched Than does not exceed available Marka balance, and rebuilds stock atomically.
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

        val updatedClient = rebuildClientFromLedger(clientId, client, now)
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
     * Edits an existing Outward (Challan) dispatch entry while enforcing available Marka balance.
     */
    @Transaction
    suspend fun updateOutwardEntryInTransaction(
        clientId: String,
        entryId: String,
        entryDate: Long,
        challanNumber: String,
        marka: String,
        than: Int,
        note: String?,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()
        val existing = getLedgerEntryById(entryId)?.takeIf {
            it.clientId == clientId && it.entryType == LedgerEntryType.OUTWARD
        } ?: return LotUpdateResult.NotFound("Outward challan entry not found.")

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

        val allEntries = getLedgerEntriesForClientOnce(clientId)
        val targetKey = cleanMarka.lowercase(Locale.ROOT)
        val totalInwardForTarget = allEntries
            .filter { it.entryType == LedgerEntryType.INWARD && it.marka.trim().lowercase(Locale.ROOT) == targetKey }
            .sumOf { it.than }
        if (totalInwardForTarget <= 0) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.EXCEEDS_LOTS_SENT,
                "No inward stock found for Marka \"$cleanMarka\".",
            )
        }

        val otherOutwardForTarget = allEntries
            .filter {
                it.id != entryId &&
                    it.entryType == LedgerEntryType.OUTWARD &&
                    it.marka.trim().lowercase(Locale.ROOT) == targetKey
            }
            .sumOf { it.than }

        val maxAllowedThan = (totalInwardForTarget - otherOutwardForTarget).coerceAtLeast(0)
        if (than > maxAllowedThan) {
            return LotUpdateResult.RuleViolation(
                LotRuleViolation.EXCEEDS_LOTS_SENT,
                "Only $maxAllowedThan Than available for $cleanMarka (excluding this challan).",
            )
        }

        val targetQuality = getQualityLotByNameForClient(clientId, cleanMarka)
        val canonicalMarka = targetQuality?.qualityName ?: cleanMarka
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        val oldClientProcessed = client.lotsProcessed

        updateLedgerEntry(
            existing.copy(
                entryDate = entryDate,
                refNumber = cleanChallan,
                marka = canonicalMarka,
                than = than,
                note = cleanNote,
            ),
        )

        val updatedClient = rebuildClientFromLedger(clientId, client, now)
        val auditNote = listOfNotNull(
            "Edited Outward CH #${existing.refNumber} (${existing.marka} ${existing.than}) -> CH #$cleanChallan ($canonicalMarka $than)",
            cleanNote,
        ).joinToString(" · ")
        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = AuditAction.LOTS_PROCESSED_CHANGED,
                oldValue = "${existing.marka}: ${existing.than} (Total $oldClientProcessed)",
                newValue = "$canonicalMarka: $than (Total ${updatedClient.lotsProcessed})",
                note = auditNote,
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }

    /**
     * Deletes an Inward or Outward entry from the Party Register after validating
     * that Inward >= Outward remains true for every Marka, then rebuilds totals.
     */
    @Transaction
    suspend fun deleteLedgerEntryInTransaction(
        clientId: String,
        entryId: String,
        now: Long,
    ): LotUpdateResult {
        val client = getClientById(clientId)?.takeUnless { it.isDeleted }
            ?: return LotUpdateResult.NotFound()
        val existing = getLedgerEntryById(entryId)?.takeIf { it.clientId == clientId }
            ?: return LotUpdateResult.NotFound("Register entry not found.")

        val allEntries = getLedgerEntriesForClientOnce(clientId)
        val markaKey = existing.marka.trim().lowercase(Locale.ROOT)
        if (existing.entryType == LedgerEntryType.INWARD) {
            val remainingInward = allEntries
                .filter {
                    it.id != entryId &&
                        it.entryType == LedgerEntryType.INWARD &&
                        it.marka.trim().lowercase(Locale.ROOT) == markaKey
                }
                .sumOf { it.than }
            val currentOutward = allEntries
                .filter {
                    it.entryType == LedgerEntryType.OUTWARD &&
                        it.marka.trim().lowercase(Locale.ROOT) == markaKey
                }
                .sumOf { it.than }
            if (remainingInward < currentOutward) {
                return LotUpdateResult.RuleViolation(
                    LotRuleViolation.BELOW_LOTS_PROCESSED,
                    "Cannot delete: $currentOutward Than already dispatched on Challan(s) for ${existing.marka}.",
                )
            }
        }

        val oldClientSent = client.lotsSent
        val oldClientProcessed = client.lotsProcessed
        deleteLedgerEntryById(entryId)

        val updatedClient = rebuildClientFromLedger(clientId, client, now)
        val action = if (existing.entryType == LedgerEntryType.INWARD) {
            AuditAction.LOTS_SENT_CHANGED
        } else {
            AuditAction.LOTS_PROCESSED_CHANGED
        }
        val oldVal = if (existing.entryType == LedgerEntryType.INWARD) {
            "Inward ${existing.marka}: $oldClientSent"
        } else {
            "Outward ${existing.marka}: $oldClientProcessed"
        }
        val newVal = if (existing.entryType == LedgerEntryType.INWARD) {
            "Inward ${existing.marka}: ${updatedClient.lotsSent}"
        } else {
            "Outward ${existing.marka}: ${updatedClient.lotsProcessed}"
        }
        val refKind = if (existing.entryType == LedgerEntryType.INWARD) "LR ${existing.refNumber}" else "CH #${existing.refNumber}"
        insertAuditLog(
            AuditLogEntity(
                clientId = updatedClient.id,
                clientName = updatedClient.firmName,
                action = action,
                oldValue = oldVal,
                newValue = newVal,
                note = "Deleted $refKind (${existing.marka}, ${existing.than} Than)",
                timestamp = now,
            ),
        )
        return LotUpdateResult.Success(client = updatedClient, changed = true)
    }
}
