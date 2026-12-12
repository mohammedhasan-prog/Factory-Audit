package com.factoryaudit.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import kotlinx.coroutines.flow.Flow

/**
 * Strictly append-only / read-only DAO for audit logs.
 * No @Update or @Delete methods are exposed anywhere so audit history cannot be altered.
 */
@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs ORDER BY timestamp DESC, id DESC")
    fun observeAllLogs(): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs WHERE client_id = :clientId ORDER BY timestamp DESC, id DESC")
    fun observeLogsForClient(clientId: String): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs WHERE client_id = :clientId ORDER BY timestamp DESC, id DESC")
    suspend fun getLogsForClientOnce(clientId: String): List<AuditLogEntity>

    @Query("SELECT * FROM audit_logs WHERE client_id = :clientId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecentLogsForClient(clientId: String, limit: Int = 10): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs WHERE action = :action ORDER BY timestamp DESC, id DESC")
    fun observeLogsByAction(action: AuditAction): Flow<List<AuditLogEntity>>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE (:clientName IS NULL OR client_name = :clientName)
          AND (:action IS NULL OR action = :action)
          AND (:fromTimestamp IS NULL OR timestamp >= :fromTimestamp)
          AND (:toTimestamp IS NULL OR timestamp <= :toTimestamp)
        ORDER BY timestamp DESC, id DESC
        """,
    )
    fun observePagedLogs(
        clientName: String?,
        action: AuditAction?,
        fromTimestamp: Long?,
        toTimestamp: Long?,
    ): PagingSource<Int, AuditLogEntity>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE (:clientName IS NULL OR client_name = :clientName)
          AND (:action IS NULL OR action = :action)
          AND (:fromTimestamp IS NULL OR timestamp >= :fromTimestamp)
          AND (:toTimestamp IS NULL OR timestamp <= :toTimestamp)
        ORDER BY timestamp DESC, id DESC
        """,
    )
    suspend fun getFilteredLogsOnce(
        clientName: String?,
        action: AuditAction?,
        fromTimestamp: Long?,
        toTimestamp: Long?,
    ): List<AuditLogEntity>

    @Query("SELECT DISTINCT client_name FROM audit_logs ORDER BY client_name COLLATE NOCASE ASC")
    fun observeDistinctClientNames(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(auditLog: AuditLogEntity): Long
}
