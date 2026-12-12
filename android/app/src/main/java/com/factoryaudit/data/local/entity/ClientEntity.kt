package com.factoryaudit.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "clients",
    indices = [
        Index(value = ["firm_name"]),
        Index(value = ["person_name"]),
        Index(value = ["created_at"]),
    ],
)
data class ClientEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "firm_name")
    val firmName: String,
    @ColumnInfo(name = "person_name")
    val personName: String,
    @ColumnInfo(name = "lr_number", defaultValue = "")
    val lrNumber: String = "",
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "lots_sent")
    val lotsSent: Int,
    @ColumnInfo(name = "lots_processed")
    val lotsProcessed: Int,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
