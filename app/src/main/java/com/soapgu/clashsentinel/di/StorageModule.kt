package com.soapgu.clashsentinel.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import com.soapgu.clashsentinel.data.local.db.DiagnosisDao
import com.soapgu.clashsentinel.data.local.db.EventDao
import com.soapgu.clashsentinel.data.local.db.HealthDao
import com.soapgu.clashsentinel.data.local.db.SentinelDatabase
import com.soapgu.clashsentinel.data.local.db.SiteDao
import com.soapgu.clashsentinel.data.local.db.TaskDao
import com.soapgu.clashsentinel.data.local.secure.KeystoreCrypto
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {

    @Provides
    @Singleton
    fun provideSentinelDatabase(
        @ApplicationContext context: Context,
    ): SentinelDatabase = Room.databaseBuilder(
        context,
        SentinelDatabase::class.java,
        SentinelDatabase.DATABASE_NAME,
    )
        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
        .build()

    @Provides
    fun provideHealthDao(db: SentinelDatabase): HealthDao = db.healthDao()

    @Provides
    fun provideSiteDao(db: SentinelDatabase): SiteDao = db.siteDao()

    @Provides
    fun provideDiagnosisDao(db: SentinelDatabase): DiagnosisDao = db.diagnosisDao()

    @Provides
    fun provideTaskDao(db: SentinelDatabase): TaskDao = db.taskDao()

    @Provides
    fun provideEventDao(db: SentinelDatabase): EventDao = db.eventDao()

    @Provides
    @Singleton
    fun provideKeystoreCrypto(): KeystoreCrypto = KeystoreCrypto()

    @Provides
    @Singleton
    fun provideSecureConfigStore(
        @ApplicationContext context: Context,
        crypto: KeystoreCrypto,
    ): SecureConfigStore = SecureConfigStore(context, crypto)

    @Provides
    @Singleton
    fun provideSettingsStore(
        @ApplicationContext context: Context,
    ): SettingsStore = SettingsStore(context)
}
