package com.factoryaudit.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.factoryaudit.data.local.dao.AuditLogDao
import com.factoryaudit.data.local.dao.ClientDao
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity

@Database(
    entities = [
        ClientEntity::class,
        AuditLogEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(AuditConverters::class)
abstract class FactoryAuditDatabase : RoomDatabase() {
    abstract fun clientDao(): ClientDao
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        const val DATABASE_NAME = "factory_audit.db"
    }
}
