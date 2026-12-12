package com.factoryaudit.data.local

import androidx.room.TypeConverter
import com.factoryaudit.data.local.entity.AuditAction

class AuditConverters {
    @TypeConverter
    fun fromAuditAction(action: AuditAction): String = action.name

    @TypeConverter
    fun toAuditAction(raw: String): AuditAction = AuditAction.valueOf(raw)
}
