package com.factoryaudit.domain.usecase

import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.export.CsvFileExporter
import com.factoryaudit.data.export.PdfFileExporter
import com.factoryaudit.data.repository.AuditRepository
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.domain.export.CsvFormatter
import com.factoryaudit.domain.model.AuditLogFilter
import com.factoryaudit.domain.model.ExportResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/**
 * Admin-only use case exporting all active clients to a UTF-8 BOM CSV file in app cache.
 */
class ExportClientsCsv @Inject constructor(
    private val adminAuthRepository: AdminAuthRepository,
    private val clientRepository: ClientRepository,
    private val csvFileExporter: CsvFileExporter,
    private val clock: () -> Long,
) {
    suspend operator fun invoke(): ExportResult {
        if (!adminAuthRepository.isAdmin.value) {
            return ExportResult.Unauthorized()
        }

        return try {
            val clients = clientRepository.getAllActiveClientsOnce()
            if (clients.isEmpty()) {
                return ExportResult.Empty("No active clients available to export.")
            }
            val qualitiesByClient = clientRepository.getAllQualityLotsOnce().groupBy { it.clientId }
            val csv = CsvFormatter.buildClientsCsv(
                clients = clients,
                qualitiesByClientId = qualitiesByClient,
            )
            val stamp = FILE_STAMP_FORMATTER.format(
                Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()),
            )
            val fileName = "factory_audit_clients_$stamp.csv"
            val uri = csvFileExporter.writeCsvToCache(fileName = fileName, csvContent = csv)
            ExportResult.Success(
                uri = uri,
                fileName = fileName,
                rowCount = clients.size,
            )
        } catch (t: Throwable) {
            ExportResult.Failure(t.message ?: "Unable to export clients CSV.")
        }
    }

    companion object {
        private val FILE_STAMP_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
    }
}

/**
 * Admin-only use case exporting a client-wise confirmation PDF report to app cache.
 */
class ExportClientConfirmationPdf @Inject constructor(
    private val adminAuthRepository: AdminAuthRepository,
    private val clientRepository: ClientRepository,
    private val auditRepository: AuditRepository,
    private val pdfFileExporter: PdfFileExporter,
    private val clock: () -> Long,
) {
    suspend operator fun invoke(clientId: String): ExportResult {
        if (!adminAuthRepository.isAdmin.value) {
            return ExportResult.Unauthorized("Admin login is required to export client confirmation PDF.")
        }

        return try {
            val client = clientRepository.getClientById(clientId)
                ?: return ExportResult.Failure("Client record not found.")
            val qualityLots = clientRepository.getQualityLotsForClientOnce(clientId)
            val ledgerEntries = clientRepository.getLedgerEntriesForClientOnce(clientId)
            val logs = auditRepository.getLogsForClientOnce(clientId)
            val now = clock()
            val stamp = FILE_DATE_FORMATTER.format(
                Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()),
            )
            val slug = client.firmName
                .trim()
                .replace(Regex("[^A-Za-z0-9]+"), "_")
                .trim('_')
                .take(40)
                .ifEmpty { "client" }
            val fileName = "Client_Confirmation_${slug}_$stamp.pdf"
            val uri = pdfFileExporter.writeClientConfirmationPdfToCache(
                fileName = fileName,
                client = client,
                qualityLots = qualityLots,
                ledgerEntries = ledgerEntries,
                logs = logs,
                generatedAtMillis = now,
            )
            ExportResult.Success(
                uri = uri,
                fileName = fileName,
                rowCount = ledgerEntries.size,
            )
        } catch (t: Throwable) {
            ExportResult.Failure(t.message ?: "Unable to generate client confirmation PDF.")
        }
    }

    companion object {
        private val FILE_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
    }
}

/**
 * Admin-only use case exporting the currently filtered audit log rows to a UTF-8 BOM CSV file.
 */
class ExportAuditLogCsv @Inject constructor(
    private val adminAuthRepository: AdminAuthRepository,
    private val auditRepository: AuditRepository,
    private val csvFileExporter: CsvFileExporter,
    private val clock: () -> Long,
) {
    suspend operator fun invoke(filter: AuditLogFilter = AuditLogFilter()): ExportResult {
        if (!adminAuthRepository.isAdmin.value) {
            return ExportResult.Unauthorized()
        }

        return try {
            val logs = auditRepository.getFilteredLogs(filter)
            if (logs.isEmpty()) {
                return ExportResult.Empty("No audit entries match the current filters.")
            }
            val csv = CsvFormatter.buildAuditLogCsv(logs)
            val stamp = FILE_STAMP_FORMATTER.format(
                Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()),
            )
            val fileName = "factory_audit_log_$stamp.csv"
            val uri = csvFileExporter.writeCsvToCache(fileName = fileName, csvContent = csv)
            ExportResult.Success(
                uri = uri,
                fileName = fileName,
                rowCount = logs.size,
            )
        } catch (t: Throwable) {
            ExportResult.Failure(t.message ?: "Unable to export audit log CSV.")
        }
    }

    companion object {
        private val FILE_STAMP_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
    }
}
