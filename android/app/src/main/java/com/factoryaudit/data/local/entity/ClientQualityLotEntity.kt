package com.factoryaudit.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "client_quality_lots",
    indices = [
        Index(value = ["client_id"]),
    ],
)
data class ClientQualityLotEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "client_id")
    val clientId: String,
    @ColumnInfo(name = "quality_name")
    val qualityName: String,
    @ColumnInfo(name = "lots_sent")
    val lotsSent: Int,
    @ColumnInfo(name = "lots_processed")
    val lotsProcessed: Int = 0,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
