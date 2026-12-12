package com.factoryaudit.data.local

import androidx.room.TypeConverter
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.LedgerEntryType

class AuditConverters {
    @TypeConverter
    fun fromAuditAction(action: AuditAction): String = action.name

    @TypeConverter
    fun toAuditAction(raw: String): AuditAction = AuditAction.valueOf(raw)

    @TypeConverter
    fun fromLedgerEntryType(type: LedgerEntryType): String = type.name

    @TypeConverter
    fun toLedgerEntryType(raw: String): LedgerEntryType = LedgerEntryType.valueOf(raw)
}
