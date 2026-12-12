package com.factoryaudit.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

enum class LedgerEntryType {
    INWARD,
    OUTWARD,
}

@Entity(
    tableName = "client_ledger_entries",
    indices = [
        Index(value = ["client_id"]),
        Index(value = ["entry_date"]),
    ],
)
data class LedgerEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "client_id")
    val clientId: String,
    @ColumnInfo(name = "entry_type")
    val entryType: LedgerEntryType,
    @ColumnInfo(name = "entry_date")
    val entryDate: Long,
    @ColumnInfo(name = "ref_number")
    val refNumber: String,
    @ColumnInfo(name = "marka")
    val marka: String,
    @ColumnInfo(name = "than")
    val than: Int,
    @ColumnInfo(name = "note")
    val note: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
