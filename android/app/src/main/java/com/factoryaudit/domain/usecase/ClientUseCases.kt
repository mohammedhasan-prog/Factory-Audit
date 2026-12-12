package com.factoryaudit.domain.usecase

import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.model.ClientMutationResult
import com.factoryaudit.domain.model.ClientSort
import com.factoryaudit.domain.model.ClientSummary
import com.factoryaudit.domain.model.ClientValidationErrors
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
        lotsSentInput: String,
    ): ClientMutationResult<ClientEntity> {
        if (!adminAuthRepository.isAdmin.value) {
            return ClientMutationResult.Unauthorized("Admin login is required to create clients.")
        }

        val cleanFirm = firmName.trim()
        val cleanPerson = personName.trim()
        val parsedLots = lotsSentInput.trim().toIntOrNull()

        val errors = ClientValidationErrors(
            firmNameError = if (cleanFirm.isEmpty()) "Firm name is required." else null,
            personNameError = if (cleanPerson.isEmpty()) "Person name is required." else null,
            lotsSentError = if (parsedLots == null || parsedLots < 0) {
                "Enter a whole number of lots (0 or greater)."
            } else {
                null
            },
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
        val entity = ClientEntity(
            id = UUID.randomUUID().toString(),
            firmName = cleanFirm,
            personName = cleanPerson,
            createdAt = createdAt,
            lotsSent = parsedLots!!,
            lotsProcessed = 0,
            isDeleted = false,
            updatedAt = now,
        )
        clientRepository.createClient(
            client = entity,
            note = "Initial intake from $cleanPerson",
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
