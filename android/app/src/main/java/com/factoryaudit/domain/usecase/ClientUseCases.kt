package com.factoryaudit.domain.usecase

import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity
import com.factoryaudit.data.local.entity.LedgerEntryType
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.ClientMutationResult
import com.factoryaudit.domain.model.ClientSort
import com.factoryaudit.domain.model.ClientSummary
import com.factoryaudit.domain.model.ClientValidationErrors
import com.factoryaudit.domain.model.QualityLotDraft
import com.factoryaudit.domain.model.QualityLotRowError
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

private val AUDIT_DATE_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)

private fun formatAuditDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .format(AUDIT_DATE_FORMAT)

class ObserveClients @Inject constructor(
    private val clientRepository: ClientRepository,
) {
    operator fun invoke(query: String, sort: ClientSort): Flow<List<ClientEntity>> =
        clientRepository.observeClients(query = query, sort = sort)
}

class ObserveClientSummary @Inject constructor(
    private val clientRepository: ClientRepository,
) {
    operator fun invoke(): Flow<ClientSummary> =
        clientRepository.observeClientSummary()
}

class CreateClient @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
    private val clock: () -> Long,
) {
    suspend operator fun invoke(
        firmName: String,
        personName: String,
        createdAt: Long,
        qualityLots: List<QualityLotDraft>,
    ): ClientMutationResult<ClientEntity> {
        if (!adminAuthRepository.isAdmin.value) {
            return ClientMutationResult.Unauthorized("Admin login is required to create clients.")
        }

        val cleanFirm = firmName.trim()
        val cleanPerson = personName.trim()

        val rowErrors = mutableMapOf<Int, QualityLotRowError>()
        val parsedRows = mutableListOf<Triple<String, Int, String>>() // (marka, than, lrNumber)

        var qualitiesGeneralError: String? = null
        if (qualityLots.isEmpty()) {
            qualitiesGeneralError = "Add at least one inward LR / Opening Stock entry."
        } else {
            qualityLots.forEachIndexed { index, draft ->
                val cleanQuality = draft.qualityName.trim()
                val parsedCount = draft.lotsSentInput.trim().toIntOrNull()
                val rawLr = draft.lrNumber.trim()
                val rowLr = rawLr.ifEmpty { "Opening stock" }

                val nameError = if (cleanQuality.isEmpty()) "Marka / quality is required." else null
                val countError = if (parsedCount == null || parsedCount <= 0) {
                    "Enter Than > 0."
                } else {
                    null
                }
                if (nameError != null || countError != null) {
                    rowErrors[index] = QualityLotRowError(
                        qualityNameError = nameError,
                        lotsSentError = countError,
                    )
                } else {
                    parsedRows += Triple(cleanQuality, parsedCount!!, rowLr)
                }
            }
        }

        val errors = ClientValidationErrors(
            firmNameError = if (cleanFirm.isEmpty()) "Firm name is required." else null,
            personNameError = if (cleanPerson.isEmpty()) "Person name is required." else null,
            qualitiesGeneralError = qualitiesGeneralError,
            qualityRowErrors = rowErrors,
        )
        if (errors.hasErrors) {
            return ClientMutationResult.ValidationFailed(errors)
        }

        if (clientRepository.existsActiveDuplicate(cleanFirm, cleanPerson, excludeId = null)) {
            return ClientMutationResult.ValidationFailed(
                ClientValidationErrors(
                    duplicateError = "A client for \"$cleanFirm\" ($cleanPerson) already exists.",
                ),
            )
        }

        val now = clock()
        val clientId = UUID.randomUUID().toString()

        // Group identical Markas (case-insensitive) into quality stock buckets while keeping every LR row in ledger
        val groupedMarkaTotals = linkedMapOf<String, Pair<String, Int>>()
        val ledgerEntries = mutableListOf<LedgerEntryEntity>()
        parsedRows.forEachIndexed { idx, (marka, than, rowLr) ->
            val key = marka.lowercase(Locale.ROOT)
            val existing = groupedMarkaTotals[key]
            val canonicalMarka = existing?.first ?: marka
            groupedMarkaTotals[key] = canonicalMarka to ((existing?.second ?: 0) + than)
            ledgerEntries += LedgerEntryEntity(
                id = UUID.randomUUID().toString(),
                clientId = clientId,
                entryType = LedgerEntryType.INWARD,
                entryDate = createdAt,
                refNumber = rowLr,
                marka = canonicalMarka,
                than = than,
                note = null,
                createdAt = now + idx,
            )
        }

        val totalSent = groupedMarkaTotals.values.sumOf { it.second }
        val qualityEntities = groupedMarkaTotals.values.mapIndexed { idx, (qName, count) ->
            ClientQualityLotEntity(
                id = UUID.randomUUID().toString(),
                clientId = clientId,
                qualityName = qName,
                lotsSent = count,
                lotsProcessed = 0,
                sortOrder = idx,
                updatedAt = now,
            )
        }
        val derivedClientLr = parsedRows
            .asSequence()
            .map { it.third.trim() }
            .filter { it.isNotEmpty() && !it.equals("Opening stock", ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .joinToString(", ")
            .let { if (it.length > 120) it.take(117) + "..." else it }

        val entity = ClientEntity(
            id = clientId,
            firmName = cleanFirm,
            personName = cleanPerson,
            lrNumber = derivedClientLr,
            createdAt = createdAt,
            lotsSent = totalSent,
            lotsProcessed = 0,
            isDeleted = false,
            updatedAt = now,
        )
        val lrSuffix = if (derivedClientLr.isNotEmpty()) " · LR: $derivedClientLr" else ""
        clientRepository.createClient(
            client = entity,
            qualityLots = qualityEntities,
            ledgerEntries = ledgerEntries,
            note = "Initial intake from $cleanPerson (${qualityEntities.size} ${if (qualityEntities.size == 1) "Marka" else "Markas"})$lrSuffix",
        )
        return ClientMutationResult.Success(entity)
    }
}

class UpdateClient @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(
        clientId: String,
        firmName: String,
        personName: String,
        createdAt: Long,
    ): ClientMutationResult<ClientEntity> {
        if (!adminAuthRepository.isAdmin.value) {
            return ClientMutationResult.Unauthorized("Admin login is required to edit clients.")
        }

        val existing = clientRepository.getClientById(clientId)
            ?: return ClientMutationResult.NotFound("Client could not be found.")

        val cleanFirm = firmName.trim()
        val cleanPerson = personName.trim()
        val errors = ClientValidationErrors(
            firmNameError = if (cleanFirm.isEmpty()) "Firm name is required." else null,
            personNameError = if (cleanPerson.isEmpty()) "Person name is required." else null,
        )
        if (errors.hasErrors) {
            return ClientMutationResult.ValidationFailed(errors)
        }

        if (clientRepository.existsActiveDuplicate(cleanFirm, cleanPerson, excludeId = clientId)) {
            return ClientMutationResult.ValidationFailed(
                ClientValidationErrors(
                    duplicateError = "Another active client for \"$cleanFirm\" ($cleanPerson) already exists.",
                ),
            )
        }

        val oldParts = mutableListOf<String>()
        val newParts = mutableListOf<String>()
        if (existing.firmName != cleanFirm) {
            oldParts += "Firm: ${existing.firmName}"
            newParts += "Firm: $cleanFirm"
        }
        if (existing.personName != cleanPerson) {
            oldParts += "Person: ${existing.personName}"
            newParts += "Person: $cleanPerson"
        }
        val oldDate = formatAuditDate(existing.createdAt)
        val newDate = formatAuditDate(createdAt)
        if (oldDate != newDate) {
            oldParts += "Date: $oldDate"
            newParts += "Date: $newDate"
        }

        val updated = existing.copy(
            firmName = cleanFirm,
            personName = cleanPerson,
            createdAt = createdAt,
        )
        if (oldParts.isNotEmpty()) {
            clientRepository.updateClientWithAudit(
                updatedClient = updated,
                action = AuditAction.CLIENT_EDITED,
                oldValue = oldParts.joinToString(" · "),
                newValue = newParts.joinToString(" · "),
                note = null,
            )
        }
        return ClientMutationResult.Success(updated)
    }
}

class DeleteClient @Inject constructor(
    private val clientRepository: ClientRepository,
    private val adminAuthRepository: AdminAuthRepository,
) {
    suspend operator fun invoke(clientId: String): ClientMutationResult<Unit> {
        if (!adminAuthRepository.isAdmin.value) {
            return ClientMutationResult.Unauthorized("Admin login is required to delete clients.")
        }

        val existing = clientRepository.getClientById(clientId)
            ?: return ClientMutationResult.NotFound("Client could not be found.")

        clientRepository.softDeleteClient(
            client = existing,
            note = "Removed from active tracking",
        )
        return ClientMutationResult.Success(Unit)
    }
}
