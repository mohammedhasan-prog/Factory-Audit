package com.factoryaudit.di

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.factoryaudit.data.auth.AdminAuthRepository
import com.factoryaudit.data.auth.EncryptedAdminAuthRepository
import com.factoryaudit.data.export.AndroidCsvFileExporter
import com.factoryaudit.data.export.AndroidPdfFileExporter
import com.factoryaudit.data.export.CsvFileExporter
import com.factoryaudit.data.export.PdfFileExporter
import com.factoryaudit.data.local.FactoryAuditDatabase
import com.factoryaudit.data.local.dao.AuditLogDao
import com.factoryaudit.data.local.dao.ClientDao
import com.factoryaudit.data.repository.AuditRepository
import com.factoryaudit.data.repository.ClientRepository
import com.factoryaudit.data.repository.RoomAuditRepository
import com.factoryaudit.data.repository.RoomClientRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideClock(): () -> Long = System::currentTimeMillis

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): FactoryAuditDatabase =
        Room.databaseBuilder(
            context,
            FactoryAuditDatabase::class.java,
            FactoryAuditDatabase.DATABASE_NAME,
        )
            .addMigrations(
                FactoryAuditDatabase.MIGRATION_1_2,
                FactoryAuditDatabase.MIGRATION_2_3,
                FactoryAuditDatabase.MIGRATION_3_4,
            )
            .build()

    @Provides
    fun provideClientDao(db: FactoryAuditDatabase): ClientDao = db.clientDao()

    @Provides
    fun provideAuditLogDao(db: FactoryAuditDatabase): AuditLogDao = db.auditLogDao()
}

@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {

    private const val PREFS_FILE_NAME = "factory_audit_secure_prefs"

    @Provides
    @Singleton
    @Named("encrypted_admin_prefs")
    fun provideEncryptedSharedPreferences(
        @ApplicationContext context: Context,
    ): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindClientRepository(impl: RoomClientRepository): ClientRepository

    @Binds
    @Singleton
    abstract fun bindAuditRepository(impl: RoomAuditRepository): AuditRepository

    @Binds
    @Singleton
    abstract fun bindAdminAuthRepository(impl: EncryptedAdminAuthRepository): AdminAuthRepository

    @Binds
    @Singleton
    abstract fun bindCsvFileExporter(impl: AndroidCsvFileExporter): CsvFileExporter

    @Binds
    @Singleton
    abstract fun bindPdfFileExporter(impl: AndroidPdfFileExporter): PdfFileExporter
}
