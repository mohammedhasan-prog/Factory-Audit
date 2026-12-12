package com.factoryaudit.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.factoryaudit.data.local.dao.AuditLogDao
import com.factoryaudit.data.local.dao.ClientDao
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity

@Database(
    entities = [
        ClientEntity::class,
        ClientQualityLotEntity::class,
        LedgerEntryEntity::class,
        AuditLogEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
@TypeConverters(AuditConverters::class)
abstract class FactoryAuditDatabase : RoomDatabase() {
    abstract fun clientDao(): ClientDao
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        const val DATABASE_NAME = "factory_audit.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `client_quality_lots` (
                        `id` TEXT NOT NULL,
                        `client_id` TEXT NOT NULL,
                        `quality_name` TEXT NOT NULL,
                        `lots_sent` INTEGER NOT NULL,
                        `lots_processed` INTEGER NOT NULL,
                        `sort_order` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_client_quality_lots_client_id` ON `client_quality_lots` (`client_id`)",
                )
                db.execSQL(
                    """
                    INSERT INTO `client_quality_lots` (
                        `id`, `client_id`, `quality_name`, `lots_sent`, `lots_processed`, `sort_order`, `updated_at`
                    )
                    SELECT
                        `id` || '-default', `id`, 'Standard', `lots_sent`, `lots_processed`, 0, `updated_at`
                    FROM `clients`
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `clients` ADD COLUMN `lr_number` TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `client_ledger_entries` (
                        `id` TEXT NOT NULL,
                        `client_id` TEXT NOT NULL,
                        `entry_type` TEXT NOT NULL,
                        `entry_date` INTEGER NOT NULL,
                        `ref_number` TEXT NOT NULL,
                        `marka` TEXT NOT NULL,
                        `than` INTEGER NOT NULL,
                        `note` TEXT,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_client_ledger_entries_client_id` ON `client_ledger_entries` (`client_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_client_ledger_entries_entry_date` ON `client_ledger_entries` (`entry_date`)",
                )
                db.execSQL(
                    """
                    INSERT INTO `client_ledger_entries` (
                        `id`, `client_id`, `entry_type`, `entry_date`, `ref_number`, `marka`, `than`, `note`, `created_at`
                    )
                    SELECT
                        q.`id` || '-in',
                        q.`client_id`,
                        'INWARD',
                        c.`created_at`,
                        CASE WHEN TRIM(c.`lr_number`) != '' THEN TRIM(c.`lr_number`) ELSE 'Opening stock' END,
                        q.`quality_name`,
                        q.`lots_sent`,
                        NULL,
                        q.`updated_at`
                    FROM `client_quality_lots` q
                    INNER JOIN `clients` c ON c.`id` = q.`client_id`
                    WHERE q.`lots_sent` > 0
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `client_ledger_entries` (
                        `id`, `client_id`, `entry_type`, `entry_date`, `ref_number`, `marka`, `than`, `note`, `created_at`
                    )
                    SELECT
                        q.`id` || '-out',
                        q.`client_id`,
                        'OUTWARD',
                        q.`updated_at`,
                        'Opening dispatch',
                        q.`quality_name`,
                        q.`lots_processed`,
                        NULL,
                        q.`updated_at`
                    FROM `client_quality_lots` q
                    WHERE q.`lots_processed` > 0
                    """.trimIndent(),
                )
            }
        }
    }
}
