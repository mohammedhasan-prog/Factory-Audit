package com.factoryaudit.domain.model

import android.net.Uri
import com.factoryaudit.data.local.entity.AuditAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class AuditDateRangePreset(val label: String) {
    ALL("All time"),
    TODAY("Today"),
    LAST_7_DAYS("Last 7 days"),
    LAST_30_DAYS("Last 30 days"),
    CUSTOM("Custom range"),
}

data class AuditLogFilter(
    val clientName: String? = null,
    val action: AuditAction? = null,
    val datePreset: AuditDateRangePreset = AuditDateRangePreset.ALL,
    val customStartMillis: Long? = null,
    val customEndMillis: Long? = null,
) {
    val hasActiveFilters: Boolean
        get() = !clientName.isNullOrBlank() ||
            action != null ||
            datePreset != AuditDateRangePreset.ALL

    fun resolveTimeBounds(
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Pair<Long?, Long?> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        return when (datePreset) {
            AuditDateRangePreset.ALL -> null to null
            AuditDateRangePreset.TODAY -> {
                val start = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val end = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                start to end
            }
            AuditDateRangePreset.LAST_7_DAYS -> {
                val start = today.minusDays(6).atStartOfDay(zoneId).toInstant().toEpochMilli()
                val end = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                start to end
            }
            AuditDateRangePreset.LAST_30_DAYS -> {
                val start = today.minusDays(29).atStartOfDay(zoneId).toInstant().toEpochMilli()
                val end = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                start to end
            }
            AuditDateRangePreset.CUSTOM -> {
                val start = customStartMillis?.let { startOfUtcDayInZone(it, zoneId) }
                val end = customEndMillis?.let { endOfUtcDayInZone(it, zoneId) }
                start to end
            }
        }
    }

    private fun startOfUtcDayInZone(utcMillis: Long, zoneId: ZoneId): Long {
        val date = Instant.ofEpochMilli(utcMillis).atZone(ZoneId.of("UTC")).toLocalDate()
        return date.atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    private fun endOfUtcDayInZone(utcMillis: Long, zoneId: ZoneId): Long {
        val date = Instant.ofEpochMilli(utcMillis).atZone(ZoneId.of("UTC")).toLocalDate()
        return date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
    }
}

sealed interface ExportResult {
    data class Success(
        val uri: Uri,
        val fileName: String,
        val rowCount: Int,
    ) : ExportResult

    data class Unauthorized(
        val message: String = "Admin access required to export CSV files.",
    ) : ExportResult

    data class Empty(
        val message: String = "No records available to export.",
    ) : ExportResult

    data class Failure(
        val message: String,
    ) : ExportResult
}
