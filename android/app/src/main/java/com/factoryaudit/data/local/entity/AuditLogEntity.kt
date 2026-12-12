package com.factoryaudit.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "audit_logs",
    indices = [
        Index(value = ["client_id"]),
        Index(value = ["timestamp"]),
        Index(value = ["client_id", "timestamp"]),
    ],
)
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "client_id")
    val clientId: String,
    @ColumnInfo(name = "client_name")
    val clientName: String,
    @ColumnInfo(name = "action")
    val action: AuditAction,
    @ColumnInfo(name = "old_value")
    val oldValue: String? = null,
    @ColumnInfo(name = "new_value")
    val newValue: String? = null,
    @ColumnInfo(name = "note")
    val note: String? = null,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long,
)
