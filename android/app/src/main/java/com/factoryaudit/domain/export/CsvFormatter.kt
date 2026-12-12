package com.factoryaudit.domain.export

import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.domain.model.ClientStatus
import com.factoryaudit.domain.model.LotRules
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure RFC 4180 CSV builder with UTF-8 BOM prefix so Excel and Google Sheets
 * render UTF-8 characters cleanly without encoding corruption.
 */
object CsvFormatter {

    const val UTF8_BOM: String = "\uFEFF"
    private const val CRLF: String = "\r\n"

    private val isoDateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val isoDateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    /**
     * Escapes a single CSV field according to RFC 4180 (commas, double-quotes,
     * CR/LF newlines) and neutralizes spreadsheet formula injection prefixes.
     */
    fun escapeCell(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val neutralized = if (raw.first() in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$raw"
        } else {
            raw
        }
        val needsQuotes = neutralized.any { ch ->
            ch == ',' || ch == '"' || ch == '\n' || ch == '\r'
        }
        return if (needsQuotes) {
            "\"${neutralized.replace("\"", "\"\"")}\""
        } else {
            neutralized
        }
    }

    fun buildClientsCsv(
        clients: List<ClientEntity>,
        qualitiesByClientId: Map<String, List<ClientQualityLotEntity>> = emptyMap(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val header = listOf(
            "Firm",
            "Person",
            "LR Number",
            "Created Date",
            "Lots Sent",
            "Lots Processed",
            "Lots Pending",
            "Status",
            "Quality Breakdown",
        ).joinToString(",") { escapeCell(it) }

        val rows = clients.map { client ->
            val pending = LotRules.computePending(client.lotsSent, client.lotsProcessed)
            val status = when (LotRules.computeStatus(client.lotsSent, client.lotsProcessed)) {
                ClientStatus.NOT_STARTED -> "Not started"
                ClientStatus.IN_PROGRESS -> "In progress"
                ClientStatus.COMPLETED -> "Completed"
            }
            val createdDate = Instant.ofEpochMilli(client.createdAt)
                .atZone(zoneId)
                .toLocalDate()
                .format(isoDateFormatter)
            val qualitiesSummary = qualitiesByClientId[client.id]
                .orEmpty()
                .joinToString("; ") { q -> "${q.qualityName}: ${q.lotsProcessed}/${q.lotsSent}" }

            listOf(
                client.firmName,
                client.personName,
                client.lrNumber,
                createdDate,
                client.lotsSent.toString(),
                client.lotsProcessed.toString(),
                pending.toString(),
                status,
                qualitiesSummary,
            ).joinToString(",") { escapeCell(it) }
        }

        return buildString {
            append(UTF8_BOM)
            append(header)
            if (rows.isNotEmpty()) {
                append(CRLF)
                append(rows.joinToString(CRLF))
            }
            append(CRLF)
        }
    }

    fun buildAuditLogCsv(
        logs: List<AuditLogEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val header = listOf(
            "ID",
            "Timestamp",
            "Client",
            "Action",
            "Old Value",
            "New Value",
            "Note",
        ).joinToString(",") { escapeCell(it) }

        val rows = logs.map { entry ->
            val timestamp = Instant.ofEpochMilli(entry.timestamp)
                .atZone(zoneId)
                .format(isoDateTimeFormatter)

            listOf(
                entry.id.toString(),
                timestamp,
                entry.clientName,
                actionLabel(entry.action),
                entry.oldValue.orEmpty(),
                entry.newValue.orEmpty(),
                entry.note.orEmpty(),
            ).joinToString(",") { escapeCell(it) }
        }

        return buildString {
            append(UTF8_BOM)
            append(header)
            if (rows.isNotEmpty()) {
                append(CRLF)
                append(rows.joinToString(CRLF))
            }
            append(CRLF)
        }
    }

    fun actionLabel(action: AuditAction): String = when (action) {
        AuditAction.CLIENT_CREATED -> "Client created"
        AuditAction.CLIENT_EDITED -> "Client edited"
        AuditAction.LOTS_SENT_CHANGED -> "Lots sent changed"
        AuditAction.LOTS_PROCESSED_CHANGED -> "Lots processed changed"
        AuditAction.CLIENT_DELETED -> "Client deleted"
    }
}
